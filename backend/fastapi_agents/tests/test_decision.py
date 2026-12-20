import asyncio
import json
from contextlib import asynccontextmanager
from unittest.mock import AsyncMock

import grpc
import httpx
import pytest
from google.protobuf.json_format import ParseDict
from pydantic import ValidationError

from app.common.config import CONTRACTS, MAX_MESSAGE_BYTES, Settings
from app.generated import decision_pb2 as pb
from app.generated.decision_pb2_grpc import DecisionServiceStub
from app.main import create_app
from app.modules.decision.engine import DemoEngine, RunUsage, Tool
from app.modules.decision.models import Proposal
from app.modules.decision.rpc import decode_request

SAMPLES = json.loads((CONTRACTS / "grpc-examples.json").read_text(encoding="utf-8"))
AUTH = (("authorization", "Bearer test-token"),)


def sample():
    return ParseDict(SAMPLES["DecisionRequest"], pb.DecisionRequest())


@asynccontextmanager
async def service(port, engine=None, **overrides):
    bind = f"127.0.0.1:{port}"
    config = Settings(
        _env_file=None,
        engine_mode="demo",
        service_token="test-token",
        grpc_bind=bind,
        agent_database_url=None,
        **({"decision_seconds": 45} | overrides),
    )
    app = create_app(config, engine)
    async with app.router.lifespan_context(app), grpc.aio.insecure_channel(bind) as channel:
        yield app, DecisionServiceStub(channel)
    assert not app.state.ready


def test_direct_and_clear_examples():
    direct = decode_request(ParseDict(SAMPLES["DirectRequest"], pb.DecisionRequest()))
    clear = ParseDict(SAMPLES["ClearHistoryRequest"], pb.ClearHistoryRequest())
    assert direct.input_type == "DIRECT"
    assert direct.session_id == clear.session_id
    assert direct.parent_job_id and not direct.sections and not direct.answers


async def test_demo_and_health(unused_tcp_port):
    async with service(unused_tcp_port) as (app, client):
        async with httpx.AsyncClient(
            transport=httpx.ASGITransport(app=app), base_url="http://local"
        ) as http:
            assert (await http.get("/healthz")).json() == {"grpc_ready": True, "demo": True}
            assert (await http.post("/decide")).status_code == 404
            assert (await http.get("/docs")).status_code == 404
        req = sample()
        req.job_id = "other"
        result = await client.Decide(req, metadata=AUTH, timeout=3)
        expected = ParseDict(SAMPLES["DecisionResult"], pb.DecisionResult())
        expected.job_id = "other"
        assert result == expected
        assert decode_request(req).answers[0].entries[-1].text == ""


async def test_input_and_metadata_rejected_before_engine(unused_tcp_port):
    engine = AsyncMock()
    async with service(unused_tcp_port, engine) as (_, client):
        for headers in ((), AUTH * 2, (("authorization", "Bearer wrong"),)):
            with pytest.raises(grpc.aio.AioRpcError) as exc:
                await client.Decide(sample(), metadata=headers, timeout=3)
            assert exc.value.code() == grpc.StatusCode.UNAUTHENTICATED
        for field in ("as_of", "job_id", "answers", "goal", "sections"):
            req = sample()
            req.ClearField(field)
            with pytest.raises(grpc.aio.AioRpcError) as exc:
                await client.Decide(req, metadata=AUTH, timeout=3)
            assert exc.value.code() == grpc.StatusCode.INVALID_ARGUMENT
        engine.decide.assert_not_called()


async def test_rpc_max_size_and_unicode(unused_tcp_port):
    request = pb.DecisionRequest(job_id="full", goal="🌙" * 500, as_of=sample().as_of)
    for i in range(10):
        request.sections.add(key=str(i), title=str(i))
    for _ in range(200):
        answer = request.answers.add()
        for section in request.sections:
            answer.entries.add(key=section.key, text="🌙" * 300)
    assert 2_400_000 < request.ByteSize() < MAX_MESSAGE_BYTES
    async with service(unused_tcp_port) as (_, client):
        assert (await client.Decide(request, metadata=AUTH, timeout=4)).job_id == "full"
    request.answers[-1].entries[-1].text += "x"
    with pytest.raises(ValidationError):
        decode_request(request)


