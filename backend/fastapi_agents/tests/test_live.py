import asyncio
import json
import os
from time import monotonic
from unittest.mock import Mock
from uuid import uuid4

import grpc
import httpx
import pytest
from openai import AsyncOpenAI
from pydantic import ValidationError

from app.common.config import DatabaseSettings, Settings
from app.generated import decision_pb2 as pb
from app.generated.decision_pb2_grpc import DecisionServiceStub
from app.infrastructure import model
from app.infrastructure.stats import RunStats
from app.main import create_app
from app.modules.decision.engine import RunUsage
from app.modules.decision.live import LiveEngine
from app.modules.decision.rpc import decode_request


def book_request():
    req = pb.DecisionRequest(
        job_id="job-private", goal="周五读书会讨论什么？", prompt="只选一项主题"
    )
    req.as_of.FromJsonString("2026-12-18T20:00:00Z")
    req.sections.add(key="private-topic", title="想讨论的")
    req.sections.add(key="private-avoid", title="不想讨论的")
    for text in ["科幻作品中的人工智能", "科幻小说和技术伦理", ""]:
        answer = req.answers.add()
        answer.entries.add(key="private-avoid", text="")
        answer.entries.add(key="private-topic", text=text)
    return req


@pytest.mark.skipif(os.getenv("HTS_DEEPSEEK_SMOKE") != "1", reason="requires DeepSeek account")
async def test_deepseek_responses():
    settings = Settings(engine_mode="live", agent_database_url=None)
    usage = RunUsage()
    started = monotonic()
    async with asyncio.timeout(settings.decision_seconds):
        result = await LiveEngine(settings).decide(decode_request(book_request()), usage)
    assert result.mode in ("LIVE", "DEGRADED")
    assert [e.source for e in result.evidence] == ["group"]
    assert usage.input_tokens > 0 and usage.output_tokens > 0
    assert not usage.tools
    print(
        settings.model_name,
        result.mode,
        round(monotonic() - started, 2),
        usage.input_tokens,
        usage.output_tokens,
    )


@pytest.fixture
def live_env(tmp_path, monkeypatch):
    # The test must use only its own environment, even on a developer's machine.
    settings = {
        "ENGINE_MODE": "live",
        "SERVICE_TOKEN": "test-token",
        "MODEL_NAME": "fixture-model",
        "DEEPSEEK_API_KEY": "fixture-key",
        "DEEPSEEK_BASE_URL": "https://model.test/custom",
        "DEEPSEEK_REASONING_EFFORT": "max",
        "DECISION_SECONDS": "45",
    }
    for key in settings:
        monkeypatch.delenv(key, raising=False)
    env_file = tmp_path / ".env"
    env_file.write_text("".join(f"{key}={value}\n" for key, value in settings.items()))
    return env_file


@pytest.mark.parametrize(
    "field", ["deepseek_api_key", "model_name", "deepseek_base_url", "deepseek_reasoning_effort"]
)
def test_required_live_settings(live_env, field):
    with pytest.raises(ValidationError, match=field.upper()):
        Settings(_env_file=live_env, **{field: "" if field == "model_name" else None})


@pytest.fixture
def provider(monkeypatch):
    def install(case):
        requests = []
        draft = {
            "title": "科幻小说中的人工智能",
            "action": "周五讨论科幻作品中人工智能的伦理边界。",
            "reasons": ["阅读兴趣集中在科幻与伦理。"],
            "warnings": ["具体作品待确认"] if case == "missing_info" else [],
            "conflicts": [],
        }

        async def respond(request):
            requests.append(request)
            if case == "unavailable":
                return httpx.Response(402, json={"error": {"message": "private-upstream"}})
            if case == "timeout":
                raise httpx.ReadTimeout("private-upstream", request=request)
            if case == "failed_response":
                return httpx.Response(
                    200,
                    json={
                        "id": "resp_failed",
                        "object": "response",
                        "status": "failed",
                        "output": [],
                        "error": {"code": "server_error", "message": "private-upstream"},
                    },
                )
            if case == "invalid":
                draft["evidence"] = "private-upstream"
            return httpx.Response(
                200,
                json={
                    "id": "resp_test",
                    "object": "response",
                    "status": "completed",
                    "created_at": 1800000000,
                    "model": "fixture-model",
                    "output": [
                        {
                            "type": "message",
                            "id": "msg_test",
                            "role": "assistant",
                            "status": "completed",
                            "content": [
                                {
                                    "type": "output_text",
                                    "text": json.dumps(draft),
                                    "annotations": [],
                                }
                            ],
                        }
                    ],
                    "usage": {
                        "input_tokens": 92,
                        "output_tokens": 53,
                        "total_tokens": 145,
                        "input_tokens_details": {"cached_tokens": 12},
                        "output_tokens_details": {"reasoning_tokens": 10},
                    },
                },
            )

        def client(**kwargs):
            http = httpx.AsyncClient(transport=httpx.MockTransport(respond))
            return AsyncOpenAI(**kwargs, http_client=http)

        monkeypatch.setattr(model, "AsyncOpenAI", client)
        return requests, draft

    return install


