"""Named Streamable HTTP connections for the C service."""

import httpx
from agents.mcp import MCPServerStreamableHttp, MCPServerStreamableHttpParams

from app.common.tool_config import ToolConfig, credential


class _QueryTransport(httpx.AsyncHTTPTransport):
    """Keep query credentials out of the SDK URL, HTTPX logs and status errors."""

    def __init__(self, query: dict[str, str]):
        super().__init__()
        self.query = query

    async def handle_async_request(self, request: httpx.Request) -> httpx.Response:
        wire_request = httpx.Request(
            request.method,
            request.url.copy_merge_params(self.query),
            headers=request.headers,
            stream=request.stream,
            extensions=request.extensions,
        )
        return await super().handle_async_request(wire_request)


def mcp_params(name: str, config: ToolConfig) -> MCPServerStreamableHttpParams:
    if name not in config.mcp_servers:
        raise ValueError(f"Unknown MCP server: {name}")
    server = config.mcp_servers[name]
    query = {key: credential(env) for key, env in server.query_env.items()}
    headers = {key: credential(env) for key, env in server.headers_env.items()}

    def client_factory(**kwargs) -> httpx.AsyncClient:
        if query:
            kwargs["transport"] = _QueryTransport(query)
        return httpx.AsyncClient(**kwargs)

    return {
        "url": str(server.url),
        "headers": headers,
        "httpx_client_factory": client_factory,
        "timeout": server.timeout_seconds,
        "sse_read_timeout": server.timeout_seconds,
    }


def mcp_server(name: str, config: ToolConfig) -> MCPServerStreamableHttp:
    """Open the returned server with async with in the task that will close it."""
    return MCPServerStreamableHttp(
        name=name,
        params=mcp_params(name, config),
        client_session_timeout_seconds=config.mcp_servers[name].timeout_seconds,
    )
