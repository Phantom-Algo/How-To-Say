"""Open-Meteo hourly values at a configured city reference point."""

from datetime import datetime
from typing import Annotated, Literal
from zoneinfo import ZoneInfo

import httpx
from pydantic import BaseModel, Field, ValidationError

from app.common.tool_config import WeatherConfig

SHANGHAI = ZoneInfo("Asia/Shanghai")


class Hourly(BaseModel):
    time: list[str]
    precipitation_probability: list[Annotated[int, Field(strict=True, ge=0, le=100)] | None]
    temperature_2m: list[float | None]


class Forecast(BaseModel):
    timezone: Literal["Asia/Shanghai"]
    hourly_units: dict[str, str]
    hourly: Hourly


async def hourly_weather(
    config: WeatherConfig, city: str, target: datetime
) -> tuple[int, float | None] | None:
    point = config.cities.get(city)
    if not point:
        return None
    try:
        async with httpx.AsyncClient(timeout=config.timeout_seconds) as client:
            response = await client.get(
                str(config.url),
                params={
                    "latitude": point[0],
                    "longitude": point[1],
                    "timezone": SHANGHAI.key,
                    "hourly": "precipitation_probability,temperature_2m",
                },
            )
            response.raise_for_status()
        forecast = Forecast.model_validate_json(response.content)
    except (httpx.HTTPError, ValidationError):
        return None
    units = forecast.hourly_units
    if units.get("precipitation_probability") != "%" or units.get("temperature_2m") != "°C":
        return None
    hourly = forecast.hourly
    hour = target.isoformat(timespec="minutes")
    for time, probability, temperature in zip(
        hourly.time, hourly.precipitation_probability, hourly.temperature_2m
    ):
        if time == hour and probability is not None:
            return probability, temperature
    return None