async def test_cancel_stops_engine(unused_tcp_port):
    entered, stopped = asyncio.Event(), asyncio.Event()

    async def slow(*args):
        entered.set()
        try:
            await asyncio.sleep(30)
        finally:
            stopped.set()

    engine = AsyncMock()
    engine.decide.side_effect = slow
    async with service(unused_tcp_port, engine) as (_, client):
        call = client.Decide(sample(), metadata=AUTH, timeout=3)
        await asyncio.wait_for(entered.wait(), 2)
        call.cancel()
        await asyncio.wait_for(stopped.wait(), 2)


def test_decision_seconds_from_environment(monkeypatch):
    monkeypatch.setenv("DECISION_SECONDS", "12")
    assert Settings(_env_file=None, service_token="test-token").decision_seconds == 12


@pytest.mark.parametrize("value", [0, -1])
def test_decision_seconds_must_be_positive(value):
    with pytest.raises(ValidationError):
        Settings(_env_file=None, service_token="test-token", decision_seconds=value)


async def test_decision_budget_config_is_applied(unused_tcp_port):
    entered = asyncio.Event()

    async def slow(*args):
        entered.set()
        await asyncio.sleep(30)

    engine = AsyncMock()
    engine.decide.side_effect = slow
    async with service(unused_tcp_port, engine, decision_seconds=1) as (_, client):
        with pytest.raises(grpc.aio.AioRpcError) as exc:
            await client.Decide(sample(), metadata=AUTH, timeout=4)
        assert exc.value.code() == grpc.StatusCode.DEADLINE_EXCEEDED
        assert exc.value.details() == "decision failed"
        assert entered.is_set()


@pytest.mark.parametrize(
    "value,code",
    [
        (RuntimeError("secret"), grpc.StatusCode.UNAVAILABLE),
        (TimeoutError(), grpc.StatusCode.DEADLINE_EXCEEDED),
        ({"private": "secret"}, grpc.StatusCode.DATA_LOSS),
    ],
)
async def test_safe_errors(unused_tcp_port, value, code):
    engine = AsyncMock()
    if isinstance(value, Exception):
        engine.decide.side_effect = value
    else:
        engine.decide.return_value = value
    async with service(unused_tcp_port, engine) as (_, client):
        with pytest.raises(grpc.aio.AioRpcError) as exc:
            await client.Decide(sample(), metadata=AUTH, timeout=3)
        assert exc.value.code() == code
        assert "secret" not in exc.value.details()


def test_shape_and_source_guards():
    req = sample()
    req.sections[1].title = " " + req.sections[0].title
    with pytest.raises(ValidationError):
        decode_request(req)
    req = sample()
    req.answers[0].entries[0].key = "avoid"
    with pytest.raises(ValidationError):
        decode_request(req)
    data = DemoEngine().proposal.model_dump()
    with pytest.raises(ValidationError):
        Proposal.model_validate(dict(data, mode="LIVE"))
    with pytest.raises(ValidationError):
        Settings(
            _env_file=None,
            service_token="abc",
            agent_database_url="mysql+asyncmy://a@127.0.0.1/hts_business",
        )


def test_tool_counts_are_per_request():
    usage = RunUsage()
    for _ in range(12):
        usage.count_call(Tool.SEARCH)
    usage.count_call(Tool.WALK)
    assert usage.tools == {Tool.SEARCH: 12, Tool.WALK: 1}
    assert not RunUsage().tools


async def test_invalid_timestamp_rejected_before_engine(unused_tcp_port):
    engine = AsyncMock()
    async with service(unused_tcp_port, engine) as (_, client):
        request = sample()
        request.as_of.nanos = -1
        with pytest.raises(grpc.aio.AioRpcError) as exc:
            await client.Decide(request, metadata=AUTH, timeout=3)
        assert exc.value.code() == grpc.StatusCode.INVALID_ARGUMENT
        engine.decide.assert_not_called()


@pytest.mark.parametrize("observed", [123, "123", "2026-12-18T17:35:00"])
def test_observation_requires_timezone(observed):
    data = DemoEngine().proposal.model_dump()
    data["evidence"][0]["observed_at"] = observed
    with pytest.raises(ValidationError):
        Proposal.model_validate(data)
