"""Deployment configuration for standalone tools. No credentials are stored in JSON."""

import os
from pathlib import Path
from typing import Annotated

from dotenv import dotenv_values
from pydantic import AnyHttpUrl, BaseModel, ConfigDict, Field, StringConstraints

DEFAULT_CONFIG = Path(__file__).resolve().parents[2] / "config" / "tools.json"
EnvName = Annotated[str, StringConstraints(pattern=r"^[A-Za-z_][A-Za-z0-9_]*$")]


class Endpoint(BaseModel):
    model_config = ConfigDict(extra="forbid", hide_input_in_errors=True)
    timeout_seconds: float = Field(gt=0, allow_inf_nan=False, strict=True)


class MCPConfig(Endpoint):
    url: AnyHttpUrl
    query_env: dict[str, EnvName] = Field(default_factory=dict)
    headers_env: dict[str, EnvName] = Field(default_factory=dict)


class DeepSeekConfig(Endpoint):
    base_url: AnyHttpUrl
    api_key_env: EnvName


class WeatherConfig(Endpoint):
    url: AnyHttpUrl
    cities: dict[
        str, tuple[Annotated[float, Field(ge=-90, le=90)], Annotated[float, Field(ge=-180, le=180)]]
    ]


class ToolConfig(BaseModel):
    model_config = ConfigDict(extra="forbid", hide_input_in_errors=True)
    mcp_servers: dict[str, MCPConfig] = Field(alias="mcpServers", default_factory=dict)
    deepseek: DeepSeekConfig | None = None
    open_meteo: WeatherConfig | None = None

    @classmethod
    def load(cls, path: Path | None = None) -> "ToolConfig":
        if path is None:
            override = _env_value("TOOLS_CONFIG_FILE")
            path = Path(override) if override else DEFAULT_CONFIG
        return cls.model_validate_json(path.read_bytes())


def _env_value(name: str) -> str | None:
    if name in os.environ:
        return os.environ[name]
    return dotenv_values(".env").get(name)


def credential(name: str) -> str:
    value = _env_value(name)
    if not value or not value.strip():
        raise ValueError(f"Missing tool credential: {name}")
    return value.strip()
