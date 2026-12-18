"""Migrate the local agent database without starting FastAPI, gRPC or the model."""

import asyncio

from alembic.util import CommandError
from sqlalchemy.engine import Connection

from alembic import context
from app.common.config import DatabaseSettings
from app.infrastructure.database import agent_engine, metadata


def migrate(connection: Connection) -> None:
    context.configure(connection=connection, target_metadata=metadata, compare_type=True)
    with context.begin_transaction():
        context.run_migrations()


async def run_online() -> None:
    settings = DatabaseSettings()
    if settings.agent_database_url is None:
        raise CommandError("Set AGENT_DATABASE_URL for the local hts_agent database")
    engine = agent_engine(settings)
    try:
        async with engine.connect() as connection:
            await connection.run_sync(migrate)
    finally:
        await engine.dispose()


if context.is_offline_mode():
    context.configure(dialect_name="mysql", target_metadata=metadata, literal_binds=True)
    with context.begin_transaction():
        context.run_migrations()
else:
    asyncio.run(run_online())
