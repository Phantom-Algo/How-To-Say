from contextlib import asynccontextmanager

import grpc
from fastapi import FastAPI

from app.common.config import MAX_MESSAGE_BYTES, Settings
from app.generated.decision_pb2_grpc import add_DecisionServiceServicer_to_server
from app.infrastructure.stats import RunStats
from app.modules.decision.engine import DecisionEngine, DemoEngine
from app.modules.decision.history import History
from app.modules.decision.live import LiveEngine
from app.modules.decision.rpc import DecisionService


def create_app(settings: Settings | None = None, engine: DecisionEngine | None = None) -> FastAPI:
    config = settings or Settings()

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        server = grpc.aio.server(
            options=[
                ("grpc.so_reuseport", 0),
                ("grpc.max_receive_message_length", MAX_MESSAGE_BYTES),
                ("grpc.max_send_message_length", MAX_MESSAGE_BYTES),
            ]
        )
        stats = RunStats(config)
        try:
            history = History(stats.db) if stats.db is not None else None
            runner = engine or (
                LiveEngine(config, history) if config.engine_mode == "live" else DemoEngine()
            )
            app.state.demo = isinstance(runner, DemoEngine)
            service = DecisionService(
                config.service_token.get_secret_value(),
                runner,
                stats,
                history,
                decision_seconds=config.decision_seconds,
            )
            add_DecisionServiceServicer_to_server(service, server)
            if not server.add_insecure_port(config.grpc_bind):
                raise RuntimeError("gRPC bind failed")
            await server.start()
            app.state.ready = True
            yield
        finally:
            app.state.ready = False
            await server.stop(grace=2)
            await stats.close()

    app = FastAPI(lifespan=lifespan, docs_url=None, redoc_url=None, openapi_url=None)
    app.state.ready = False

    @app.get("/healthz")
    async def health():
        return {"grpc_ready": app.state.ready, "demo": app.state.demo}

    return app
