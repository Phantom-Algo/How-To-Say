"""DeepSeek's standalone Search and Fetch APIs, independent of model inference."""

import httpx
from pydantic import AnyHttpUrl, BaseModel, Field

from app.common.tool_config import DeepSeekConfig, credential


class SearchHit(BaseModel):
    title: str
    url: AnyHttpUrl
    snippet: str
    summary: str
    site_name: str | None = None
    date: str | None = None


class SearchResults(BaseModel):
    results: list[SearchHit]


class Page(BaseModel):
    title: str
    content: str = Field(min_length=1)


def web_client(config: DeepSeekConfig) -> httpx.AsyncClient:
    return httpx.AsyncClient(
        base_url=str(config.base_url),
        headers={"Authorization": f"Bearer {credential(config.api_key_env)}"},
        timeout=config.timeout_seconds,
    )


async def search(client: httpx.AsyncClient, query: str, count: int) -> SearchResults:
    response = await client.post(
        "search", json={"query": query, "count": count, "need_content": False}
    )
    response.raise_for_status()
    return SearchResults.model_validate_json(response.content)


async def fetch(client: httpx.AsyncClient, url: str) -> Page:
    response = await client.post("fetch", json={"url": url})
    response.raise_for_status()
    return Page.model_validate_json(response.content)
