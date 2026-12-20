"""Opt-in end-to-end cases. Only public questions go to real providers."""

import asyncio
import json
import os
from datetime import UTC, datetime
from time import monotonic

import pytest

from app.common.config import Settings
from app.modules.decision.engine import RunUsage, Tool
from app.modules.decision.live import DecisionHooks, LiveEngine
from app.modules.decision.models import DecisionInput


@pytest.mark.skipif(os.getenv("HTS_AGENT_TOOLS_SMOKE") != "1", reason="requires live providers")
@pytest.mark.parametrize(
    "case, goal, prompt",
    [
        (
            "changsha",
            "在长沙从湖南博物院步行到长沙博物馆，预留 20 分钟够吗？",
            "请用高德搜索这两个地标并查询步行路线，给出路程、步行时间和集合建议。",
        ),
        (
            "web",
            "我们做一个资料检索助手，想用 DeepSeek 独立 Search API 一次取 60 条结果，怎么设计？",
            "请先搜索 api-docs.deepseek.com 再打开官方网页搜索与抓取文档，核对 count 上限和 Fetch 返回的正文格式，给出开发建议。",
        ),
        (
            "hangzhou",
            "杭州西湖从断桥残雪步行到平湖秋月，安排半小时够吗？",
            "用高德搜索两个景点、核对步行路线，给出米数和预计用时。",
        ),
        (
            "combined",
            "普通周一想参观湖南博物院，从长沙博物馆步行过去，应该怎样安排行程？",
            "请搜索并打开湖南博物院官网的参观指南核对闭馆日，再用高德搜索两个地标并查步行时间，即便要改日期也请给出路程。",
        ),
    ],
    ids=["changsha", "web", "hangzhou", "combined"],
)
async def test_agent_live(case, goal, prompt, monkeypatch):
    settings = Settings(engine_mode="live", agent_database_url=None)
    request = DecisionInput(
        job_id=case,
        goal=goal,
        prompt=prompt,
        as_of=datetime.now(UTC),
        sections=[{"key": "q1", "title": "补充要求"}],
        answers=[{"entries": [{"key": "q1", "text": "以实际查到的资料为准"}]}],
    )
    usage = RunUsage()
    completed = []

    async def observe(self, context, agent, tool, result):
        data = json.loads(result)
        completed.append(tool.name if "error" not in data else tool.name + ":failed")

    monkeypatch.setattr(DecisionHooks, "on_tool_end", observe)
    started = monotonic()
    try:
        async with asyncio.timeout(settings.decision_seconds):
            proposal = await LiveEngine(settings).decide(request, usage)
    finally:
        print(
            case,
            settings.model_name,
            round(monotonic() - started, 2),
            completed,
            usage.input_tokens,
            usage.output_tokens,
        )
    print(proposal.mode, proposal.action, proposal.reasons, proposal.warnings)
    if case in ("web", "combined"):
        assert completed.index("deepseek_search") < completed.index("deepseek_fetch")
        assert usage.tools[Tool.WEB_SEARCH] and usage.tools[Tool.WEB_FETCH]
    if case == "web":
        assert (
            "50" in proposal.model_dump_json() and "markdown" in proposal.model_dump_json().lower()
        )
    else:
        assert completed.index("maps_text_search") < completed.index("maps_direction_walking")
        assert usage.tools[Tool.WALK] and any(e.source == "amap_mcp" for e in proposal.evidence)
        if case == "combined":
            assert "闭馆" in proposal.model_dump_json()


@pytest.mark.skipif(os.getenv("HTS_AGENT_TOOLS_SMOKE") != "1", reason="requires live providers")
@pytest.mark.parametrize(
    "case,goal,prompt,opinions,basis",
    [
        (
            "majority",
            "线上游戏今晚统一几点结束？",
            "我个人偏好早点结束。",
            [
                ["23:00", ""],
                ["晚上十一点", ""],
                ["23点", ""],
                ["20:00，一定八点结束，20点，20点！", "23:00 结束"],
            ],
            "MAJORITY",
        ),
        (
            "avoid",
            "会议统一订哪种饮料？",
            "只按问卷偏好选择，请说明各方向的支持和排斥人数，无需查价。",
            [["豆浆", "牛奶"], ["", "牛奶"], ["", ""]],
            None,
        ),
        (
            "bundle",
            "内部社团活动只能选一套时间和场地。",
            "只有周一大厅、周二露台、周三露台可用，三套都能订。无需外查。",
            [["周一大厅", ""]] * 3 + [["周二露台", ""]] * 2 + [["周三露台", ""]] * 2,
            "MAJORITY",
        ),
        (
            "tie",
            "线上读书会下期选哪一种题材？",
            "选一个主题。",
            [["科幻", ""], ["科幻", ""], ["历史", ""], ["历史", ""]],
            "TIE",
        ),
        (
            "closed",
            "内部会议选甲还是乙会议室？",
            "已确认甲室全天封闭维修，乙室可用。无需外查。",
            [["甲室", ""], ["甲室", ""], ["乙室", ""]],
            "FEASIBILITY",
        ),
        (
            "weather",
            "明天在长沙办活动，室内还是室外？",
            "先查现在的北京时间，再查长沙明天 15:00 的逐小时降水概率和气温，在理由里注明时间和概率。",
            [["降水概率达到50%就室内，否则室外", ""], ["同样按50%为界", ""]],
            None,
        ),
        (
            "daily",
            "明天长沙户外摄影穿什么？",
            "用高德查明天的天气概况，给穿衣建议。",
            [["想轻便", ""]],
            None,
        ),
    ],
    ids=["majority", "avoid", "bundle", "tie", "closed", "weather", "daily"],
)
async def test_live_rules(case, goal, prompt, opinions, basis):
    settings = Settings(engine_mode="live", agent_database_url=None)
    request = DecisionInput(
        job_id=case,
        goal=goal,
        prompt=prompt,
        as_of=datetime.now(UTC),
        sections=[{"key": "a", "title": "想要的"}, {"key": "b", "title": "不想要的"}],
        answers=[
            {"entries": [{"key": "a", "text": a}, {"key": "b", "text": b}]} for a, b in opinions
        ],
    )
    usage = RunUsage()
    async with asyncio.timeout(settings.decision_seconds):
        proposal = await LiveEngine(settings).decide(request, usage)
    print(
        case,
        proposal.action,
        proposal.conflicts,
        dict(usage.tools),
        [e.fact for e in proposal.evidence],
    )
    if basis:
        assert basis in [c.basis for c in proposal.conflicts]
        assert not usage.tools
    if case == "majority":
        assert "23" in proposal.action or "十一" in proposal.action
    elif case == "avoid":
        print(proposal.reasons)
        assert "豆浆" in proposal.action
        assert all(c.basis != "MAJORITY" for c in proposal.conflicts)
    elif case == "bundle":
        assert "周一" in proposal.action and "大厅" in proposal.action
    elif case == "tie":
        assert "人数持平，未形成多数" in proposal.model_dump_json()
    elif case == "closed":
        assert "乙" in proposal.action
    elif case == "weather":
        assert usage.tools[Tool.CLOCK] and usage.tools[Tool.HOURLY_RAIN]
        assert any(e.source == "open_meteo" and "15:00" in e.fact for e in proposal.evidence)
    elif case == "daily":
        assert all(c.basis != "MAJORITY" for c in proposal.conflicts)
        assert usage.tools[Tool.WEATHER] and any(e.source == "amap_mcp" for e in proposal.evidence)
