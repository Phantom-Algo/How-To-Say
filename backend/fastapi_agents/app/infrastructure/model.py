"""I6 factory for a future DecisionEngine. The demo never creates a model client."""

from contextlib import asynccontextmanager

from agents import ModelSettings, OpenAIChatCompletionsModel, RunConfig, set_tracing_disabled
from openai import AsyncOpenAI

from app.common.config import Settings


@asynccontextmanager
async def model_runtime(settings: Settings):
    if not settings.deepseek_api_key:
        raise ValueError("DEEPSEEK_API_KEY is required for model calls")
    set_tracing_disabled(True)
    async with AsyncOpenAI(
        base_url="https://api.deepseek.com",
        api_key=settings.deepseek_api_key.get_secret_value(),
        max_retries=0,
    ) as client:
        yield RunConfig(
            model=OpenAIChatCompletionsModel(model=settings.model_name, openai_client=client),
            model_settings=ModelSettings(extra_body={"thinking": {"type": "disabled"}}),
            tracing_disabled=True,
        )
