import asyncio
import json
import logging
import os
from datetime import UTC, datetime, timedelta
from time import monotonic

import httpx
import pytest
from agents import UserError
from agents.tool_context import ToolContext
from pydantic import ValidationError

from app.common.tool_config import DEFAULT_CONFIG, ToolConfig
from app.infrastructure.mcp import mcp_server
from app.modules.decision.tools import deepseek_tools
from app.modules.decision.tools.weather import current_time, hourly_rain_tool


async def invoke(tool, **arguments):
    raw = json.dumps(arguments)
    context = ToolContext(
        context=None, tool_name=tool.name, tool_call_id="test", tool_arguments=raw
    )
    return json.loads(await tool.on_invoke_tool(context, raw))


@pytest.mark.skipif(os.getenv("HTS_AMAP_SMOKE") != "1", reason="requires Amap MCP")
async def test_amap_live():
    start = monotonic()
    async with mcp_server("amap", ToolConfig.load(DEFAULT_CONFIG)) as server:
        tools = {t.name: t.inputSchema for t in await server.list_tools()}
        assert "keywords" in tools["maps_text_search"]["required"]
        assert set(tools["maps_direction_walking"]["required"]) == {"origin", "destination"}
        locations = []
        for landmark in ["湖南博物院", "烈士公园西门"]:
            result = await server.call_tool(
                "maps_text_search", {"keywords": landmark, "city": "长沙市"}
            )
            if result.isError:
                pytest.fail("Amap search failed")
            poi = json.loads(result.content[0].text)["pois"][0]
            detail = await server.call_tool("maps_search_detail", {"id": poi["id"]})
            if detail.isError:
                pytest.fail("Amap detail failed")
            locations.append(json.loads(detail.content[0].text)["location"])
        walk = await server.call_tool(
            "maps_direction_walking", {"origin": locations[0], "destination": locations[1]}
        )
        if walk.isError or not json.loads(walk.content[0].text)["route"]["paths"]:
            pytest.fail("Amap walk failed")
        print("amap", len(tools), "tools, search/detail x2 -> walk", round(monotonic() - start, 2))


@pytest.mark.skipif(os.getenv("HTS_DEEPSEEK_WEB_SMOKE") != "1", reason="requires DeepSeek")
async def test_deepseek_web_live():
    async with deepseek_tools(ToolConfig.load(DEFAULT_CONFIG)) as (search, fetch):
        start = monotonic()
        result = await invoke(search, query="DeepSeek 搜索 site:api-docs.deepseek.com", count=2)
        if not result.get("results"):
            pytest.fail(f"Search empty or failed: {result.get('error')} {result.get('status')}")
        print("deepseek_search", len(result["results"]), "hits", round(monotonic() - start, 2))
        start = monotonic()
        page = await invoke(fetch, url="https://api-docs.deepseek.com/zh-cn/guides/search/")
        if not page.get("content"):
            pytest.fail(f"Fetch failed: {page.get('error')} {page.get('status')}")
        print("deepseek_fetch", len(page["content"]), "chars", round(monotonic() - start, 2))


@pytest.fixture
def config(tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)
    monkeypatch.setenv("TOOLS_CONFIG_FILE", "custom.json")
    monkeypatch.setenv("TEST_MAP_TOKEN", "query-secret&other=1")
    monkeypatch.setenv("TEST_WEB_TOKEN", "web-secret")
    monkeypatch.delenv("TEST_HEADER", raising=False)
    (tmp_path / ".env").write_text("TEST_HEADER=from-file\nTEST_WEB_TOKEN=file-token\n")
    (tmp_path / "custom.json").write_text(
        json.dumps(
            {
                "mcpServers": {
                    "example": {
                        "url": "https://map.test/custom",
                        "timeout_seconds": 3,
                        "query_env": {"token": "TEST_MAP_TOKEN"},
                        "headers_env": {"X-Key": "TEST_HEADER"},
                    }
                },
                "deepseek": {
                    "base_url": "https://web.test/custom/",
                    "api_key_env": "TEST_WEB_TOKEN",
                    "timeout_seconds": 4,
                },
            }
        )
    )
    return ToolConfig.load()


