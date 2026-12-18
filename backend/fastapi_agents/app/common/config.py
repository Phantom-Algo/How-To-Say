from pathlib import Path

from pydantic import Field, SecretStr, field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict
from sqlalchemy.engine import make_url
from sqlalchemy.exc import ArgumentError

CONTRACTS = Path(__file__).resolve().parents[4] / "docs" / "infra"
MAX_MESSAGE_BYTES = 4 * 1024 * 1024
DECISION_SECONDS = 45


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
    service_token: SecretStr
    model_name: str = "deepseek-flash"
    deepseek_api_key: SecretStr | None = None
    amap_key: SecretStr | None = None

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