@pytest.mark.parametrize(
    "case,code",
    [
        ("complete", grpc.StatusCode.OK),
        ("missing_info", grpc.StatusCode.OK),
        ("invalid", grpc.StatusCode.DATA_LOSS),
        ("unavailable", grpc.StatusCode.UNAVAILABLE),
        ("failed_response", grpc.StatusCode.UNAVAILABLE),
        ("timeout", grpc.StatusCode.DEADLINE_EXCEEDED),
    ],
)
async def test_live_rpc(live_env, monkeypatch, unused_tcp_port, case, code, caplog, provider):
    requests, draft = provider(case)
    record = Mock()
    monkeypatch.setattr(RunStats, "record", record)
    settings = Settings(
        _env_file=live_env, grpc_bind=f"127.0.0.1:{unused_tcp_port}", agent_database_url=None
    )
    app = create_app(settings)
    async with (
        app.router.lifespan_context(app),
        grpc.aio.insecure_channel(settings.grpc_bind) as ch,
    ):
        async with httpx.AsyncClient(
            transport=httpx.ASGITransport(app=app), base_url="http://test"
        ) as http:
            assert (await http.get("/healthz")).json() == {"grpc_ready": True, "demo": False}
        req = book_request()
        call = DecisionServiceStub(ch).Decide(
            req, metadata=(("authorization", "Bearer test-token"),), timeout=5
        )
        if code == grpc.StatusCode.OK:
            result = await call
            assert result.job_id == req.job_id
            proposal = result.proposal
            assert proposal.title == draft["title"]
            assert proposal.mode == (
                pb.Proposal.DEGRADED if draft["warnings"] else pb.Proposal.LIVE
            )
            assert len(proposal.evidence) == 1
            evidence = proposal.evidence[0]
            assert evidence.source == "group" and evidence.observed_at == req.as_of
            assert "3 份" in evidence.fact and "2 份" in evidence.fact
        else:
            with pytest.raises(grpc.aio.AioRpcError) as exc:
                await call
            assert exc.value.code() == code
            assert exc.value.details() == "decision failed"

    (request,) = requests
    assert request.method == "POST" and str(request.url) == "https://model.test/custom/responses"
    assert request.headers["authorization"] == "Bearer fixture-key"
    body = json.loads(request.content)
    assert body["model"] == "fixture-model"
    assert body["reasoning"] == {"effort": "max"}
    assert not body["tools"] and body["store"] is False
    assert body["text"]["format"]["type"] == "json_schema"
    assert "max_output_tokens" not in body
    for private in (req.job_id, "private-topic", "private-avoid", "test-token", "fixture-key"):
        assert private not in request.content.decode()
    owner, survey = body["input"]
    assert json.loads(owner["content"])["prompt"] == req.prompt
    data = json.loads(survey["content"])
    assert data["answers"][0]["想讨论的"] == "科幻作品中的人工智能"
    assert data["as_of"] == "2026-12-19T04:00:00+08:00"
    assert "private-upstream" not in caplog.text
    record.assert_called_once()
    job, status, _, usage = record.call_args.args
    assert (job, status) == (req.job_id, code.name)
    expected = (0, 0) if case in ("unavailable", "timeout", "failed_response") else (92, 53)
    assert (usage.input_tokens, usage.output_tokens) == expected


def direct_request(session, parent=""):
    req = pb.DecisionRequest(
        job_id=uuid4().hex,
        session_id=session,
        parent_job_id=parent,
        input_type=pb.DecisionRequest.DIRECT,
        goal="周五读书会讨论什么？",
        prompt="改到周六",
    )
    req.as_of.FromJsonString("2026-12-19T02:00:00Z")
    return req


def test_input_types():
    req = direct_request("")
    with pytest.raises(ValidationError):
        decode_request(req)
    req.session_id = "s"
    assert decode_request(req).answers == []
    req.prompt = "  "
    with pytest.raises(ValidationError):
        decode_request(req)
    req.prompt = "继续"
    req.sections.add(key="k", title="问题")
    with pytest.raises(ValidationError):
        decode_request(req)
    req = book_request()
    req.parent_job_id = "orphan"
    with pytest.raises(ValidationError):
        decode_request(req)


