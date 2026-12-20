import os
from io import StringIO
from uuid import uuid4

import pytest
import sqlalchemy as sa
from alembic.config import Config
from alembic.script import ScriptDirectory
from pydantic import ValidationError

from alembic import command
from app.common.config import DatabaseSettings
from app.infrastructure.database import agent_engine, agent_runs
from app.infrastructure.stats import RunStats
from app.modules.decision.engine import RunUsage, Tool


def test_revision_chain_and_offline_sql():
    sql = StringIO()
    config = Config("alembic.ini", output_buffer=sql)
    assert len(ScriptDirectory.from_config(config).get_heads()) == 1
    command.upgrade(config, "head", sql=True)
    assert "CREATE TABLE agent_runs" in sql.getvalue()
    assert "CREATE TABLE agent_turns" in sql.getvalue()
    assert "hts_business" not in sql.getvalue()


def test_migrations_cannot_target_business_database():
    with pytest.raises(ValidationError):
        DatabaseSettings(
            _env_file=None, agent_database_url="mysql+asyncmy://test@127.0.0.1/hts_business"
        )
    assert RunStats(DatabaseSettings(_env_file=None, agent_database_url=None)).db is None


@pytest.mark.skipif(
    os.getenv("HTS_MYSQL_SMOKE") != "1", reason="requires migrated MySQL and test permissions"
)
async def test_mysql_statistics_round_trip(caplog):
    config = DatabaseSettings()
    engine = agent_engine(config)
    job_id = "migration-check-" + uuid4().hex
    predicate = agent_runs.c.job_id == job_id
    try:
        async with engine.connect() as connection:
            assert await connection.scalar(sa.text("SELECT DATABASE()")) == "hts_agent"
            assert await connection.scalar(sa.select(agent_runs.c.job_id).where(predicate)) is None

        stats = RunStats(config)
        usage = RunUsage(input_tokens=12, output_tokens=7)
        usage.count_call(Tool.WALK)
        usage.count_call(Tool.WALK)
        stats.record(job_id, "OK", 42, usage)
        await stats.close()
        replay = RunStats(config)
        replay.record(job_id, "OK", 1, RunUsage())
        await replay.close()
        assert "stats write failed" not in caplog.text
        try:
            async with engine.connect() as connection:
                result = await connection.execute(sa.select(agent_runs).where(predicate))
                assert dict(result.mappings().one()) == {
                    "job_id": job_id,
                    "result_code": "OK",
                    "elapsed_ms": 42,
                    "tool_counts": {"walk": 2},
                    "input_tokens": 12,
                    "output_tokens": 7,
                }
        finally:
            async with engine.begin() as connection:
                await connection.execute(agent_runs.delete().where(predicate))
    finally:
        await engine.dispose()
