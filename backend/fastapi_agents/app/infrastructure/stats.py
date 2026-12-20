import asyncio
import logging

from sqlalchemy.exc import IntegrityError
from sqlalchemy.ext.asyncio import AsyncEngine

from app.common.config import DatabaseSettings
from app.infrastructure.database import agent_engine, agent_runs
from app.modules.decision.engine import RunUsage, Tool

logger = logging.getLogger(__name__)

INSERT_RUN = agent_runs.insert()


class RunStats:
    """Bounded background writes never extend an RPC deadline or retry the engine."""

    def __init__(self, settings: DatabaseSettings):
        self.db = agent_engine(settings) if settings.agent_database_url else None
        self.pending: set[asyncio.Task] = set()

    def record(self, job_id: str, result_code: str, elapsed_ms: int, usage: RunUsage):
        if self.db is None:
            return
        if len(self.pending) >= 64:
            logger.warning("stats queue full")
            return
        counts = {t.value: usage.tools[t] for t in Tool if usage.tools[t]}
        task = asyncio.create_task(
            self._insert(
                self.db,
                {
                    "job_id": job_id,
                    "result_code": result_code,
                    "elapsed_ms": elapsed_ms,
                    "tool_counts": counts,
                    "input_tokens": usage.input_tokens,
                    "output_tokens": usage.output_tokens,
                },
            )
        )
        self.pending.add(task)
        task.add_done_callback(self.pending.discard)

    async def _insert(self, db: AsyncEngine, row: dict):
        try:
            async with asyncio.timeout(2), db.begin() as conn:
                await conn.execute(INSERT_RUN, row)
        except IntegrityError as exc:
            # An idempotent replay must preserve the first run's usage.
            if exc.orig.args[0] != 1062:
                logger.warning("agent stats write failed (%s)", type(exc).__name__)
        except Exception as exc:  # noqa: BLE001 - statistics are best effort
            logger.warning("agent stats write failed (%s)", type(exc).__name__)

    async def close(self):
        if self.pending:
            await asyncio.gather(*self.pending, return_exceptions=True)
        if self.db is not None:
            await self.db.dispose()
