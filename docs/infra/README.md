# 怎么说｜架构与技术栈

[产品与验收](../prd/README.md) · [可编辑组件图](components.drawio) · [接口说明](contracts.md) · [HTTP 契约](openapi.yaml) · [gRPC 契约](decision.proto) · [工具接入](research.md) · [三天计划](../tasks/README.md)

**全套应用运行在同一台演示电脑上。** 手机通过局域网打开 H5。Spring Boot 负责群、问卷和投票，FastAPI 所在的 Python 进程负责 Agent 和第三方工具。两端通过 gRPC 交换一次决策所需的匿名信息和一份提案。复用电脑已有的 MySQL、Redis，无需云服务器。真实模型、地图和天气仍需演示电脑能访问互联网。

![服务组件与调用方向](components.png)

## 1. 组件和运行环境

| 负责人 | 目录与技术栈 | 职责 |
|---|---|---|
| A · H5 | `frontend/` · Vue 3、Vite、JavaScript、浏览器 fetch、Node Test Runner | [两个入口](../../frontend/测试说明.md#双入口检查)加载同一套响应式页面。只请求同源的 `/api/v1`，由 Vite 代理至 B |
| B · 业务后端 | [`backend/springboot_common/`](../../backend/springboot_common/README.md) · Java 21、Maven、Spring Boot 3、Spring MVC、Spring Security、[MyBatis-Plus](https://baomidou.com/getting-started/install/)、MySQL Connector/J、[Spring Data Redis](https://docs.spring.io/spring-data/redis/reference/redis/redis-cache.html)、gRPC Java、JUnit 5 | 提供 I1–I3。以 MySQL 事务裁定权限、时间、提交与计票。通过 I4 领取任务，作为 I5 客户端向 C 发起决策，校验后公示 |
| C · Agent 后端 | [`backend/fastapi_agents/`](../../backend/fastapi_agents/README.md) · Python 3.12、FastAPI、Uvicorn、grpcio / grpcio-tools、[OpenAI Agents SDK](https://openai.github.io/openai-agents-python/)、Pydantic、HTTPX、[SQLAlchemy 2 + asyncmy](https://docs.sqlalchemy.org/en/20/dialects/mysql.html)、pytest | 提供 I5，负责 I6–I8。Runner 负责多轮工具调用，Python 负责按人数统计、核验证据和记录耗时。模型默认 DeepSeek Flash，可配置 |

### 从结束收集到公示

1. **I1–I3**　手机请求 Spring Boot。群主直接发起决策时，B 冻结名单并创建任务。对于问卷，群主提前结束或系统到期时，B 在一个事务内关闭收集并创建任务。零份提交直接结束。有提交时页面立即看到“正在生成方案”，继续轮询房间。
2. **I4–I5**　B 用 `@Scheduled` 每秒扫描截止时间，独立线程池领取任务，提交事务后再调用 `DecisionService.Decide`。等待模型期间不持有行锁，其他群照常截止。计时与错误映射见[联调契约](contracts.md)。
3. **I6–I8**　C 在 [FastAPI lifespan](https://fastapi.tiangolo.com/advanced/events/) 中启动和停止同进程的 `grpc.aio.Server`。FastAPI 仅提供本机健康检查。每次调用 Decide 都创建独立的 Agent 运行上下文。阶段一通过 [Responses API](research.md#1-agent-运行框架) 按会话回放有效历史并生成提案。[高德 MCP 和 DeepSeek 网页工具](../../backend/fastapi_agents/README.md#agent-工具联调)已接入 LiveEngine。北京时间、Open-Meteo 小时预报和高德日预报已联调。独立的[本机试用页](../../backend/fastapi_agents/README.md#本机试用)只监听回环地址的 8110 端口，每条 WebSocket 连接单独保存内存历史。
4. C 返回一次结果。B 确认群、轮次和任务仍有效，在同一事务写入提案、公示事件和真实决策的历史指针。C 无权更新群状态，手机无需等待长请求。

### 数据归属与缓存

| 本机资源 | 访问方 | 内容与失效规则 |
|---|---|---|
| MySQL · `hts_business` | B 用 MyBatis-Plus | 保存第 2 节业务表。群成员资格、群码、倒计时、回执、票数与任务状态都以此库为准 |
| Redis · `hts:room:{room_id}:{revision}` | B 用 Spring Data Redis | 缓存群内共用的目标、阶段与配置，建议 30 秒过期。先从 MySQL 校验当前成员、群状态和版本，再按版本读缓存。版本变化用新键，未命中或缓存不可用时回源。本人资格、回执、群码、上轮答案和服务端时间逐次计算，禁止缓存整份 Room |
| Redis · `hts:limit:*` | B | 登录、猜群码的短期限频计数，按账号和来源分别限制。限频与群数据分开，Redis 故障时使用单机进程内限频 |
| MySQL · `hts_agent` | C 用 SQLAlchemy 2 | `agent_runs` 按 job_id 记录结果码、耗时、输入输出 Token、工具名与次数。独立账号，仅授权此库。统计表不存正文。独立的 agent_turns 按 job_id 保存会话、父任务、本轮脱敏消息和提案，按 session_id 建索引，清空或解散时删除。统计写入失败只记脱敏告警，不重复调用模型 |

两个逻辑库共用本机一个 MySQL 实例。B 在启动时通过 [Flyway](../../backend/springboot_common/README.md#flyway-业务库迁移) 管理业务库版本，C 通过 [Alembic](../../backend/fastapi_agents/README.md#alembic-统计库迁移) 独立管理历史与统计表版本。禁止跨库查询。Redis 清空或过期不会改变投票结果或使群提前失效。

### 局域网演示

| 进程 | 监听地址或连接目标 | 关键配置 |
|---|---|---|
| A · Vite 预览 | `<电脑局域网 IPv4>:5173`，唯一供手机访问的入口 | `VITE_API_BASE=/api/v1`，构建前设置。所有前端配置均视为公开信息 |
| B · Spring Boot | `127.0.0.1:8080` | `SERVER_ADDRESS=127.0.0.1`、`SERVER_PORT=8080`、`SPRING_DATASOURCE_*`、`SPRING_DATA_REDIS_*`、`JWT_SECRET`、`ANSWER_REUSE_KEY`、`SERVICE_TOKEN`、`AGENT_GRPC_TARGET=127.0.0.1:50051`、`AGENT_MODE=grpc` |
| C · 单个 Python 进程 | `127.0.0.1:8100/healthz` 和 gRPC `127.0.0.1:50051` | `GRPC_BIND=127.0.0.1:50051`、`SERVICE_TOKEN`、`AGENT_DATABASE_URL`、`ENGINE_MODE`、`DEEPSEEK_API_KEY`、`MODEL_NAME`、`DEEPSEEK_BASE_URL`、`DEEPSEEK_REASONING_EFFORT`、`AMAP_WEB_SERVICE_KEY`、`TOOLS_CONFIG_FILE`。单 worker，关闭自动重载，避免重复绑定 gRPC 端口 |
| 已有 MySQL、Redis | 通过 `127.0.0.1` 连接，默认 3306、6379 | 以本机实际配置为准，无需对手机开放。凭据放在各自未入库的本地环境配置中 |

在两个入口的 `vite.config.js` 中给开发和预览配置相同的[代理](https://vite.dev/config/server-options#server-proxy)。保留完整路径，例如 `/api/v1/rooms` 经代理仍为 `/api/v1/rooms`。

```ts
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// 覆盖客户端自带的来源头。B 只信任回环代理传入的单值。
const proxy = {
  '/api/v1': {
    target: 'http://127.0.0.1:8080',
    changeOrigin: true,
    configure(proxyServer) {
      proxyServer.on('proxyReq', (outgoing, incoming) => {
        outgoing.setHeader('X-HTS-Source', incoming.socket.remoteAddress ?? '127.0.0.1')
      })
    },
  },
} satisfies Record<string, import('vite').ProxyOptions>
export default defineConfig({
  plugins: [vue()],
  server: { proxy },
  preview: { proxy },
})
```

[当前框架启动与测试命令](../../backend/README.md)

**演示前检查顺序**

1. 电脑与手机连接同一可信 Wi-Fi，确认设备间可互访。查看电脑当前 Wi-Fi 的 IPv4，例如 `192.168.1.23`。只为演示网段放行 TCP 5173。局域网 HTTP 仅使用临时账号、测试密码和合成问卷。
2. 确认已有 MySQL 和 Redis 可用，预建 hts_business、hts_agent，配置连接后在 backend/fastapi_agents 执行 `make migrate && make db-check`。启动 C，电脑访问 `http://127.0.0.1:8100/healthz`，检查 gRPC 已成功绑定。启动 B，用[合成请求](grpc-examples.json)验证 I5，健康检查本身无法证明模型和工具可用。
3. 在 `frontend/手机端/` 运行 `pnpm install --frozen-lockfile` 和 `pnpm build`，然后运行 `pnpm exec vite preview --host 192.168.1.23 --port 5173 --strictPort`，把示例 IP 替换为电脑实际地址。手机打开 `http://192.168.1.23:5173/`，用不同账号完成建群、加群、提交、公示与投票。
4. 页面打不开时检查 IP、访客网络隔离和防火墙。页面能开但登录失败时检查浏览器请求是否同源、代理路径与 B 的监听地址。只有生成失败时检查 50051、服务令牌和外网。切换 Wi-Fi 后重新绑定新 IP，演示结束关闭预览。

**容量估算**　200 人各每 2 秒读一次快照约为 100 次 GET/秒/群，未含补读和集中提交。轮询错开启动，用本机压测验证缓存命中、数据库负载与响应时间。

## 2. 业务数据和匿名边界

| 建议表 | 必需字段与约束 |
|---|---|
| users | id、username（二进制排序或等效大小写敏感唯一约束）、password_hash |
| rooms / room_members | 全局唯一 room_id、有效期内唯一的六位 code、created_at、code_expires_at、notice、notice_rev、owner_id、goal（可修改，1–500 字）、current_round_id、agent_session_id、agent_head_job_id、revision、last_event_seq、dissolved_at。成员唯一 (room_id,user_id)，membership_epoch 区分各次入群，重新加入时递增，仅用于隔离旧权限，不影响凭码免审 |
| join_requests | 申请 ID、群、申请人、时间、状态。同一用户同群最多一条待审申请 |
| room_events | (room_id,seq) 唯一，保存公开消息类型、文本及公示快照，仅群内可读。独立公告的 round_id 为空，其他消息关联所属轮次 |
| answer_reuse | 按群、用户、成员批次和源轮次隔离，单独加密保存上一轮发布的题目名称和本人回答，保留空字符串。按去掉首尾空白的名称精确匹配，返回本轮 key。密钥独立于数据库，不关联匿名正文 ID，不存票向 |
| rounds | id、room_id、number、phase、goal（发布时保存的本轮目标）、config_json、prompt_rev、notice_rev、eligible_count、deadline_at、collection_closed_at、closed_at、active_job_id、proposal_json、failure、tally_json。唯一 (room_id,number)，索引 (phase,deadline_at) |
| round_members | (round_id,user_id) 主键，开始时复制名单和 membership_epoch，含 submitted、voted 两个布尔回执。无正文、票向和内容外键 |
| answers / ballots | 独立随机主键、round_id 索引、entries_json 或 choice，无 user_id、无客户端标识。与更新对应回执在同一事务完成，重复更新受 `WHERE submitted=false` 或 `WHERE voted=false` 保护 |
| decision_jobs | job_id 主键、round_id、attempt、status、lease_until、错误码。唯一 (round_id,attempt)，索引 (status,lease_until)。根据轮次类型读取冻结输入 |
| agent_history_cleanup | 旧 session_id 主键。清空或解散时写入，后台删除 C 的会话成功后移除 |

- B 用 [Spring Security 的 Argon2 密码编码器](https://docs.spring.io/spring-security/reference/features/authentication/password-storage.html)保存密码哈希，登录成功签发短期 JWT，建议 12 小时有效。用户身份只取已验证 token，群主身份按库中 owner_id 判定。按账号/IP 限制登录和猜码尝试。六位码默认从建群成功起 300 秒有效，期间任何人凭正确群码均免审，曾经退群也一样。群 ID 申请等待期间不计入 200 人上限，通过时检查人数。
- 分离参与凭证与正文，应用不提供反查接口。B 打乱、清理手机号、邮箱、账号等明显标识后发 C。公开目标、提示、模块名也按不可信输入处理。单份回答时仅展示行动和工具事实，理由做高层概括。分表无法消除数据库时序关联和熟人推断风险。
- 关请求体日志、ORM 参数日志和外发追踪，只记录 job_id、工具别名、耗时、输入输出 Token 和结果码。群不因闲置过期。B 的 answers 匿名原文在成功、不可再重试、开始下一轮或解散时清除，临时故障保留至重试或放弃。计票后仅留汇总和本人回执。
- 为支持跨设备复用，提交事务另写本人私有副本。上一轮提交的每道题都要保存，空白题与缺席题须区分。只取最近的前一问卷轮，直接输入和清空会话均保留私有副本，同名重建仍可匹配，提交或收集截止时清除上一轮副本，保留本轮已提交副本供下轮使用。退群或解散时删除相关副本。该副本对 B 可解密，匿名承诺限于群内，必须隔离读权限，禁止进入群主视图、Agent 和日志。
- 不向模型提供发起投票、建群、改库、任意联网或执行脚本权限。A 只渲染纯文本，禁止直接插入生成的 HTML。B 对 C 返回值白名单校验，失败不公示原始文本。

## 3. 决策规则与服务组合

1. 直接决策只追加群主消息。问卷轮在群主消息后追加一条匿名问卷消息。B 冻结本轮问卷快照，打乱并去标识。C 给每份问卷分配仅本次有效的序号。模型按问题提取意见，合并同义方向。每份问卷在同一争议上至多支持一个方向，含混或空白不计入。提示词、公告和重复表达不增加人数。
2. C 按每个方向的独立序号集合计数。人数最高的可行方向优先。若最高人数并列，给出可行折中或解释选取理由，明确并列。多个方向无法组合时，按明确支持各完整方案的独立人数比较，每人对同一组互斥方案最多计一次。成员意见不构成一票否决。
3. Runner 从本轮文字提取可用的公共地标和活动时段。需要时调用时钟、地图检索、步行和天气工具核实。没有明确起点时不估算个人路程。个人要求最多走 15 分钟与客观信息“场馆已关闭”分别处理。前者参与意见比较，后者影响行动能否执行。遇到客观不可行时给出可执行替代，说明与多数意愿的差异。未核实的条件不得承诺。
4. C 返回一项提案。存在分歧必须填 conflicts，逐项说明分歧、所选方向和原因。B 校验来源、任务及群状态后将提案写入信息流。正式表决单独计票，不继承偏好统计。
5. 问卷轮零提交由 B 直接结束。全部提交为空时按目标给出建议，标注无具体偏好。超时、上游故障、无效格式才进入可重试失败。重试使用原输入和有效父任务。

**大群处理**　200 人 × 10 项 × 300 字最多 60 万字。C 处理长问卷时按完整提交分批抽取标准化方向，跨批合并同义项后用程序按序号去重求和。不得只比较各批胜者或截掉后半段成员。缺失批次按故障处理。最终工具循环只接收汇总信息，45 秒预算需要用满载样本验证，超时需联动调整 B 的等待和任务租约。

**可复验例**　三人支持 23:00 结束，一人希望 20:00 前返宿舍。后者重复写三次仍只算一人。公示选择 23:00 并说明不能同时实现统一早归，早归成员可提前离场。若双方各两人，公开说明持平，不声称多数支持。

### 系统指令

LiveEngine 在每次生成前从 [INSTRUCTIONS.md](../../backend/fastapi_agents/app/modules/decision/INSTRUCTIONS.md#先确定谁支持什么) 读取规则与六组示例。前端不能修改系统指令。当前由模型按最近一批匿名问卷处理冲突，[程序化分批聚合](../tasks/C/README.md#c4按独立人数聚合处理长问卷)仍待实施。
