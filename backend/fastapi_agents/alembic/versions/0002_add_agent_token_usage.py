"""add agent token usage"""

import sqlalchemy as sa
from sqlalchemy.dialects import mysql

from alembic import op

revision = "0002"
down_revision = "0001"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column(
        "agent_runs",
        sa.Column("input_tokens", mysql.INTEGER(unsigned=True), server_default="0", nullable=False),
    )
    op.add_column(
        "agent_runs",
        sa.Column(
            "output_tokens", mysql.INTEGER(unsigned=True), server_default="0", nullable=False
        ),
    )


def downgrade() -> None:
    op.drop_column("agent_runs", "output_tokens")
    op.drop_column("agent_runs", "input_tokens")
