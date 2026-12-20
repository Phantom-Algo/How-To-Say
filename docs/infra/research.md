# Agent 与外部服务调研｜2026-12-19

最后更新 2026-12-20

**运行方案**　C 在 FastAPI 进程内使用 OpenAI Agents SDK。阶段一通过 [Responses API](https://api-docs.deepseek.com/zh-cn/guides/responses_api/) 接入 DeepSeek。LiveEngine 已接入高德官方 MCP 和 DeepSeek 网页搜索与抓取，见 [Agent 联调](../../backend/fastapi_agents/README.md#agent-工具联调)。逐小时降水概率和气温使用 Open-Meteo。外部访问全部由 C 发起。

已在当前环境用公开参考点请求一次 Open-Meteo，返回上海时区、24 个整点和 24 个降水概率值。已用真实 Agent 查询长沙下一天 15 点预报，见[执行记录](../prd/acceptance.md#3-执行记录)。

## 1. Agent 运行框架

**本项目使用 OpenAI Agents SDK**，由 Runner 管理系统指令、模型调用、工具结果和终止条件。下表保留选型依据，其他框架不纳入依赖或开发任务。

| 方案 | 能直接复用 | 三天内的实际代价与结论 |
|---|---|---|
| **[OpenAI Agents SDK](https://github.com/openai/openai-agents-python)** | [Runner 工具循环](https://openai.github.io/openai-agents-python/running_agents/)、[Streamable HTTP 与 stdio MCP](https://openai.github.io/openai-agents-python/mcp/)、函数工具与 [Responses 适配](https://openai.github.io/openai-agents-python/models/) | 已选用。Python 进程内执行，MIT。可显式注入兼容端点。第三方模型未必支持严格 JSON Schema，必须测试工具参数和终止方式。关闭[默认跟踪](https://openai.github.io/openai-agents-python/tracing/) |
| **[DeepSeek Harness / dsh](https://github.com/deepseek-ai/deepseek-harness)** | [headless 单任务、标准输入和退出码](https://github.com/deepseek-ai/deepseek-harness/blob/master/packages/bundle/headless/README.md)，[按配置启用 MCP](https://github.com/deepseek-ai/deepseek-harness/blob/master/docs/subsystems/mcp.md) | MIT，需 Node.js 和模型凭据。原型可用 Python 异步子进程启动 `dsh --profile headless`，从 stdin 传数据，禁止拼 shell。每轮独立临时工作区和会话，禁文件、终端和写操作，不采集 stderr 推理内容。若无法证明权限与留存隔离，限用于合成数据原型 |
| **[Pydantic AI](https://ai.pydantic.dev/agent/)** | `Agent.run`、[类型化输出及验证](https://ai.pydantic.dev/output/)、[MCPToolset](https://ai.pydantic.dev/mcp/client/) | Python 备选。适合把返回模型当核心契约，需锁定 FastMCP 与模型适配版本。与当前 Runner 的工具注册方式不同 |
| **[Qwen-Agent](https://github.com/QwenLM/Qwen-Agent)** | Assistant、函数调用、MCP 示例及现成循环 | 适合已有通义模型账户的项目。只装所需工具，关闭代码解释器。更换模型时复测工具格式，C 负责结构校验 |
| **[Claude Agent SDK](https://github.com/anthropics/claude-agent-sdk-python)** | Python 包携带 CLI，支持进程内和外部 MCP、权限控制 | 已有可用模型渠道时可选。要管理 CLI、模型访问条件和工具权限。本组暂无依赖该生态的需求，不把开通新渠道放上关键路径 |

**运行配置**

1. [模型运行配置](../../backend/fastapi_agents/README.md#决策引擎) 由 C 的 Settings 读取。AsyncOpenAI 使用配置的基础地址、凭据和零重试，OpenAIResponsesModel 传递模型 ID 与 `reasoning.effort`，关闭响应存储和追踪。
2. LiveEngine 先恢复有效历史，再追加含目标、公开提示与上海时区时间的群主消息。问卷轮随后发送按题名组织的匿名批次。Runner 以 ProposalDraft 的 JSON Schema 请求结构化结果。模型输出经过校验后，由 C 生成 group 证据、选择模式并构建 Proposal。SDK 回调按请求累计输入、输出 Token，缓存和推理子项已包含在相应总数中。
3. 后续在 Agent 上注册官方 MCP 连接和本地函数工具。让模型根据前一项工具的观察继续调用，最终由 C 核对提案和证据。
4. 用合成偏好和真实公共地标连续运行三次“查候选 → 根据返回的坐标查步行 → 产出合格 JSON”。若模型兼容性有问题，先检查工具参数和模型设置，保留 SDK、gRPC 和 I5 消息格式。

## 2. 场景服务与接入方式

| 选择 | 输入与产出 | 接入说明 |
|---|---|---|
| **高德官方 MCP** | 地理编码、关键词/周边搜索、路线、天气。让模型查附近候选，C 在任务内核对工具返回的坐标和路线 | [创建应用与 Web 服务 Key](https://lbs.amap.com/api/mcp-server/create-project-and-key)，按[官方快速接入](https://lbs.amap.com/api/mcp-server/gettingstarted)用 Streamable HTTP。官方[能力页](https://lbs.amap.com/api/mcp-server/summary)列出工具范围。 |
| **Open-Meteo HTTP** | [预报接口](https://open-meteo.com/en/docs)按 WGS84 经纬度、时区和目标小时查降水概率。适合“下午去哪玩”，能独立于高德验证服务组合 | [免注册免 Key](https://open-meteo.com/)。页面标注并链接 Open-Meteo，说明做了时段筛选与汇总，遵循 CC BY 4.0 |
| **和风天气（调研备选）** | [每日天气](https://dev.qweather.com/docs/api/weather/weather-daily-forecast/)可分白天与夜间，国内网络下的备选。要更换供应商时另测小时级字段 | 控制台获取[专属 API Host](https://dev.qweather.com/docs/configuration/api-host/)，按[认证文档](https://dev.qweather.com/docs/configuration/authentication/)设置 JWT 或 API KEY。 |
| **本地演示样例** | 自编 3–5 条虚构地点、套餐、步行估值与室内外属性，通过本地测试工具返回 | 仅用于独立开发和演练。标记 DEMO，不计入官方 MCP 的连通性验收 |

高德[平台协议第 3.4–3.7 节](https://lbs.amap.com/pages/terms)对数据训练、存储、缓存和使用范围有约束。首版不存完整 POI、路线、截图或地图报文，不用供应商返回构造测试集。只保留本轮展示必需的应用层提案，展示来源并提示以现场为准。若具体展示、留存或转发场景权限不清，先用自有地点数据。排队、余座、实时菜单和过敏原没有可靠的通用证据，明确显示待核实。

## 3. I6–I8 调用手册

**I6 模型**　C → DeepSeek `POST /responses`，传一次固定指令、已公示分支的历史消息、本轮群主要求、可选匿名问卷和提案结构。请求体、完整 URL 和第三方响应不进日志。模型只负责理解和选择，不带数据库凭证。

**I7 工具注册**　按服务商是否提供官方 MCP 选择一种接入方式。C 负责连接、鉴权和结果验证，B 只接收提案。

| 服务条件 | C 的实现 | 本项目示例 |
|---|---|---|
| 官方提供 MCP | 用 [SDK 的 MCPServerStreamableHttp](https://openai.github.io/openai-agents-python/mcp/) 直连，把连接传给 Agent 的 `mcp_servers`。按官方 schema 调用，无需再搭 MCP 服务或重复封装同一 REST 接口 | 高德地理编码、关键词或周边搜索、步行规划、天气查询 |
| 仅有官方 API 可用 | 在 C 内用 [@function_tool](https://openai.github.io/openai-agents-python/tools/) 封装单一能力。函数声明类型化参数，用 HTTPX 请求固定域名，校验结果后仅返回所需字段。禁止让模型指定服务端点或凭据 | Open-Meteo 官方资料中确认了小时预报 API，未查到官方 MCP，按 API 路径接入。社区包装器不视为官方接口 |

本机时钟与意见计数属于内部函数，不访问外部供应商。按收集结束时刻解释“今天”，用时钟核实查询时刻。仅从目标、提示词和匿名问卷中提取地点和计划时间，不采集个人 GPS。缺少地点、存在同名地标或未约定出发时间时，说明未知，禁止默认演示机所在城市或当前时间。

**I8 外部请求**

1. **高德官方 MCP**　入口为 `https://mcp.amap.com/mcp?key=${AMAP_WEB_SERVICE_KEY}`，密钥由 C 注入，关闭含查询串的日志。连接后列出可用工具，核对实际名称与参数。检查工具错误、空结果、城市和地点歧义，不能用虚构值补齐。
2. **搜索后再查步行**　用公共地标解析起点，搜索并比较符合目标的候选地点。步行工具使用起点和候选的经纬度，按实际工具要求传参。只有本次返回的地点和路线才能作为证据，统一记录米、秒和查询时间。无起点时不承诺路程。高德日预报不能表述为某一小时的降水概率。
3. **DeepSeek 网页工具**　按[官方 Search 和 Fetch 说明](https://api-docs.deepseek.com/zh-cn/guides/search/)独立调用。仅向部署配置中的 DeepSeek 接口发送 Bearer 凭据。Fetch 的目标网页是 JSON 参数，由 DeepSeek 读取。配置见 [C 端独立外部工具](../../backend/fastapi_agents/README.md#独立外部工具)。
4. **小时天气原子工具**　`hourly_rain(city, target_hour)` 用城市名匹配独立配置的 WGS84 公共参考点，不直接混用高德坐标。调用 `GET https://api.open-meteo.com/v1/forecast`，请求时区 Asia/Shanghai 和 hourly 字段 precipitation_probability、temperature_2m。按返回时间数组精确匹配整点，输出城市范围、预报时段、概率、来源、查询时间。无对应点位、超预报范围或字段为空时明确未知，不能返回 0%。下例只测试当天的参考点。

```sh
curl -fsS 'https://api.open-meteo.com/v1/forecast?latitude=28.23&longitude=112.94&hourly=precipitation_probability&timezone=Asia%2FShanghai&forecast_days=1'
```

**异常处理**　高德 MCP 失败时不改走高德 Web API。若已有信息足够，给出可执行建议并在 DEGRADED 中说明哪些事实未核实。小时预报失败时可引用高德天气概况，注明粒度。必要服务不可用且无法给出方案时返回 gRPC UNAVAILABLE，超时返回 DEADLINE_EXCEEDED。演练时可显式启用本地样例，强制 DEMO。非地点题可仅用本轮聚合依据 group。

## 4. 第一天检查

确认测试账户可用，记录 MCP 握手结果、工具名称、地点搜索与步行路线之间的数据依赖、天气时区和端到端时延。只保存脱敏统计，密钥放在本机配置中。
