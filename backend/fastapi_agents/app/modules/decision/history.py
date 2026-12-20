from typing import Protocol

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncEngine

from app.infrastructure.database import agent_turns

from .models import DecisionInput, Proposal


class InvalidParent(Exception):
    """The requested history is outside this session or unavailable."""


class TurnHistory(Protocol):
    async def load(self, request: DecisionInput) -> tuple[list[dict], Proposal | None]: ...

    async def save(
        self, request: DecisionInput, messages: list[dict], proposal: Proposal
    ) -> None: ...


class History:
    def __init__(self, db: AsyncEngine):
        self.db = db

    async def load(self, request: DecisionInput) -> tuple[list[dict], Proposal | None]:
        # B chooses the published branch, not necessarily the latest finished job.
        query = select(agent_turns).where(agent_turns.c.session_id == request.session_id)
        async with self.db.connect() as conn:
            rows = {row.job_id: row for row in await conn.execute(query)}
        if saved := rows.get(request.job_id):
            if saved.parent_job_id != request.parent_job_id:
                raise InvalidParent
            return [], Proposal.model_validate(saved.messages_json["proposal"])
        turns = []
        parent = request.parent_job_id
        while parent:
            row = rows.pop(parent, None)
            if row is None:
                raise InvalidParent
            turns.append(row.messages_json["messages"])
            parent = row.parent_job_id
        return [item for turn in reversed(turns) for item in turn], None

    async def save(self, request: DecisionInput, messages: list[dict], proposal: Proposal):
        async with self.db.begin() as conn:
            await conn.execute(
                agent_turns.insert().values(
                    job_id=request.job_id,
                    session_id=request.session_id,
                    parent_job_id=request.parent_job_id,
                    messages_json={
                        "messages": messages,
                        "proposal": proposal.model_dump(mode="json"),
                    },
                )
            )

    async def clear(self, session_id: str):
        async with self.db.begin() as conn:
            await conn.execute(agent_turns.delete().where(agent_turns.c.session_id == session_id))
