# C · 决策服务

[统一启动](../README.md) · [逐项开发说明](../../docs/tasks/C/README.md) · [配置模板](.env.example) · [统计库迁移](alembic/versions/)

在本目录执行 `make setup`，按 uv.lock 安装 Python 3.12 依赖并从仓库唯一的 decision.proto 生成 app/generated。执行 `make test` 会在临时端口启动真实 grpc.aio 服务，独立于 Java 和 MySQL。运行 `make run` 需要配置 SERVICE_TOKEN。HTTP 只有 GET /healthz，默认端口 8100。gRPC 默认端口 50051。不要并行启动两个 worker。

| 代码 | 已有行为 |
|---|---|
| [main.py](app/main.py) | create_app(settings, engine) 注入服务，lifespan 绑定和停止 gRPC |
| [rpc.py](app/modules/decision/rpc.py) | 认证、解码、校验、超时控制、错误映射和统计，job_id 由服务端回填 |
| [models.py](app/modules/decision/models.py) | DecisionInput、Proposal 和嵌套模型，校验题目覆盖、来源与模式 |
| [engine.py](app/modules/decision/engine.py) | DecisionEngine 接口、DemoEngine、按请求记录 Token 和工具调用的 RunUsage |
| [history.py](app/modules/decision/history.py#L23) | 按会话和公示父任务还原历史、保存本轮增量、删除旧会话所有分支 |
| [model.py](app/infrastructure/model.py) | 通过 OpenAIResponsesModel 接入 DeepSeek，关闭追踪和客户端重试 |
| [database.py](app/infrastructure/database.py) | SQLAlchemy Core 表定义和异步连接工厂，应用写入与 Alembic 共用 |
| [stats.py](app/infrastructure/stats.py) | 只接收任务号、结果码、耗时、输入输出 Token 和工具调用次数，最多 64 个待写任务 |

## 本机试用

在本目录完成 `make setup`，按 [.env.example](.env.example#L1) 配好 SERVICE_TOKEN、模型和工具凭据，运行 `make trial` 后打开 [群决策试用](http://127.0.0.1:8110/)。试用进程独立于正式服务，始终调用真实模型，提交会消耗额度。仅使用公开问题或合成问卷，无需 Java 和数据库。

- 直接提问，或为每名成员填一行“想要的”和“不想要的”。两栏分别选填，空答保留。生成提案后可查看取舍、核实项、工具调用和来源。
- 追问会沿用最近一批问卷。再次提交问卷时以新批次为准。右上角切换历史提案，追问从最新一轮继续。刷新、断开连接、载入示例或新建讨论都会清空本机上下文。
- 页面模拟匿名答卷输入。正式账号、群成员隔离和投票由业务端负责。

## 决策引擎

默认 `ENGINE_MODE=demo` 回放固定样例，供 B 的 GrpcSmokeTest 使用。切到 `live` 后，[LiveEngine.decide](app/modules/decision/live.py#L65) 按 B 选择的有效历史追加群主消息，问卷轮再追加匿名问卷。每次生成前读取 [INSTRUCTIONS.md](app/modules/decision/INSTRUCTIONS.md#先确定谁支持什么)，修改后下一次生成生效。六组示例指导模型按独立人数取舍并处理平票、排斥意见、客观限制、互斥组合和未知预报。模型只生成标题、行动、理由、待确认项和分歧。C 用群主发送时间或问卷批次和收集时间生成 group 证据。直接输入引用历史问卷时另列该批次证据，有待确认项返回 DEGRADED，否则返回 LIVE。

在本目录的 `.env` 中配置下列参数。密钥使用 `DEEPSEEK_API_KEY`，可由当前终端环境提供，环境变量优先于文件。SDK 在基础地址后自动追加 `/responses`。思考强度支持 `none`（关闭）、`low`、`high`、`max`，见 [DeepSeek 接口说明](https://api-docs.deepseek.com/zh-cn/api/create-response/)。

```dotenv
ENGINE_MODE=live
MODEL_NAME=deepseek-flash
DEEPSEEK_BASE_URL=https://api.deepseek.com
DEEPSEEK_REASONING_EFFORT=none
```

修改后重启服务。执行 `ENGINE_MODE=live make run` 可临时启用真实引擎。`/healthz` 返回 `demo: false` 表示已选择 LiveEngine。模型账户和输出可通过下面的合成读书会问卷单独验证，会产生 API 费用。

`DECISION_SECONDS` 是 C 的单次决策处理预算（秒，默认 45，须为正整数）。实际截止时间取它和 B 传入的 gRPC deadline 剩余时间中的较小值；因此把它调得比 B 的 `agent.grpc-deadline-seconds` 更大不会延长等待。修改后需重启服务。

```sh
make proto
HTS_DEEPSEEK_SMOKE=1 .venv/bin/python -m pytest -q -s tests/test_live.py::test_deepseek_responses
```

带 session_id 的 live 决策需要完成下方迁移。历史存储失败返回错误，旧版单次问卷仍可独立运行。当前由模型理解并统计偏好，程序化分批聚合见 [C4](../../docs/tasks/C/README.md#c4按独立人数聚合处理长问卷)。

## Agent 工具联调

`ENGINE_MODE=live` 在创建引擎时读取下方 JSON，修改配置后重启。每次新决策连接高德并读取目录，按需使用地点搜索、周边、详情、地理编码、步行和天气。步行只接受本轮查得的端点。模型可先用 deepseek_search 搜索，再用 deepseek_fetch 读取返回的链接，也可读取群主给出的网页。服务缺少凭据或高德握手失败时，其余可用工具仍可使用。demo 不联网。

`current_time()` 返回当前北京时间与星期，相对日期按消息的 as_of 解释。`maps_weather` 查高德日预报。`hourly_rain(city, target_hour)` 使用 [Open-Meteo](https://open-meteo.com/en/docs) 返回的降水概率和气温，按北京时间整点筛选，如 `长沙市` 和 `2026-12-21T15:00`。默认 20 个城市，按 [open_meteo.cities](config/tools.json#L17) 增加 WGS84 参考点，顺序为纬度、经度。结果代表城市参考点。没有对应点位、时段或降水数据时返回未知。成功的小时预报附 open_meteo 证据。

C 按实际路线及高德日预报生成 amap_mcp 证据，网页来源写入理由。历史保留本轮消息和提案。提案文本和列表没有应用层上限，仍校验结构、必填项及来源，见[接口变更](../../docs/expected_conflicts/20261220-1540-design-提案输出长度.md#cf07-提案正文与列表)。超时、模型上下文和 gRPC 消息容量仍然适用。

在当前目录运行[真实公开问题](tests/test_agent_tools.py#L16)，会使用模型和工具额度。无需启动数据库或 Java。

```sh
HTS_AGENT_TOOLS_SMOKE=1 .venv/bin/python -m pytest -q -s tests/test_agent_tools.py
```

## 独立外部工具

高德 MCP 和 DeepSeek Search、Fetch 也可单独调用。独立验证工具无需启动 FastAPI、模型或数据库。

[默认 JSON](config/tools.json#L1) 定义连接地址、超时秒数和环境变量名。密钥只放在终端环境或当前目录的 `.env`，终端优先。高德读取 `AMAP_WEB_SERVICE_KEY`，DeepSeek 读取 `DEEPSEEK_API_KEY`。只检查当前选择的服务。设置 `TOOLS_CONFIG_FILE` 可切换到另一份受信任的 JSON，重新调用 `ToolConfig.load()` 生效。

- 在 `mcpServers` 下按名称添加 Streamable HTTP 服务，提供 `url` 与 `timeout_seconds`。`query_env` 和 `headers_env` 分别把查询参数名和请求头名映射到环境变量名，值按原文注入。禁止在 URL 中直接填写密钥。
- `deepseek.base_url` 指向网页工具根路径，与模型使用的 `DEEPSEEK_BASE_URL` 独立。两个工具共享一个 HTTPX 客户端。只在各自的异步上下文内使用连接和工具。

在本目录运行下例可查看工具名。高德会发起真实握手，创建 DeepSeek 工具本身不发请求。

```python
import asyncio
from app.common.tool_config import ToolConfig
from app.infrastructure.mcp import mcp_server
from app.modules.decision.tools import deepseek_tools

async def main():
    config = ToolConfig.load()
    async with mcp_server("amap", config) as server:
        print([tool.name for tool in await server.list_tools()])
    async with deepseek_tools(config) as (search, fetch):
        print(search.name, fetch.name)

asyncio.run(main())
```

| 调用入口 | 结果 |
| --- | --- |
| `await server.call_tool(name, arguments)` | 按高德目录传参，读取 MCP 的 isError 和 content。地点搜索未含坐标时，取 POI ID 调用 maps_search_detail |
| `deepseek_search(query, count)` | 关键词搜索，条数 1–50，省略时取 10。返回 results 数组，包含标题、链接、长短摘要、站点和日期 |
| `deepseek_fetch(url)` | 由 DeepSeek 读取单个公开网页，返回标题和 Markdown 正文。C 不访问目标站点 |

后两项是 SDK FunctionTool，调用示例见[独立测试](tests/test_tools.py#L17)。返回 JSON 字符串。空搜索结果为 `{"results":[]}`，失败含 error，HTTP 错误另含 status。网页资料未经事实核验。避免启用 SDK 的请求和回包调试日志。

```sh
# 默认只使用自编数据
.venv/bin/python -m pytest -q tests/test_tools.py
# 下列命令使用仓库默认 JSON，消耗对应账户额度
HTS_AMAP_SMOKE=1 .venv/bin/python -m pytest -q -s tests/test_tools.py::test_amap_live
HTS_DEEPSEEK_WEB_SMOKE=1 .venv/bin/python -m pytest -q -s tests/test_tools.py::test_deepseek_web_live
```

## Alembic 统计库迁移

本机预建 `hts_agent`，将连接信息写入本目录的 `.env`。Alembic 直接加载 [DatabaseSettings](app/common/config.py)，无需启动 FastAPI、生成协议代码或配置服务令牌。迁移和统计只接受 `127.0.0.1` 上的 `mysql+asyncmy` 连接，库名必须是 `hts_agent`。

```sh
# 首次使用先安装锁定依赖
uv sync --locked
make migrate       # alembic upgrade head
make db-check      # 当前版本到达 head，数据库结构与 metadata 一致
```

首次迁移执行 [0001](alembic/versions/0001_create_agent_runs.py)，创建 agent_runs 和版本表 alembic_version。[0002](alembic/versions/0002_add_agent_token_usage.py) 增加 input_tokens 和 output_tokens，旧记录填 0。已部署 0001 的库也需升级，迁移账号需要 ALTER 权限。重复执行 `make migrate` 只应用待处理版本。服务启动和普通单元测试不执行 DDL。空库初始化需要 CREATE 及维护版本表的读写权限。若使用独立迁移账号，可在运行命令时通过环境变量覆盖 AGENT_DATABASE_URL，运行期账号需要向 agent_runs 写入，并对 [0003](alembic/versions/0003_agent_turns.py#L13) 创建的 agent_turns 有 SELECT、INSERT、DELETE 权限。表内保留脱敏消息和已校验提案，直到群主清空或解散群。

**变更流程**　先修改 [SQLAlchemy 表定义](app/infrastructure/database.py)，再在已升级到最新版本的开发库生成新版本。审核升级和回滚内容，确认没有误删表或敏感列。已应用的版本保持不变。多人合并前检查只有一个 head。

```sh
.venv/bin/alembic revision --autogenerate -m "describe change"
.venv/bin/alembic heads
# 审核生成的版本后
make migrate
make db-check
```

**验证**　`make test` 默认不连接 MySQL。显式执行 `HTS_MYSQL_SMOKE=1 make test` 会测试跨轮回放和清空，并验证统计写入与去重，需对 agent_runs 有 SELECT、INSERT、DELETE 权限。若已有手工创建的表但缺少版本记录，先检查结构和备份，不要直接覆盖历史。首版降级会删除统计表。

## 本地配置

AGENT_DATABASE_URL 留空时无法使用多轮 live、历史清理与统计。启用时按模板设置 mysql+asyncmy，密码要做 URL 编码。使用 MySQL 8+ 的密码认证时，如首次连接出现 2061，可把可信 MySQL 实例的 **public_key.pem** 路径写到 AGENT_DATABASE_PUBLIC_KEY。不要使用私钥。统计失败检查服务日志中的异常类型和数据库授权，禁止打印连接串、工具参数或原始异常。