@pytest.mark.skipif(os.getenv("HTS_MYSQL_SMOKE") != "1", reason="requires migrated MySQL")
async def test_session_branch_and_clear(live_env, provider, unused_tcp_port):
    requests, _ = provider("complete")
    db = DatabaseSettings()
    settings = Settings(
        _env_file=live_env,
        grpc_bind=f"127.0.0.1:{unused_tcp_port}",
        agent_database_url=db.agent_database_url,
        agent_database_public_key=db.agent_database_public_key,
    )
    auth = (("authorization", "Bearer test-token"),)
    session, other = uuid4().hex, uuid4().hex
    first = book_request()
    first.job_id, first.session_id = uuid4().hex, session
    clear = pb.ClearHistoryRequest(session_id=session)
    initial = create_app(settings)
    async with (
        initial.router.lifespan_context(initial),
        grpc.aio.insecure_channel(settings.grpc_bind) as ch,
    ):
        original = await DecisionServiceStub(ch).Decide(first, metadata=auth)
    # Recreate the service and its pool before replaying the same job.
    app = create_app(settings)
    async with (
        app.router.lifespan_context(app),
        grpc.aio.insecure_channel(settings.grpc_bind) as ch,
    ):
        client = DecisionServiceStub(ch)
        try:
            assert await client.Decide(first, metadata=auth) == original
            assert len(requests) == 1
            discarded = direct_request(session, first.job_id)
            discarded.prompt = "未公示分支"
            await client.Decide(discarded, metadata=auth)
            second = direct_request(session, first.job_id)
            result = await client.Decide(second, metadata=auth)
            assert [e.observed_at for e in result.proposal.evidence] == [second.as_of, first.as_of]
            body = json.loads(requests[-1].content)
            assert [m["role"] for m in body["input"]] == ["user", "user", "assistant", "user"]
            assert json.loads(body["input"][2]["content"])["title"] == original.proposal.title
            assert "未公示分支" not in str(body)
            assert session not in str(body) and first.job_id not in str(body)
            with pytest.raises(grpc.aio.AioRpcError) as exc:
                await client.Decide(direct_request(other, first.job_id), metadata=auth)
            assert exc.value.code() == grpc.StatusCode.INVALID_ARGUMENT
            fresh = direct_request(other)
            result = await client.Decide(fresh, metadata=auth)
            assert len(result.proposal.evidence) == 1
            assert len(json.loads(requests[-1].content)["input"]) == 1
            new_survey = book_request()
            new_survey.job_id, new_survey.session_id = uuid4().hex, session
            new_survey.parent_job_id = second.job_id
            del new_survey.answers[:2]
            await client.Decide(new_survey, metadata=auth)
            result = await client.Decide(direct_request(session, new_survey.job_id), metadata=auth)
            assert "1 份匿名问卷，其中 0 份" in result.proposal.evidence[-1].fact
            with pytest.raises(grpc.aio.AioRpcError) as exc:
                await client.ClearHistory(clear)
            assert exc.value.code() == grpc.StatusCode.UNAUTHENTICATED
            await client.ClearHistory(clear, metadata=auth)
            await client.ClearHistory(clear, metadata=auth)
            for parent in (first.job_id, discarded.job_id, second.job_id):
                with pytest.raises(grpc.aio.AioRpcError) as exc:
                    await client.Decide(direct_request(session, parent), metadata=auth)
                assert exc.value.code() == grpc.StatusCode.INVALID_ARGUMENT
            await client.Decide(direct_request(other, fresh.job_id), metadata=auth)
            assert len(json.loads(requests[-1].content)["input"]) == 3
        finally:
            for sid in (session, other):
                await client.ClearHistory(pb.ClearHistoryRequest(session_id=sid), metadata=auth)


@pytest.mark.skipif(os.getenv("HTS_MYSQL_SMOKE") != "1", reason="requires migrated MySQL")
async def test_cleanup_waits_for_an_inflight_decision(
    live_env, provider, unused_tcp_port, monkeypatch
):
    from app.modules.decision.history import History

    provider("complete")
    db = DatabaseSettings()
    settings = Settings(
        _env_file=live_env,
        grpc_bind=f"127.0.0.1:{unused_tcp_port}",
        agent_database_url=db.agent_database_url,
        agent_database_public_key=db.agent_database_public_key,
    )
    auth = (("authorization", "Bearer test-token"),)
    ready, resume = asyncio.Event(), asyncio.Event()
    save = History.save

    async def pause_before_save(self, *args):
        ready.set()
        await resume.wait()
        await save(self, *args)

    monkeypatch.setattr(History, "save", pause_before_save)
    request = direct_request(uuid4().hex)
    clear = pb.ClearHistoryRequest(session_id=request.session_id)
    app = create_app(settings)
    async with (
        app.router.lifespan_context(app),
        grpc.aio.insecure_channel(settings.grpc_bind) as ch,
    ):
        client = DecisionServiceStub(ch)
        pending = client.Decide(request, metadata=auth)
        try:
            await asyncio.wait_for(ready.wait(), 5)
            with pytest.raises(grpc.aio.AioRpcError) as exc:
                await client.ClearHistory(clear, metadata=auth)
            assert exc.value.code() == grpc.StatusCode.UNAVAILABLE
        finally:
            resume.set()
            await pending
            await client.ClearHistory(clear, metadata=auth)
        with pytest.raises(grpc.aio.AioRpcError) as exc:
            await client.Decide(direct_request(request.session_id, request.job_id), metadata=auth)
        assert exc.value.code() == grpc.StatusCode.INVALID_ARGUMENT
