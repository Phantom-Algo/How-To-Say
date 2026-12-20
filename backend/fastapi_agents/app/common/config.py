from pathlib import Path
from typing import Literal, Self

from pydantic import Field, HttpUrl, SecretStr, field_validator, model_validator
from pydantic_settings import BaseSettings, SettingsConfigDict
from sqlalchemy.engine import make_url
from sqlalchemy.exc import ArgumentError

CONTRACTS = Path(__file__).resolve().parents[4] / "docs" / "infra"
MAX_MESSAGE_BYTES = 4 * 1024 * 1024
DEFAULT_DECISION_SECONDS = 45


class DatabaseSettings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", extra="ignore", hide_input_in_errors=True)
    agent_database_url: SecretStr | None = None
    agent_database_public_key: str = ""

    @field_validator("agent_database_url")
    @classmethod
    def check_database(cls, value: SecretStr | None) -> SecretStr | None:
        if not value or not value.get_secret_value():
            return None
        try:
            url = make_url(value.get_secret_value())
        except (ValueError, ArgumentError):
            raise ValueError("invalid agent database URL") from None
        if (
            url.drivername != "mysql+asyncmy"
            or url.database != "hts_agent"
            or url.host != "127.0.0.1"
            or url.query
        ):
            raise ValueError("expected local hts_agent database")
        return value


class Settings(DatabaseSettings):
    grpc_bind: str = Field("127.0.0.1:50051", pattern=r"^127\.0\.0\.1:[1-9][0-9]{0,4}$")
    decision_seconds: int = Field(DEFAULT_DECISION_SECONDS, gt=0)
    service_token: SecretStr
    engine_mode: Literal["demo", "live"] = "demo"
    model_name: str = ""
    deepseek_base_url: HttpUrl | None = None
    deepseek_reasoning_effort: Literal["none", "low", "high", "max"] | None = None
    deepseek_api_key: SecretStr | None = None
    amap_key: SecretStr | None = None

    @model_validator(mode="after")
    def check_live_settings(self) -> Self:
        if self.engine_mode == "live":
            if not self.deepseek_api_key or not self.deepseek_api_key.get_secret_value().strip():
                raise ValueError("live requires DEEPSEEK_API_KEY")
            if not self.model_name.strip():
                raise ValueError("live requires MODEL_NAME")
            if not self.deepseek_base_url:
                raise ValueError("live requires DEEPSEEK_BASE_URL")
            if not self.deepseek_reasoning_effort:
                raise ValueError("live requires DEEPSEEK_REASONING_EFFORT")
        return self

    @field_validator("grpc_bind")
    @classmethod
    def check_port(cls, value: str) -> str:
        if int(value.split(":")[1]) > 65535:
            raise ValueError("invalid port")
        return value

    @field_validator("service_token")
    @classmethod
    def check_token(cls, value: SecretStr) -> SecretStr:
        token = value.get_secret_value()
        if not token.isascii() or not token.isprintable() or " " in token or not token:
            raise ValueError("set SERVICE_TOKEN to a non-empty ASCII token")
        return value