async def test_config_and_lazy_credentials(config, monkeypatch, tmp_path):
    assert "secret" not in repr(config)
    with pytest.raises(ValueError, match="Unknown MCP"):
        mcp_server("absent", config)
    monkeypatch.delenv("TEST_MAP_TOKEN")
    with pytest.raises(ValueError, match="TEST_MAP_TOKEN"):
        mcp_server("example", config)
    async with deepseek_tools(config) as tools:
        assert len(tools) == 2
    monkeypatch.setenv("TEST_WEB_TOKEN", "  ")
    with pytest.raises(ValueError, match="TEST_WEB_TOKEN"):
        async with deepseek_tools(config):
            pytest.fail("Unexpected service initialization")
    path = tmp_path / "bad.json"
    path.write_text('{"mcpServers":{"bad":{"url":"ftp://bad","timeout_seconds":0}}}')
    with pytest.raises(ValidationError) as exc:
        ToolConfig.load(path)
    assert len(exc.value.errors()) == 2


async def test_mcp_protocol(config, monkeypatch, caplog):
    calls = []

    async def respond(self, request):
        assert request.url.host == "map.test" and request.url.path == "/custom"
        assert dict(request.url.params) == {"token": "query-secret&other=1"}
        assert request.headers["X-Key"] == "from-file"
        assert request.extensions["timeout"]["read"] == 3
        data = json.loads(await request.aread())
        method = data["method"]
        calls.append(method)
        if method == "initialize":
            result = {
                "protocolVersion": data["params"]["protocolVersion"],
                "capabilities": {"tools": {}},
                "serverInfo": {"name": "test", "version": "1"},
            }
        elif method == "notifications/initialized":
            return httpx.Response(202)
        elif method == "tools/list":
            result = {"tools": [{"name": "lookup", "inputSchema": {"type": "object"}}]}
        else:
            assert data["params"]["arguments"] == {"city": "test"}
            result = {"content": [{"type": "text", "text": "found"}]}
        return httpx.Response(200, json={"jsonrpc": "2.0", "id": data["id"], "result": result})

    monkeypatch.setattr(httpx.AsyncHTTPTransport, "handle_async_request", respond)
    caplog.set_level(logging.DEBUG)
    async with mcp_server("example", config) as server:
        assert [tool.name for tool in await server.list_tools()] == ["lookup"]
        result = await server.call_tool("lookup", {"city": "test"})
        assert not result.isError and result.content[0].text == "found"
    assert server.session is None
    assert calls == ["initialize", "notifications/initialized", "tools/list", "tools/call"]
    assert "https://map.test/custom" in caplog.text
    assert "query-secret" not in caplog.text and "from-file" not in caplog.text


async def test_mcp_auth_failure(config, monkeypatch, caplog):
    async def reject(self, request):
        return httpx.Response(401)

    monkeypatch.setattr(httpx.AsyncHTTPTransport, "handle_async_request", reject)
    caplog.set_level(logging.DEBUG)

    with pytest.raises(UserError, match="401") as exc:
        async with mcp_server("example", config):
            pytest.fail("Unexpected authorization")
    assert "query-secret" not in str(exc.value) + caplog.text


async def test_web_tools(config, monkeypatch):
    calls = []
    hit = {
        "title": "标题",
        "url": "https://example.org/doc",
        "summary": "摘要",
        "snippet": "片段",
        "site_name": None,
        "date": None,
    }

    async def respond(self, request):
        assert request.method == "POST"
        assert request.url.host == "web.test"
        assert request.headers["Authorization"] == "Bearer web-secret"
        assert request.extensions["timeout"]["read"] == 4
        calls.append((request.url.path, json.loads(request.content)))
        if request.url.path.endswith("search"):
            return httpx.Response(200, json={"results": [{**hit, "content": "excluded"}]})
        return httpx.Response(200, json={"title": "", "content": "# Title\nBody"})

    monkeypatch.setattr(httpx.AsyncHTTPTransport, "handle_async_request", respond)
    async with deepseek_tools(config) as (search, fetch):
        assert {search.name, fetch.name} == {"deepseek_search", "deepseek_fetch"}
        assert set(search.params_json_schema["properties"]) == {"query", "count"}
        assert set(fetch.params_json_schema["properties"]) == {"url"}
        result = await invoke(search, query="公开地标")
        assert result == {"results": [hit]}
        assert len(calls) == 1
        page = await invoke(fetch, url=result["results"][0]["url"])
        assert page == {"title": "", "content": "# Title\nBody"}
    assert calls == [
        ("/custom/search", {"query": "公开地标", "count": 10, "need_content": False}),
        ("/custom/fetch", {"url": hit["url"]}),
    ]


