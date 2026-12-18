"""create agent runs"""

import sqlalchemy as sa
from sqlalchemy.dialects import mysql

from alembic import op

revision = "0001"
down_revision = None
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "agent_runs",
        sa.Column("job_id", sa.String(length=64), nullable=False),
        sa.Column("result_code", sa.String(length=32), nullable=False),
        sa.Column("elapsed_ms", mysql.INTEGER(unsigned=True), nullable=False),
        sa.Column("tool_counts", sa.JSON(), nullable=False),
        sa.Column("input_tokens", mysql.INTEGER(unsigned=True), nullable=False),
        sa.Column("output_tokens", mysql.INTEGER(unsigned=True), nullable=False),
        sa.PrimaryKeyConstraint("job_id"),
        mysql_charset="utf8mb4",
        mysql_collate="utf8mb4_0900_bin",
        mysql_engine="InnoDB",
    )


def downgrade() -> None:
    op.drop_table("agent_runs")
