# Agent 与外部服务调研｜2026-12-19

**运行方案**　C 在 FastAPI 进程内使用 OpenAI Agents SDK。模型默认通过 Chat Completions 接入 DeepSeek Flash。高德官方 MCP 负责搜索、步行路线和天气概况。需要逐小时降水概率时，Agent 调用本地工具查询 Open-Meteo。外部访问全部由 C 发起。

本页区分官方公开说明、工程估算和实际测试。已在当前环境用公开参考点请求一次 Open-Meteo，返回上海时区、24 个整点和 24 个降水概率值。没有使用个人付费凭证，未验证团队高德配额、模型账户、SDK 组合或端到端时延。报价以实际账户为准。

## 1. Agent 运行框架

**本项目使用 OpenAI Agents SDK**，由 Runner 管理系统指令、模型调用、工具结果和终止条件。下表保留选型依据，其他框架不纳入依赖或开发任务。

| 方案 | 能直接复用 | 三天内的实际代价与结论 |
|---|---|---|
| **[OpenAI Agents SDK](https://github.com/openai/openai-agents-python)** | [Runner 循环与 max_turns](https://openai.github.io/openai-agents-python/running_agents/)、[Streamable HTTP 与 stdio MCP](https://openai.github.io/openai-agents-python/mcp/)、函数工具与 [Chat Completions 适配](https://openai.github.io/openai-agents-python/models/) | 已选用。Python 进程内执行，MIT，模型另计。可显式注入兼容端点。第三方模型未必支持严格 JSON Schema，必须测试工具参数和终止方式。关闭[默认跟踪](https://openai.github.io/openai-agents-python/tracing/) |
| **[DeepSeek Harness / dsh](https://github.com/deepseek-ai/deepseek-harness)** | [headless 单任务、标准输入和退出码](https://github.com/deepseek-ai/deepseek-harness/blob/master/packages/bundle/headless/README.md)，[按配置启用 MCP](https://github.com/deepseek-ai/deepseek-harness/blob/master/docs/subsystems/mcp.md) | MIT，需 Node.js 和模型凭据。原型可用 Python 异步子进程启动 `dsh --profile headless`，从 stdin 传数据，禁止拼 shell。每轮独立临时工作区和会话，禁文件、终端和写操作，不采集 stderr 推理内容。若无法证明权限与留存隔离，限用于合成数据原型 |
| **[Pydantic AI](https://ai.pydantic.dev/agent/)** | `Agent.run`、[类型化输出及验证](https://ai.pydantic.dev/output/)、[MCPToolset](https://ai.pydantic.dev/mcp/client/) | Python 备选。适合把返回模型当核心契约，需锁定 FastMCP 与模型适配版本。与当前 Runner 的工具注册方式不同 |
| **[Qwen-Agent](https://github.com/QwenLM/Qwen-Agent)** | Assistant、函数调用、MCP 示例及现成循环 | 适合已有通义模型账户的项目。只装所需工具，关闭代码解释器。更换模型时复测工具格式，结构校验和成本限制仍由 C 负责 |
| **[Claude Agent SDK](https://github.com/anthropics/claude-agent-sdk-python)** | Python 包携带 CLI，支持进程内和外部 MCP、权限控制 | 已有可用模型渠道时可选。要管理 CLI、模型访问条件和工具权限。本组暂无依赖该生态的需求，不把开通新渠道放上关键路径 |

**运行配置**

1. 安装 `openai-agents`、`openai`、`mcp`、`pydantic`，与 FastAPI 在 C 的独立虚拟环境中解析依赖并锁版。使用 `AsyncOpenAI(base_url="https://api.deepseek.com", api_key=..., max_retries=0)` 注入 `OpenAIChatCompletionsModel`，模型名 `deepseek-flash`。优先按[非思考模式工具调用示例](https://api-docs.deepseek.com/zh-cn/guides/tool_calls/)传 `extra_body={"thinking":{"type":"disabled"}}`，减少回传上下文和等待时间。ReAct 的关键是工具观察驱动下一步，与是否展示思维过程无关。
2. `Runner.run(..., max_turns=6)` 由外层控制 45 秒总超时，`RunConfig(tracing_disabled=True)`。在 Agent 上分别注册官方 MCP 连接与本地函数工具，只允许事先核过的工具名。不要把整套高德工具目录、外部指令或 API Key 发给模型。
3. 先让模型根据前一项工具的结果选择下一次调用，再让模型返回 JSON 文本，用 Pydantic 验证。若供应方不支持 SDK 严格输出，可用 `strict_mode=False` 的函数工具接收终稿，通过 [StopAtTools](https://openai.github.io/openai-agents-python/ref/agent/) 在指定函数后终止，C 仍须复验。格式不符最多修复一次，计入同一次请求的时间与轮数预算。禁用不支持的可选参数，禁止降级成纯文本猜测地点。
4. 用合成偏好和真实公共地标连续运行三次“查候选 → 根据返回的坐标查步行 → 产出合格 JSON”。若模型兼容性有问题，先检查工具参数和模型设置，保留 SDK、gRPC 和 I5 消息格式。

## 2. 场景服务、价格与开通门槛

| 选择 | 输入与产出 | 门槛、计费及限制 |
|---|---|---|
| **高德官方 MCP** | 地理编码、关键词/周边搜索、路线、天气。让模型查附近候选，C 在任务内核对工具返回的坐标和路线 | [创建应用与 Web 服务 Key](https://lbs.amap.com/api/mcp-server/create-project-and-key)，按[官方快速接入](https://lbs.amap.com/api/mcp-server/gettingstarted)用 Streamable HTTP。官方[能力页](https://lbs.amap.com/api/mcp-server/summary)列出工具范围，未确认托管 MCP 的独立单价或与基础 API 的抵扣关系。先看控制台前后用量差，不能承诺免费 |
| **高德 Web 服务（仅作价格对照）** | [POI 2.0](https://lbs.amap.com/api/webservice/guide/api/newpoisearch) 查门店与可选营业信息，[步行 2.0](https://lbs.amap.com/api/webservice/guide/api/newroute) 查实际规划路线，[天气](https://lbs.amap.com/api/webservice/guide/api/weatherinfo) 查行政区实况或日预报 | 个人认证且符合非商业免费条件时，官网列出自注册认证起一年的免费月配额，基础搜索 5,000、基础 LBS 150,000、天气 5,000，按服务组共享。三组基础标价均为 30 元/万次。见[定价及资格](https://lbs.amap.com/upgrade)与[扣费顺序](https://lbs.amap.com/pages/base_service_price)。确认账号年限、QPS 和剩余配额 |
| **Open-Meteo HTTP** | [预报接口](https://open-meteo.com/en/docs)按 WGS84 经纬度、时区和目标小时查降水概率。适合“下午去哪玩”，能独立于高德验证服务组合 | [免注册免 Key](https://open-meteo.com/)，[非商业免费档](https://open-meteo.com/en/pricing)上限 600 次/分、5,000 次/时、10,000 次/日、300,000 次/月，无可用性保证。页面标注并链接 Open-Meteo，说明做了时段筛选与汇总，遵循 CC BY 4.0 |
| **和风天气（调研备选）** | [每日天气](https://dev.qweather.com/docs/api/weather/weather-daily-forecast/)可分白天与夜间，国内网络下的备选。要更换供应商时另测小时级字段 | 控制台获取[专属 API Host](https://dev.qweather.com/docs/configuration/api-host/)，按[认证文档](https://dev.qweather.com/docs/configuration/authentication/)设置 JWT 或 API KEY。[天气和基础服务组](https://dev.qweather.com/docs/finance/pricing/)每月前 50,000 次 0 元，之后 950,000 次每次 0.0007 元。与该组其他 API 合计 |
| **本地演示样例** | 自编 3–5 条虚构地点、套餐、步行估值与室内外属性，通过本地测试工具返回 | 仅用于独立开发和演练。标记 DEMO，不计入官方 MCP 的连通性验收 |

高德[平台协议第 3.4–3.7 节](https://lbs.amap.com/pages/terms)对数据训练、存储、缓存和使用范围有约束。首版不存完整 POI、路线、截图或地图报文，不用供应商返回构造测试集。只保留本轮展示必需的应用层提案，展示来源并提示以现场为准。若具体展示、留存或转发场景权限不清，先用自有地点数据。排队、余座、实时菜单和过敏原没有可靠的通用证据，明确显示待核实。

## 3. I6–I8 调用手册

**I6 模型**　C → DeepSeek `POST /chat/completions`，只传本轮脱敏输入、允许的工具定义和裁剪后的观察。请求体、完整 URL 和第三方响应不进日志。模型只负责理解和选择，不带数据库凭证。模型服务价格和工具服务价格分开核算。

**I7 工具注册**　按服务商是否提供官方 MCP 选择一种接入方式。C 负责连接、鉴权、工具权限、超时与结果验证，B 只接收提案。

| 服务条件 | C 的实现 | 本项目示例 |
|---|---|---|
| 官方提供 MCP | 用 [SDK 的 MCPServerStreamableHttp](https://openai.github.io/openai-agents-python/mcp/) 直连，把连接传给 Agent 的 `mcp_servers`，用 `tool_filter` 限制只读工具。按官方 schema 调用，无需再搭 MCP 服务或重复封装同一 REST 接口 | 高德地理编码、关键词或周边搜索、步行规划、天气查询 |
| 仅有官方 API 可用 | 在 C 内用 [@function_tool](https://openai.github.io/openai-agents-python/tools/) 封装单一能力。函数声明类型化参数，用 HTTPX 请求固定域名，校验结果后仅返回所需字段。禁止让模型指定 URL 或凭据 | Open-Meteo 官方资料中确认了小时预报 API，未查到官方 MCP，按 API 路径接入。社区包装器不视为官方接口 |

本机时钟与意见计数属于内部函数，不访问外部供应商。按收集结束时刻解释“今天”，用时钟核实查询时刻。仅从目标、提示词和匿名问卷中提取地点和计划时间，不采集个人 GPS。缺少地点、存在同名地标或未约定出发时间时，说明未知，禁止默认演示机所在城市或当前时间。

**I8 外部请求**

1. **高德官方 MCP**　入口为 `https://mcp.amap.com/mcp?key=${AMAP_KEY}`，密钥由 C 注入，关闭含查询串的日志。连接后列出可用工具，核对实际名称与参数，仅开放上表能力。禁用 IP 定位、唤端和打车。检查工具错误、空结果、城市和地点歧义，不能用虚构值补齐。
2. **搜索后再查步行**　用公共地标解析起点，搜索目标类别，最多比较三个候选。步行工具使用起点和候选的经纬度，按实际工具要求传参。只有本次返回的地点和路线才能作为证据，统一记录米、秒和查询时间。无起点时不承诺路程。高德日预报不能表述为某一小时的降水概率。
3. **小时天气原子工具**　`hourly_rain(city, target_hour)` 用城市名匹配独立配置的 WGS84 公共参考点，不直接混用高德坐标。调用 `GET https://api.open-meteo.com/v1/forecast`，请求时区 Asia/Shanghai 和目标日期的 precipitation_probability。按返回时间数组精确匹配整点，输出城市范围、预报时段、概率、来源、查询时间。无对应点位、超预报范围或字段为空时明确未知，不能返回 0%。下例只测试当天的参考点。

```sh
curl -fsS --max-time 12 'https://api.open-meteo.com/v1/forecast?latitude=28.23&longitude=112.94&hourly=precipitation_probability&timezone=Asia%2FShanghai&forecast_days=1'
```

**异常处理**　高德 MCP 失败时不改走高德 Web API。若已有信息足够，给出可执行建议并在 DEGRADED 中说明哪些事实未核实。小时预报失败时可引用高德天气概况，注明粒度。必要服务不可用且无法给出方案时返回 gRPC UNAVAILABLE，超时返回 DEADLINE_EXCEEDED。演练时可显式启用本地样例，强制 DEMO。非地点题可仅用本轮聚合依据 group。

## 4. 预算与第一天检查

[DeepSeek 官方模型与价格](https://api-docs.deepseek.com/zh-cn/quick_start/pricing/)列出的 `deepseek-flash` 每百万 token 未命中输入 / 输出分别为高峰 2 / 8 元、空闲 1 / 4 元。按北京时间工作日 9–12、14–18 点且排除法定节假日计高峰。模型别名、峰谷和额度演示前复核。

| 假设 | 一轮 | 100 轮 |
|---|---:|---:|
| 所有模型请求相加，输入 12,000、输出 1,500 token，高峰无缓存命中 | ¥0.036 | ¥3.60 |
| 同样用量，空闲 | ¥0.018 | ¥1.80 |
| Open-Meteo 非商业免费范围内 1 次 | ¥0 | ¥0 |

按上表高峰用量，100 轮模型费用估计为 **¥3.60**。高德 MCP 的费用另查实际账号账单，不使用 Web API 报价替代。长问卷和重复上下文会提高 token 数。模型调用上限 6 轮、外部数据调用上限 6 次（含回退）、每次最多 3 个候选，限制输出长度。累计模型费用估计达到团队自定阈值时停真实回放，避免把免费额度当支付授权。

第一天记录账号认证与余额是否可用、MCP 握手及工具名、一次真实地点到路线的关联、用量差、天气时区、三个完整模型回合的总 token 与时延。只保存脱敏统计。优先用已有账户，不要求三人各自开通，不在仓库提交任何密钥。