async def test_invalid_web_inputs(config, monkeypatch):
    async def unexpected(self, request):
        pytest.fail("invalid arguments reached the network")

    monkeypatch.setattr(httpx.AsyncHTTPTransport, "handle_async_request", unexpected)
    async with deepseek_tools(config) as (search, fetch):
        for args in [
            {"query": "  "},
            {"query": "a" * 10001},
            {"query": "ok", "count": 0},
            {"query": "ok", "count": 51},
            {"query": "ok", "count": True},
        ]:
            assert await invoke(search, **args) == {"error": "invalid_input"}
        for url in [
            "file:///private",
            "https://",
            "https://a:b@host.com",
            "https://x/" + "a" * 8192,
        ]:
            assert await invoke(fetch, url=url) == {"error": "invalid_input"}


@pytest.mark.parametrize(
    ("outcome", "expected"),
    [
        (httpx.Response(200, json={"results": []}), {"results": []}),
        (httpx.Response(200, json={"results": [{}]}), {"error": "invalid_response"}),
        (httpx.Response(429, text="private"), {"error": "upstream", "status": 429}),
        (httpx.ConnectError("private"), {"error": "network"}),
        (httpx.ReadTimeout("private"), {"error": "timeout"}),
    ],
)
async def test_search_failures(config, monkeypatch, outcome, expected):
    calls = 0

    async def respond(self, request):
        nonlocal calls
        calls += 1
        if isinstance(outcome, Exception):
            raise outcome
        return outcome

    monkeypatch.setattr(httpx.AsyncHTTPTransport, "handle_async_request", respond)
    async with deepseek_tools(config) as (search, _):
        assert await invoke(search, query="ok", count=50) == expected
    assert calls == 1


async def test_fetch_failures_and_cancel(config, monkeypatch):
    responses = iter(
        [
            httpx.Response(404, text="private"),
            httpx.Response(200, json={"title": "", "content": ""}),
        ]
    )

    async def respond(self, request):
        if response := next(responses, None):
            return response
        raise asyncio.CancelledError

    monkeypatch.setattr(httpx.AsyncHTTPTransport, "handle_async_request", respond)
    async with deepseek_tools(config) as (_, fetch):
        url = "https://example.org/doc"
        assert await invoke(fetch, url=url) == {"error": "upstream", "status": 404}
        assert await invoke(fetch, url=url) == {"error": "invalid_response"}
        with pytest.raises(asyncio.CancelledError):
            await invoke(fetch, url=url)


async def test_decision_fetch_only_uses_public_inputs_or_current_search(config, monkeypatch):
    async def respond(self, request):
        assert json.loads(request.content) == {"url": "https://example.org/approved"}
        return httpx.Response(200, json={"title": "article", "content": "text"})

    monkeypatch.setattr(httpx.AsyncHTTPTransport, "handle_async_request", respond)
    async with deepseek_tools(config, owner_text="读一下 https://example.org/approved") as (
        _,
        fetch,
    ):
        assert "error" in await invoke(fetch, url="https://unrelated.test/")
        assert (await invoke(fetch, url="https://example.org/approved"))["content"] == "text"


