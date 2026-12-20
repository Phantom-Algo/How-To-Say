from pathlib import Path

import sqlalchemy as sa
from sqlalchemy.dialects import mysql
from sqlalchemy.ext.asyncio import AsyncEngine, create_async_engine

from app.common.config import DatabaseSettings

metadata = sa.MetaData()
agent_runs = sa.Table(
    "agent_runs",
    metadata,
    sa.Column("job_id", sa.String(64), primary_key=True),
    sa.Column("result_code", sa.String(32), nullable=False),
    sa.Column("elapsed_ms", mysql.INTEGER(unsigned=True), nullable=False),
    sa.Column("tool_counts", sa.JSON, nullable=False),
    sa.Column("input_tokens", mysql.INTEGER(unsigned=True), nullable=False, server_default="0"),
    sa.Column("output_tokens", mysql.INTEGER(unsigned=True), nullable=False, server_default="0"),
    mysql_engine="InnoDB",
    mysql_charset="utf8mb4",
    mysql_collate="utf8mb4_0900_bin",
)


agent_turns = sa.Table(
    "agent_turns",
    metadata,
    sa.Column("job_id", sa.String(64), primary_key=True),
    sa.Column("session_id", sa.String(64), nullable=False),
    sa.Column("parent_job_id", sa.String(64), nullable=False),
    sa.Column("messages_json", sa.JSON, nullable=False),
    sa.Column(
        "created_at", sa.DateTime, nullable=False, server_default=sa.func.current_timestamp()
    ),
    mysql_engine="InnoDB",
    mysql_charset="utf8mb4",
    mysql_collate="utf8mb4_0900_bin",
)
sa.Index("ix_agent_turns_session", agent_turns.c.session_id)


def agent_engine(settings: DatabaseSettings) -> AsyncEngine:
    url = settings.agent_database_url
    if url is None:
        raise ValueError("AGENT_DATABASE_URL is required for migrations")
    connect_args = {"charset": "utf8mb4"}
    if settings.agent_database_public_key:
        connect_args["server_public_key"] = Path(settings.agent_database_public_key).read_bytes()
    return create_async_engine(
        url.get_secret_value(),
        connect_args=connect_args,
        hide_parameters=True,
        pool_size=2,
        max_overflow=0,
    )
