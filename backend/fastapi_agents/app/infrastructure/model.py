"""DeepSeek Responses API configuration for a single decision."""

from contextlib import asynccontextmanager

from agents import ModelSettings, OpenAIResponsesModel, RunConfig
from openai import AsyncOpenAI

from app.common.config import Settings


@asynccontextmanager
async def model_runtime(settings: Settings):
    async with AsyncOpenAI(
        base_url=str(settings.deepseek_base_url),
        api_key=settings.deepseek_api_key.get_secret_value(),
        max_retries=0,
    ) as client:
        yield RunConfig(
            model=OpenAIResponsesModel(model=settings.model_name, openai_client=client),
            model_settings=ModelSettings(
                reasoning={"effort": settings.deepseek_reasoning_effort},
                store=False,
            ),
            tracing_disabled=True,
        )
