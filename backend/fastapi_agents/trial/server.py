"""Local playground with one in-memory conversation per WebSocket."""

import asyncio
from datetime import UTC, datetime
from pathlib import Path
from time import monotonic
from uuid import uuid4

from fastapi import FastAPI, WebSocket, WebSocketDisconnect
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, ValidationError
from starlette.middleware.trustedhost import TrustedHostMiddleware

from app.common.config import Settings
from app.modules.decision.engine import DecisionOutputError, RunUsage
from app.modules.decision.live import LiveEngine
from app.modules.decision.models import DecisionInput, Proposal


class Opinion(BaseModel):
    want: str
    avoid: str


class TrialInput(BaseModel):
    goal: str
    prompt: str
    opinions: list[Opinion]


class TrialHistory:
    """The socket handles turns sequentially and never replays another tab's history."""

    def __init__(self):
        self.messages = []

    async def load(self, request: DecisionInput):
        return self.messages.copy(), None

    async def save(self, request: DecisionInput, messages: list[dict], proposal: Proposal):
        self.messages.extend(messages)


def create_trial() -> FastAPI:
    settings = Settings(engine_mode="live", agent_database_url=None)
    app = FastAPI(openapi_url=None)
    app.add_middleware(TrustedHostMiddleware, allowed_hosts=["127.0.0.1", "localhost"])

    @app.websocket("/session")
    async def session(socket: WebSocket):
        if socket.headers.get("origin") != f"http://{socket.headers['host']}":
            await socket.close()
            return
        await socket.accept()
        engine = LiveEngine(settings, TrialHistory())
        session_id = uuid4().hex
        await socket.send_json({"model": settings.model_name})
        try:
            while True:
                raw = await socket.receive_text()
                try:
                    form = TrialInput.model_validate_json(raw)
                    request = DecisionInput(
                        job_id=uuid4().hex,
                        session_id=session_id,
                        as_of=datetime.now(UTC),
                        goal=form.goal,
                        prompt=form.prompt if form.opinions else form.prompt.strip() or form.goal,
                        input_type="QUESTIONNAIRE" if form.opinions else "DIRECT",
                        sections=[
                            {"key": "want", "title": "想要的"},
                            {"key": "avoid", "title": "不想要的"},
                        ]
                        if form.opinions
                        else [],
                        answers=[
                            {
                                "entries": [
                                    {"key": "want", "text": answer.want},
                                    {"key": "avoid", "text": answer.avoid},
                                ]
                            }
                            for answer in form.opinions
                        ],
                    )
                except ValidationError:
                    await socket.send_json(
                        {"error": "请填写讨论目标，并检查目标、补充要求与意见的长度。"}
                    )
                    continue
                usage = RunUsage()
                started = monotonic()
                try:
                    async with asyncio.timeout(settings.decision_seconds):
                        proposal = await engine.decide(request, usage)
                except TimeoutError:
                    await socket.send_json({"error": "本轮生成超时，输入已保留，请重试。"})
                except DecisionOutputError:
                    await socket.send_json({"error": "模型未返回有效提案，请重试。"})
                except Exception:  # noqa: BLE001 - never expose provider payloads
                    await socket.send_json({"error": "生成失败，请检查模型配置和网络后重试。"})
                else:
                    await socket.send_json(
                        {
                            "proposal": proposal.model_dump(mode="json"),
                            "tools": dict(usage.tools),
                            "elapsed": round(monotonic() - started, 1),
                            "tokens": usage.input_tokens + usage.output_tokens,
                        }
                    )
        except WebSocketDisconnect:
            return

    app.mount("/", StaticFiles(directory=Path(__file__).with_name("web"), html=True))
    return app
