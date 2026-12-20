"""Local time and weather observations for one decision."""

import json
from datetime import datetime
from typing import Annotated

from agents import FunctionTool, function_tool
from pydantic import Field

from app.common.tool_config import WeatherConfig
from app.infrastructure.weather import SHANGHAI, hourly_weather

from ..models import Evidence


@function_tool
async def current_time() -> str:
    """查询当前北京时间和星期。只在需要实际此刻时使用。"""
    now = datetime.now(SHANGHAI)
    return json.dumps(
        {
            "timezone": SHANGHAI.key,
            "now": now.isoformat(timespec="seconds"),
            "weekday": "星期" + "一二三四五六日"[now.weekday()],
        },
        ensure_ascii=False,
    )


def hourly_rain_tool(config: WeatherConfig, evidence: list[Evidence]) -> FunctionTool:
    @function_tool(
        failure_error_function=lambda ctx, error: (
            '{"error":"请提供城市及北京时间 YYYY-MM-DDTHH:00"}'
        )
    )
    async def hourly_rain(
        city: str,
        target_hour: Annotated[str, Field(pattern=r"^\d{4}-\d{2}-\d{2}T\d{2}:00$")],
    ) -> str:
        """查城市参考点指定整点的降水概率和气温。city 填城市名，target_hour 为北京时间 YYYY-MM-DDTHH:00。"""
        city = city.strip().removesuffix("市")
        target = datetime.strptime(target_hour, "%Y-%m-%dT%H:%M")
        values = await hourly_weather(config, city, target)
        if values is None:
            return '{"error":"该城市或时段暂无可用的逐小时预报，降水概率未知"}'
        probability, temperature = values
        now = datetime.now(SHANGHAI)
        fact = f"{city}参考点 {target:%Y-%m-%d %H:%M}（北京时间）预报降水概率 {probability}%"
        if temperature is not None:
            fact += f"，气温 {temperature:g}℃"
        observation = Evidence(source="open_meteo", fact=fact + "。", observed_at=now)
        evidence.append(observation)
        return observation.model_dump_json()

    return hourly_rain
