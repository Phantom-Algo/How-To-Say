import json
from collections import Counter
from dataclasses import dataclass, field
from enum import StrEnum
from typing import Protocol

from app.common.config import CONTRACTS

from .models import DecisionInput, Proposal


class Tool(StrEnum):
    SEARCH = "search"
    DETAIL = "detail"
    WEB_SEARCH = "deepseek_search"
    WEB_FETCH = "deepseek_fetch"
    WALK = "walk"
    GEOCODE = "geocode"
    WEATHER = "weather"
    HOURLY_RAIN = "hourly_rain"
    CLOCK = "clock"
    COMPARE = "compare"


@dataclass
class RunUsage:
    input_tokens: int = 0
    output_tokens: int = 0
    tools: Counter[Tool] = field(default_factory=Counter)

    def count_call(self, tool: Tool) -> None:
        self.tools[tool] += 1


class DecisionOutputError(Exception):
    """The model did not produce a valid proposal."""


class DecisionEngine(Protocol):
    async def decide(self, request: DecisionInput, usage: RunUsage) -> Proposal: ...


class DemoEngine:
    def __init__(self) -> None:
        sample = json.loads((CONTRACTS / "grpc-examples.json").read_text(encoding="utf-8"))
        self.proposal = Proposal.model_validate(sample["DecisionResult"]["proposal"])
        if self.proposal.mode != "DEMO":
            raise ValueError("fixture must be DEMO")

    async def decide(self, request: DecisionInput, usage: RunUsage) -> Proposal:
        return self.proposal.model_copy(deep=True)
