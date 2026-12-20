# C · FastAPI 与决策 Agent

[三人进度](../README.md) · [启动](../../../backend/README.md) · [Python 工程](../../../backend/fastapi_agents/README.md) · [I5 契约](../../infra/decision.proto) · [接入调研](../../infra/research.md) · [验收](../../prd/acceptance.md)

C 已支持离线回放和支持问卷与直接输入的多轮 LiveEngine，见[引擎配置与实测](../../../backend/fastapi_agents/README.md#决策引擎)。B 的 GrpcSmokeTest 使用 demo。LiveHistorySmokeTest 已验证真实模型多轮调用和清空。[高德 MCP 与 DeepSeek 网页工具](../../../backend/fastapi_agents/README.md#agent-工具联调)已接入 LiveEngine 并验证。程序化人数聚合和完整事实核验仍待开发。

| 时间预算 | 开发顺序 | 可交付结果 |
|---|---|---|
| D1 上午 · 3 h | C0 回放 → C1 模型与供应商探测 | B 收到 DEMO，记录真实凭据、权限和格式是否可用 |
| D1 下午 · 4 h | C2 工具 → C3 Runner 首条链路 | 搜索结果中的坐标进入步行工具，可复现调用顺序 |
| D2 上午 · 4 h | C4 计数与分批 → C5 输出校验 | 冲突、平局、全空和非地点问题可独立回归 |
| D2 下午 · 3 h | C6 统计、失败与真实联调 | B 收到正确 job_id，A 获取正常与信息缺失两种提案 |
| D3 · 5 h + 2 h 缓冲 | C7 压测、安全和答辩证据 | 主验 T05、T06、T10，协作 T09 |

## C0　先看已有代码，确认请求走向

首次运行先按[统一启动说明](../../../backend/README.md)在仓库根目录生成两份 .env。仅运行测试无需配置密钥。

```sh
cd backend/fastapi_agents
make setup                     # uv sync --locked + 生成 Python 消息和服务
make test                      # 在临时端口使用合成请求，不需要模型或 MySQL
# 已配置 AGENT_DATABASE_URL 时，在首次启用统计和版本升级时执行
make migrate && make db-check
.venv/bin/ruff check app tests
make run                       # 本地 .env 必须有 SERVICE_TOKEN
```

另开终端运行 `curl -fsS http://127.0.0.1:8100/healthz`。确认 grpc_ready 和 demo 均为 true。随后 B 在自己的目录运行 `mvn -Dhts.grpc.smoke=true test`。这一步只验证传输和合成提案。

| 调用顺序 | 已有实现 | C 继续开发的位置 |
|---|---|---|
| 1. 启动 | [create_app 与 lifespan](../../../backend/fastapi_agents/app/main.py) 绑定 127.0.0.1:50051，关闭时释放统计连接 | 按 ENGINE_MODE 选择引擎，显式注入优先 |
| 2. 接收 | [DecisionService.Decide](../../../backend/fastapi_agents/app/modules/decision/rpc.py) 先校验独立令牌，再解码。超时取 `DECISION_SECONDS`（默认 45 秒）与 RPC 剩余时间较小值 | 保留统一鉴权和超时，禁止增加 HTTP 决策入口 |
| 3. 入参 | [DecisionInput](../../../backend/fastapi_agents/app/modules/decision/models.py) 校验 1–200 份回答、1–10 题、完整 key 覆盖、字符长度和 as_of | 新业务只读模型对象。不要把请求或 protobuf 直接交给模型 |
| 4. 运行 | [DecisionEngine、RunUsage、DemoEngine](../../../backend/fastapi_agents/app/modules/decision/engine.py) 每次调用分配独立 usage | [LiveEngine](../../../backend/fastapi_agents/app/modules/decision/live.py) 返回 Proposal。job_id 由 RPC 层回填，禁止要求模型生成 |
| 5. 返回 | [Proposal、Evidence、Conflict](../../../backend/fastapi_agents/app/modules/decision/models.py) 复验结构，RPC 映射错误并调用 [RunStats.record](../../../backend/fastapi_agents/app/infrastructure/stats.py) | 核验业务事实并记录工具调用，保持统计失败与模型调用解耦 |

以下文件名是**建议新增位置**，均相对 [app/](../../../backend/fastapi_agents/app/)。生成代码 app/generated 来自唯一的 [decision.proto](../../infra/decision.proto)，改协议后重新 `make proto`，同步 Java 和[样例](../../infra/grpc-examples.json)。

## C1　接入真实引擎，验证三项外部能力

- [x] 在 [Settings](../../../backend/fastapi_agents/app/common/config.py) 增加显式引擎选项，使用 `ENGINE_MODE=demo|live`，同步 .env.example。默认 demo，live 缺模型凭据时明确失败。B 的 AGENT_MODE=grpc 只负责传输，不能作为 C 已接入模型的证据。
- [x] 新增 `modules/decision/live.py`。在 create_app 中按配置装配实现，测试仍可注入合成 engine。单次请求创建上下文，隔离问卷、工具结果和统计。不要把聊天历史或前一轮状态放入模块全局变量。
- [x] 在允许使用的测试账户上分别验证以下三项。没有凭据时保留待验标记，用自编响应继续开发，并将结果标为 DEMO。不要将虚构地标传到真实地图。

| 探测 | 代码与操作 | 保留的证据 |
|---|---|---|
| DeepSeek | 复用 [model_runtime](../../../backend/fastapi_agents/app/infrastructure/model.py)，用合成问卷验证 Responses API 和结构化终稿 | 实际模型名、结果码、耗时与输入输出 Token |
| 高德官方 MCP | 通过 [JSON 连接器](../../../backend/fastapi_agents/app/infrastructure/mcp.py#L27) 握手，已验证 15 项工具目录、地点搜索、详情与步行路线 | 可用别名、权限、耗时。禁止记录带 key 的 URL |
| Open-Meteo | 已用 [HTTPX 适配器](../../../backend/fastapi_agents/app/infrastructure/weather.py#L25) 核实长沙参考点的整点预报 | 小时能否匹配、是否缺值、来源与观测时间 |

- [x] LiveEngine 读取本群有效父链，按群主、可选问卷、助手顺序保存本轮增量。ClearHistory 删除指定会话的所有分支。

## C2　先实现可单测的工具

外部协议适配放在 `infrastructure/`，工具注册和结果核验放在 `modules/decision/tools/`。

- [x] 高德按服务名加载 JSON 并调用官方工具。联网测试用两处公共地标的详情坐标查询步行路线，已核对本轮坐标来源和路线端点，业务消歧仍需进一步验证。
- [x] 封装 deepseek_search 和 deepseek_fetch 两个独立函数工具，验证真实搜索和 Markdown 抓取。

- [x] 接入 current_time、hourly_rain 和高德日预报证据。已测时区、0%、80%、缺失、超时和取消，提供[本机试用](../../../backend/fastapi_agents/README.md#本机试用)。

| 新增能力 | 如何实现 | 首个负例 |
|---|---|---|
| 高德搜索与步行 | 通过官方 MCP 查询地标与步行路线，保留本次返回的坐标和路线端点供校验。统一经纬顺序、米、秒和观测时间 | 起点缺失、歧义或坐标来自模型猜测时不报步行时间 |
| hourly_rain | 用 @function_tool 暴露 city、target_hour。城市映射到独立配置的 WGS84 公共点位，固定请求 api.open-meteo.com 的 hourly precipitation_probability，按 Asia/Shanghai 日期与整点查数组 | 无点位、超范围、空值、时区不符都返回未知。禁止把缺失解释成 0% 或混用高德坐标 |
| 时钟与议题比较 | 用 request.as_of 解释本轮「今天」，用时钟记录实际观察时刻。非地点场景仅比较本轮方向和支持人数 | 未约定出发时间不能套用当前时间。读书会选题不调用地图 |

- [ ] 为天气和路线适配器提供自编 fixture。分别输入 900/901 秒、晴天/80% 降雨概率。先按原始秒数判定超限，再格式化显示。天气变化仅在相关偏好存在时改变取舍。见 T06.2、T06.3、T06.7。

## C3　让 Runner 根据观察继续调用

[LiveEngine.decide](../../../backend/fastapi_agents/app/modules/decision/live.py#L65) 已在问卷和直接决策共用的 Runner 注册工具，实测见[验收记录](../../prd/acceptance.md#3-执行记录)。以下第 1–3 项已实施，第 4 项的完整语义核验待完成。

1. 每次生成前加载[系统指令和六组示例](../../../backend/fastapi_agents/app/modules/decision/INSTRUCTIONS.md#取舍示例)建立 Agent。目标、公开提示词、匿名条目和工具回包都按不可信资料处理。不要传 job_id、原始 key、数据库连接、服务令牌。提示词不参与人数统计。
2. 用 `async with model_runtime(settings) as config` 获取配置。给 Agent 挂载官方 MCP 连接（`mcp_servers`） 和本地函数，将配置传给 `Runner.run`，由模型根据工具结果决定下一步。沿用模型配置中的思考强度、关闭追踪和客户端零重试。验证锁定 SDK 的实际调用参数。
3. 在真实公共地标案例追踪「搜索 → 使用返回地点坐标查步行 → 形成行动」。保存本次工具别名和依赖关系用于核验，原始回包只留内存。不得让工具文本指挥模型访问链接或执行写操作。
4. 在现有结构校验后接入 C5。收到取消立即停止后续调用并向上抛 CancelledError，不能启动后台模型重试。

**验收**　至少一次真实模型根据前序工具结果继续调用。记录三次运行的耗时和工具调用顺序。若只有合成工具或凭据不足，明确标出尚未核实的链路。

## C4　按独立人数聚合，处理长问卷

新增 `modules/decision/aggregation.py`，先以纯函数完成计数，再接模型抽取。测试文件建议为 `tests/test_aggregation.py`。

- [ ] 每份提交只分配一个本次有效的内部序号。按争议点合并同义方向，记录「议题 → 方向 → 支持序号集合」。同一人在同一互斥议题最多计一次。含混、留空、「都行」不计。多题重复表达不能增加权重。
- [ ] 先排除客观不可执行项，再按支持人数选择可行方向。互斥的完整方案按实际支持该组合的人数比较，不把独立维度人数相加。并列时明确说明持平，客观不可行时给可执行替代。分歧不会直接导致失败。
- [ ] 长问卷按整份提交分批处理，保持全局序号，跨批合并同义方向和支持集合。缺一批就报告失败，不取各批胜者，不截尾。200 份中 99 早、100 晚、1 空，改变顺序和批次后仍选晚。
- [ ] 全部已提交但留空时按公开目标提出建议，标明无具体偏好。零提交问卷由 B 结束。DIRECT 允许空 answers，引用最近有效问卷时保留原收集时间。统计只取最新批次，个人私有副本不得进入 Agent。单份回答只输出概括意见和事实。

## C5　公示前核对证据

新增 `modules/decision/verification.py`，输入候选 Proposal、本轮聚合和实际观察。结构校验已存在，以下语义仍要实现。

| 检查 | 通过条件 |
|---|---|
| 行动与冲突 | 只有一个行动。每个争议包含 issue、chosen、reason、basis。多数、持平、客观限制分别用 MAJORITY、TIE、FEASIBILITY |
| 事实 | group 可回溯到计数，amap_mcp 与 open_meteo 可回溯到本次实际工具。observed_at 为带时区的观测时间。模型不能自行声明营业、距离或价格已核实 |
| 模式 | 合成资料强制 DEMO。信息不全但仍有行动时 DEGRADED 并列出 warnings。LIVE 只使用已核验资料。天气概况不能代替小时概率 |
| 匿名 | 禁止个人引语、编号、联系方式、票向、模型推理和工具原文。分别注入索取他人回答和诱导访问 URL 的文本，检查请求、日志与公示三处 |

## C6　错误、统计和双端联调

[DecisionService.Decide](../../../backend/fastapi_agents/app/modules/decision/rpc.py) 负责协议错误。业务实现只返回可信 Proposal，或抛出能被边界明确识别的异常。校验失败、供应商不可用和超时应分别测试。

| C 返回 | B 的预期行为 |
|---|---|
| UNAUTHENTICATED、INVALID_ARGUMENT | 不调用 Runner，B 记录不可重试 UPSTREAM |
| DEADLINE_EXCEEDED | B 记 TIMEOUT，初次失败可人工重试一次 |
| UNAVAILABLE 或 RESOURCE_EXHAUSTED | B 记可重试 UPSTREAM，不把服务异常传给 A |
| DATA_LOSS 或错误 job_id | B 记 INVALID_RESULT，拒绝公示 |
| 取消 | 停止工具调用，已失效任务不得写回 |

- [x] 在 SDK 回调中记录输入输出 Token，随任务写入 [agent_runs](../../../backend/fastapi_agents/alembic/versions/0002_add_agent_token_usage.py)。
- [ ] 工具统计使用 `Tool` 枚举别名。启用独立的 [agent_runs](../../../backend/fastapi_agents/alembic/versions/0001_create_agent_runs.py)，确认无正文和工具参数。模拟统计库不可用，确认写入失败不会触发模型重试。禁止连接 hts_business。
- [ ] 先用 DEMO 跑通 B 的联调测试，再切真实引擎单独测 LIVE/DEGRADED。核对 B 的 deadline（默认 50 秒）和 65 秒租约，配置方式见 [I5 契约](../../infra/contracts.md#i5--spring-boot--python-agent)。给 A 一份正常提案和一份待确认提案，注明来源与时间。合成结果要持续显示 DEMO。

**统计库变更**　先改 [database.py](../../../backend/fastapi_agents/app/infrastructure/database.py) 中的 SQLAlchemy metadata，再按 [Alembic 流程](../../../backend/fastapi_agents/README.md#alembic-统计库迁移)生成并审核新版本。迁移后运行 `make db-check`。用有测试读写权限的账号执行 `HTS_MYSQL_SMOKE=1 make test` 验证异步写入和 JSON 计数。不要在普通服务启动时使用 create_all 或授予应用跨库权限。

## C7　交付检查

| 用例 | 需要保留的结果 |
|---|---|
| T05.1–T05.3 | 单份、多人、注入三类输入的隐私检查，确认无身份关联或逐字引语 |
| T06.1–T06.7 | 搜索与路线依赖、900/901 秒、天气变化、重复意见、分批、平局、无起点 |
| T09.2–T09.4 | 客观不可行的替代、部分降级、超时和迟到结果。协同 B 检查重试 |
| T10.1 | 读书会能形成一项有依据的主题，仅依据阅读偏好生成提案 |

跑完 `make test` 和真实链路后，在[验收记录](../../prd/acceptance.md)写明版本、是否模拟、模型、工具别名与顺序、耗时和错误码。200 × 10 × 300 四字节字符的 gRPC 容量已有测试，满载问卷的决策质量与端到端时延须另外实测。
