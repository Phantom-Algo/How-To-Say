import json
from pathlib import Path

from agents import (
    Agent,
    ItemHelpers,
    ModelBehaviorError,
    ModelResponse,
    RunContextWrapper,
    RunHooks,
    Runner,
)
from openai import APITimeoutError

from app.common.config import Settings
from app.common.tool_config import ToolConfig
from app.infrastructure.model import model_runtime
from app.infrastructure.weather import SHANGHAI

from .engine import DecisionOutputError, RunUsage, Tool
from .history import TurnHistory
from .models import DecisionInput, Evidence, Proposal, ProposalDraft
from .tools import decision_tools
from .tools.amap import MAP_TOOLS

TOOL_NAMES = {
    **MAP_TOOLS,
    "deepseek_search": Tool.WEB_SEARCH,
    "deepseek_fetch": Tool.WEB_FETCH,
    "current_time": Tool.CLOCK,
    "hourly_rain": Tool.HOURLY_RAIN,
}
INSTRUCTIONS_PATH = Path(__file__).with_name("INSTRUCTIONS.md")


class DecisionHooks(RunHooks[RunUsage]):
    async def on_llm_end(
        self, context: RunContextWrapper[RunUsage], agent: Agent, response: ModelResponse
    ) -> None:
        # Record usage before the SDK validates the structured output.
        context.context.input_tokens += response.usage.input_tokens
        context.context.output_tokens += response.usage.output_tokens
        # A tool-only turn is valid. Empty or failed generations must still stop.
        if any(
            item.type == "function_call" and item.status in (None, "completed")
            for item in response.output
        ):
            return
        if not any(
            item.type == "message" and item.status == "completed" and ItemHelpers.extract_text(item)
            for item in response.output
        ):
            raise RuntimeError("missing model response")

    async def on_tool_start(self, context, agent, tool) -> None:
        context.context.count_call(TOOL_NAMES[tool.name])


class LiveEngine:
    def __init__(self, settings: Settings, history: TurnHistory | None = None):
        self.history = history
        self.settings = settings
        self.tools = ToolConfig.load()

    async def decide(self, request: DecisionInput, usage: RunUsage) -> Proposal:
        history = self.history if request.session_id else None
        prior = []
        if request.session_id:
            if history is None:
                raise RuntimeError("history storage unavailable")
            prior, saved = await history.load(request)
            if saved is not None:
                return saved
        titles = {section.key: section.title for section in request.sections}
        answers = [
            {titles[entry.key]: entry.text for entry in answer.entries}
            for answer in request.answers
        ]
        owner = {
            "source": "owner",
            "goal": request.goal,
            "prompt": request.prompt,
            "as_of": request.as_of.astimezone(SHANGHAI).isoformat(),
        }
        messages = [{"role": "user", "content": json.dumps(owner, ensure_ascii=False)}]
        if answers:
            survey = {"source": "questionnaire", "as_of": owner["as_of"], "answers": answers}
            messages.append({"role": "user", "content": json.dumps(survey, ensure_ascii=False)})
        instructions = INSTRUCTIONS_PATH.read_text(encoding="utf-8").strip()
        if not instructions:
            raise RuntimeError("Empty decision instructions")
        try:
            async with (
                model_runtime(self.settings) as config,
                decision_tools(self.tools, owner["goal"] + "\n" + owner["prompt"]) as (
                    tools,
                    amap,
                    forecasts,
                ),
            ):
                agent = Agent[RunUsage](
                    name="DecisionAgent",
                    instructions=instructions,
                    output_type=ProposalDraft,
                    tools=tools,
                    mcp_servers=[amap] if amap else [],
                )
                result = await Runner.run(
                    agent,
                    input=prior + messages,
                    context=usage,
                    hooks=DecisionHooks(),
                    run_config=config,
                    max_turns=None,
                )
        except APITimeoutError:
            raise TimeoutError from None
        except ModelBehaviorError:
            raise DecisionOutputError from None

        draft = result.final_output
        if not isinstance(draft, ProposalDraft):
            raise DecisionOutputError
        evidence = []
        observed_at = request.as_of
        if not answers:
            evidence.append(
                Evidence(source="group", fact="群主本轮提出决策要求。", observed_at=request.as_of)
            )
            for message in reversed(prior):
                if message["role"] == "user":
                    previous = json.loads(message["content"])
                    if previous["source"] == "questionnaire":
                        answers = previous["answers"]
                        observed_at = previous["as_of"]
                        break
        if answers:
            filled = sum(any(answer.values()) for answer in answers)
            batch = "本轮" if request.input_type == "QUESTIONNAIRE" else "最近一次问卷"
            evidence.append(
                Evidence(
                    source="group",
                    fact=f"{batch}收到 {len(answers)} 份匿名问卷，其中 {filled} 份填写了内容。",
                    observed_at=observed_at,
                )
            )
        if amap:
            evidence.extend(amap.routes)
            evidence.extend(amap.forecasts)
        evidence.extend(forecasts)
        proposal = Proposal(
            **draft.model_dump(),
            evidence=evidence,
            mode="DEGRADED" if draft.warnings else "LIVE",
        )
        if history is not None:
            messages.append({"role": "assistant", "content": draft.model_dump_json()})
            await history.save(request, messages, proposal)
        return proposal
