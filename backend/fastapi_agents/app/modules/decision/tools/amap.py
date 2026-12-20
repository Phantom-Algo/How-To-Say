"""Read-only Amap MCP tools and route observations scoped to one Runner invocation."""

import json
from datetime import UTC, datetime

from agents.mcp import MCPServerStreamableHttp
from mcp.types import CallToolResult

from app.common.tool_config import ToolConfig
from app.infrastructure.mcp import mcp_params

from ..engine import Tool
from ..models import Evidence

MAP_TOOLS = {
    "maps_text_search": Tool.SEARCH,
    "maps_around_search": Tool.SEARCH,
    "maps_search_detail": Tool.DETAIL,
    "maps_geo": Tool.GEOCODE,
    "maps_direction_walking": Tool.WALK,
    "maps_weather": Tool.WEATHER,
}


class DecisionMap(MCPServerStreamableHttp):
    def __init__(self, config: ToolConfig, *, include_parking: bool):
        super().__init__(
            name="amap",
            params=mcp_params("amap", config),
            client_session_timeout_seconds=config.mcp_servers["amap"].timeout_seconds,
            cache_tools_list=True,
            tool_filter={"allowed_tool_names": list(MAP_TOOLS)},
            use_structured_content=True,
            failure_error_function=lambda ctx, error: '{"error":"高德查询失败"}',
        )
        self.include_parking = include_parking
        self.locations: dict[str, str] = {}
        self.poi_ids: set[str] = set()
        self.routes: list[Evidence] = []
        self.forecasts: list[Evidence] = []

    async def call_tool(self, tool_name, arguments, meta=None) -> CallToolResult:
        kind = MAP_TOOLS[tool_name]
        if kind == Tool.DETAIL and arguments.get("id") not in self.poi_ids:
            return CallToolResult(
                content=[], structuredContent={"error": "请先搜索地点并使用返回的 id"}
            )
        if tool_name == "maps_around_search" and arguments.get("location") not in self.locations:
            return CallToolResult(content=[], structuredContent={"error": "请先查询中心地标的坐标"})
        if kind == Tool.WALK:
            start, end = arguments.get("origin"), arguments.get("destination")
            if start not in self.locations or end not in self.locations or start == end:
                return CallToolResult(
                    content=[], structuredContent={"error": "请使用本轮查得的两个不同地点坐标"}
                )
        result = await super().call_tool(tool_name, arguments, meta)
        if result.isError or not result.content:
            return CallToolResult(content=[], structuredContent={"error": "高德未返回可用结果"})
        data = json.loads(result.content[0].text)
        if kind == Tool.SEARCH:
            pois = [
                {"id": poi["id"], "name": poi["name"], "address": poi.get("address")}
                for poi in data["pois"]
                if self.include_parking or "停车" not in poi["name"]
            ][:6]
            self.poi_ids.update(poi["id"] for poi in pois)
            data = {"pois": pois}
        elif kind == Tool.DETAIL:
            if data["id"] != arguments["id"] or not data.get("location"):
                return CallToolResult(content=[], structuredContent={"error": "地点与查询不匹配"})
            self.locations[data["location"]] = data["name"]
            data.pop("photo", None)
        elif kind == Tool.GEOCODE:
            choices = data["results"]
            if (
                len(choices) == 1
                and choices[0].get("location")
                and choices[0]["level"] not in {"省", "市", "区县", "乡镇"}
            ):
                self.locations[choices[0]["location"]] = arguments["address"]
        elif kind == Tool.WEATHER:
            if not data.get("forecasts"):
                return CallToolResult(content=[], structuredContent={"error": "日预报未知"})
            days = [
                f"{day['date']} 白天{day['dayweather']} {day['daytemp']}℃，夜间{day['nightweather']} {day['nighttemp']}℃"
                for day in data["forecasts"]
            ]
            self.forecasts.append(
                Evidence(
                    source="amap_mcp",
                    fact=data["city"] + "天气预报，" + "。".join(days) + "。",
                    observed_at=datetime.now(UTC),
                )
            )
        elif kind == Tool.WALK:
            route = data["route"]
            if not route["paths"] or route["origin"] != start or route["destination"] != end:
                return CallToolResult(
                    content=[], structuredContent={"error": "未获得匹配两端的路线"}
                )
            path = route["paths"][0]
            meters, seconds = int(path["distance"]), int(path["duration"])
            fact = f"{self.locations[start]}至{self.locations[end]}，步行约 {meters} 米，预计 {seconds} 秒。"
            self.routes.append(
                Evidence(source="amap_mcp", fact=fact, observed_at=datetime.now(UTC))
            )
            data = {
                "distance_m": meters,
                "duration_s": seconds,
                "minutes_rounded_up": (seconds + 59) // 60,
            }
        return CallToolResult(content=[], structuredContent=data)