@pytest.mark.parametrize(("seconds", "minutes"), [(900, 15), (901, 16)])
async def test_decision_map_provenance(config, monkeypatch, seconds, minutes):
    from agents.mcp import MCPServerStreamableHttp
    from mcp.types import CallToolResult, TextContent

    from app.modules.decision.tools.amap import DecisionMap

    config.mcp_servers["amap"] = config.mcp_servers["example"]
    server = DecisionMap(config, include_parking=False)
    endpoints = {"origin": "100,30", "destination": "101,30"}
    fixtures = iter(
        [
            {
                "pois": [
                    {"id": "park", "name": "出口停车场"},
                    {"id": "a", "name": "甲馆"},
                    {"id": "b", "name": "乙馆"},
                ]
            },
            {"id": "a", "name": "甲馆", "location": endpoints["origin"]},
            {"id": "b", "name": "乙馆", "location": endpoints["destination"]},
            {
                "route": {
                    **endpoints,
                    "destination": "wrong",
                    "paths": [{"distance": "910", "duration": "900"}],
                }
            },
            {"route": {**endpoints, "paths": [{"distance": "910", "duration": str(seconds)}]}},
        ]
    )

    async def call(self, name, arguments, meta):
        return CallToolResult(content=[TextContent(type="text", text=json.dumps(next(fixtures)))])

    monkeypatch.setattr(MCPServerStreamableHttp, "call_tool", call)
    assert (
        "error" in (await server.call_tool("maps_direction_walking", endpoints)).structuredContent
    )
    await server.call_tool("maps_text_search", {"keywords": "馆"})
    assert (
        "error" in (await server.call_tool("maps_search_detail", {"id": "park"})).structuredContent
    )
    for place in ("a", "b"):
        await server.call_tool("maps_search_detail", {"id": place})
    assert (
        "error" in (await server.call_tool("maps_direction_walking", endpoints)).structuredContent
    )
    assert not server.routes
    route = await server.call_tool("maps_direction_walking", endpoints)
    assert route.structuredContent == {
        "distance_m": 910,
        "duration_s": seconds,
        "minutes_rounded_up": minutes,
    }
    assert str(seconds) in server.routes[0].fact
    assert server.routes[0].observed_at.tzinfo
    other = DecisionMap(config, include_parking=False)
    assert "error" in (await other.call_tool("maps_direction_walking", endpoints)).structuredContent


async def test_clock():
    before = datetime.now(UTC).replace(microsecond=0)
    result = await invoke(current_time)
    now = datetime.fromisoformat(result["now"])
    assert before <= now <= datetime.now(UTC)
    assert result["timezone"] == "Asia/Shanghai"
    assert now.utcoffset() == timedelta(hours=8)
    assert result["weekday"] == "星期" + "一二三四五六日"[now.weekday()]


@pytest.mark.parametrize(
    "case", ["zero", "rain", "missing", "timezone", "unit", "range", "timeout", "cancel"]
)
async def test_hourly_rain(monkeypatch, case):
    config = ToolConfig.load(DEFAULT_CONFIG).open_meteo
    evidence = []
    tool = hourly_rain_tool(config, evidence)
    calls = []
    hour = "2026-12-21T15:00"

    async def respond(self, request):
        calls.append(request)
        if case == "timeout":
            raise httpx.ReadTimeout("private")
        if case == "cancel":
            raise asyncio.CancelledError
        return httpx.Response(
            200,
            json={
                "timezone": "UTC" if case == "timezone" else "Asia/Shanghai",
                "hourly_units": {
                    "precipitation_probability": "%" if case != "unit" else "mm",
                    "temperature_2m": "°C",
                },
                "hourly": {
                    "time": ["2026-12-21T14:00", hour],
                    "precipitation_probability": [99, {"zero": 0, "missing": None}.get(case, 80)],
                    "temperature_2m": [21, None if case == "rain" else 5.8],
                },
            },
        )

    monkeypatch.setattr(httpx.AsyncHTTPTransport, "handle_async_request", respond)
    if case == "cancel":
        with pytest.raises(asyncio.CancelledError):
            await invoke(tool, city="长沙", target_hour=hour)
        return
    result = await invoke(
        tool, city="长沙市", target_hour="2026-12-21T16:00" if case == "range" else hour
    )
    params = calls[0].url.params
    assert params["timezone"] == "Asia/Shanghai"
    assert float(params["latitude"]) == config.cities["长沙"][0]
    if case in ("zero", "rain"):
        assert len(evidence) == 1 and evidence[0].source == "open_meteo"
        assert evidence[0].fact == result["fact"] and "15:00" in result["fact"]
        if case == "zero":
            assert "概率 0%" in result["fact"] and "5.8℃" in result["fact"]
        else:
            assert "概率 80%" in result["fact"] and "气温" not in result["fact"]
    else:
        assert "未知" in result["error"] and not evidence
    assert "error" in await invoke(tool, city="未配置", target_hour=hour)
    assert "error" in await invoke(tool, city="长沙", target_hour="2026-12-21T15:30")
    assert len(calls) == 1
