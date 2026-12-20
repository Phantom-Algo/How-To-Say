import re
from datetime import datetime
from typing import Annotated, Literal, Self

from pydantic import (
    AwareDatetime,
    BaseModel,
    ConfigDict,
    Field,
    StringConstraints,
    field_validator,
    model_validator,
)


class Contract(BaseModel):
    model_config = ConfigDict(
        extra="forbid", hide_input_in_errors=True, revalidate_instances="always"
    )


Key = Annotated[str, StringConstraints(min_length=1, max_length=64)]
Line = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=120)]


class Section(Contract):
    key: Key
    title: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=20)]


class Entry(Contract):
    key: Key
    text: str = Field(max_length=300, repr=False)

    @field_validator("text")
    @classmethod
    def normalize_blank(cls, value: str) -> str:
        return value if value.strip() else ""


class Answer(Contract):
    entries: list[Entry] = Field(min_length=1, max_length=10, repr=False)


class DecisionInput(Contract):
    job_id: Key
    goal: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=500)]
    prompt: str = Field(max_length=1000, repr=False)
    session_id: str = Field(default="", max_length=64)
    parent_job_id: str = Field(default="", max_length=64)
    input_type: Literal["QUESTIONNAIRE", "DIRECT"] = "QUESTIONNAIRE"
    sections: list[Section] = Field(max_length=10)
    answers: list[Answer] = Field(max_length=200, repr=False)
    as_of: AwareDatetime

    @model_validator(mode="after")
    def validate_sections(self) -> Self:
        if self.parent_job_id and (not self.session_id or self.parent_job_id == self.job_id):
            raise ValueError("invalid parent")
        if self.input_type == "DIRECT":
            if (
                not self.session_id.strip()
                or not self.prompt.strip()
                or self.sections
                or self.answers
            ):
                raise ValueError("invalid direct input")
            return self
        if not self.sections or not self.answers:
            raise ValueError("questionnaire requires submissions")
        keys = {s.key for s in self.sections}
        if len(keys) != len(self.sections) or len({s.title for s in self.sections}) != len(keys):
            raise ValueError("duplicate section")
        for answer in self.answers:
            if len(answer.entries) != len(keys) or {e.key for e in answer.entries} != keys:
                raise ValueError("entries must cover each key exactly once")
        return self


class Evidence(Contract):
    source: Literal["group", "amap_mcp", "open_meteo", "campus_demo"]
    fact: Line
    observed_at: AwareDatetime

    @field_validator("observed_at", mode="before")
    @classmethod
    def check_time(cls, value: object) -> object:
        if isinstance(value, datetime):
            return value
        if not isinstance(value, str) or not re.fullmatch(
            r"[0-9]{4}-[0-9]{2}-[0-9]{2}[Tt][0-9]{2}:[0-9]{2}:[0-9]{2}(?:[.][0-9]+)?(?:[Zz]|[+-][0-9]{2}:[0-9]{2})",
            value,
        ):
            raise ValueError("expected RFC 3339 timestamp")
        return value


class Conflict(Contract):
    issue: Line
    chosen: Line
    reason: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=200)]
    basis: Literal["MAJORITY", "TIE", "FEASIBILITY"]


class ProposalDraft(Contract):
    title: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=80)]
    action: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=250)]
    reasons: list[Line] = Field(min_length=1, max_length=4)
    warnings: list[
        Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=150)]
    ] = Field(max_length=6)
    conflicts: list[Conflict]


class Proposal(ProposalDraft):
    evidence: list[Evidence] = Field(min_length=1, max_length=6)
    mode: Literal["LIVE", "DEGRADED", "DEMO"]

    @model_validator(mode="after")
    def validate_sources(self) -> Self:
        if self.mode != "DEMO" and any(e.source == "campus_demo" for e in self.evidence):
            raise ValueError("synthetic evidence requires DEMO")
        if self.mode == "DEGRADED" and not self.warnings:
            raise ValueError("missing degradation warning")
        return self
