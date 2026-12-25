# v1 联调契约

[组件图](components.png) · [OpenAPI 3.1](openapi.yaml) · [HTTP 样例](examples.json) · [gRPC 契约](decision.proto) · [gRPC 样例](grpc-examples.json) · [房间快照](rooms.json) · [技术栈](README.md)

**约定**　I1–I3 字段以 OpenAPI 为准，I5 消息以 decision.proto 为准，状态、权限和跨字段校验以本文为准。示例均为虚构数据。以下 HTTP 接口使用 UTF-8 JSON，snake_case，ID 用不透明字符串，时间为含偏移量的 RFC 3339，数据库存 UTC，展示 Asia/Shanghai。成功统一 HTTP 200，直接返回对象。无 body 的动作不传 JSON。除注册、登录外都传 `Authorization: Bearer <token>`。B 验用户 JWT，调用 C 时只发送独立的服务令牌。A 禁止调用 C。

**跨语言字符长度**　按 Unicode 码点计数。TypeScript 用 `Array.from(text).length`，Java 用 `text.codePointCount(0, text.length())`，Python 用 `len(text)`。例如单个 🌙 在三端都计 1 字。MySQL 文本列使用 utf8mb4。

## I1–I3 · A → B

A 使用相对路径 `/api/v1`，由 Vite 代理至电脑上的 `http://127.0.0.1:8080/api/v1`。下表中 G 代表 `/rooms/{room_id}`，R 代表 `G/rounds/{round_id}`。注册登录返回 Session。除表中另列响应外，群和轮次命令成功返回本人视角 Room。示例可直接读取 `examples.json` 同名对象。

| 组 | 方法和相对路径 | 请求 | 权限与结果 |
|---|---|---|---|
| I1 | POST /auth/register、POST /auth/login | Credentials，username、password | 公开。成功返回 access_token、expires_at、user_id |
| I1 | POST /rooms | CreateRoom，goal | 已登录，创建者为 OWNER，current=null |
| I1 | PATCH G | UpdateGoal，goal | 仅群主，修改群目标，返回 Room。已发布轮次的目标不变 |
| I1 | GET /rooms | 无 | Directory，当前账号的群与入群申请。群摘要含 created_at 和 last_message_at，后者在无消息时为 null |
| I1 | GET G/members | 无 | 当前成员可读取用户名和角色，只有群主能收到移人所需的 user_id，其他人收到 null |
| I1 | DELETE G/members/{user_id} | 无 | 仅群主可移出其他成员。复用退群清理与重入规则，返回 Room |
| I1 | PATCH G/notice | notice，0–500 字 | 仅群主。清空传空串，有变化时追加一条 round_id 为 null 的 NOTICE，返回 Room |
| I1 | POST /rooms/join | JoinRoom，code 为六位字符串 | 有效期内凭码免审，包含退群后再次加入、待审和曾被拒绝者。成功直接返回 Room |
| I1 | POST G/requests | 无 | 按全局群 ID 申请，返回 JoinOutcome。未在群为 PENDING + application，已入群为 JOINED + room |
| I1 | GET G/requests | 无 | 仅群主。PendingList 返回待审申请 ID、用户名和时间 |
| I1 | POST G/requests/{request_id} | Review，action=APPROVE 或 REJECT | 仅群主。校验申请属于该群且待审。返回 RequestStatus |
| I1 | POST G/leave | 无 | 本人退出返回 LEFT，群主调用解散返回 DISSOLVED。前端须区分两种确认文案 |
| I2 | GET G | 无 | 仅成员。Room 群快照含本人资格、回执、群码到期时间及最新消息序号 |
| I2 | GET G/events?after=0 | 可选非负游标 | Feed，仅成员。按 seq 递增返回游标之后的公开事件，每页最多 50 条 |
| I2 | GET R/previous-answer | 无 | PreviousAnswer，仅当前可填写的本人。按名称匹配同群上一轮的问题，返回本轮 key 与本人上一轮答案，含空串，不接受目标用户参数 |
| I3 | POST G/rounds | StartRound | OWNER。首次 previous_round_id=null，开始下一轮传所见旧 ID，携带 expected_goal 和完整 config |
| I3 | POST G/rounds/direct | StartDirect，previous_round_id、expected_goal、prompt | OWNER，非空 1–1000 字，首次旧 ID 为 null，成功返回 DECIDING 的 Room |
| I3 | DELETE G/agent-history | 无 | OWNER，清空本群 Agent 历史，返回本人 Room |
| I3 | POST R/answers | Answer | 本轮成员、COLLECTING，校验题目和截止，成功 submitted=true |
| I3 | POST R/end-collection | 无 | OWNER、COLLECTING，返回 DECIDING 或 EMPTY，不等待模型 |
| I3 | POST R/retry | 无 | OWNER、FAILED 且 can_retry。相同输入，新 job_id |
| I3 | POST R/vote | StartVote，vote_seconds | OWNER、PUBLISHED，设置新截止并转 VOTING |
| I3 | POST R/ballots | Ballot，choice=YES 或 NO | 本轮成员、VOTING，成功 voted=true |
| I3 | POST R/end-vote | 无 | OWNER、VOTING，返回 CLOSED 及最终 tally |

### 群、申请与成员资格

- room_id 全局唯一，解散后也不回收。建群成功时记录 code_expires_at，默认等于创建时间加 300 秒。仅在系统确认入群时刻早于 code_expires_at 时允许通过群码加入，到期后 Room.code 为 null。开始、结束、再次收集和修改目标都不更新群码或失效时间。已在群的账号可通过 GET /rooms 返回。
- 凭码加入与通过申请共用入群事务。锁群行，核验群有效及凭证，已有成员直接返回，不重复计数。只按当前在群人数判断剩余容量，待审核申请不计入。凭码加入不查过去的退群或拒绝记录，成功时一并处理该用户仍在等待的申请。群 ID 途径则始终需要群主审核，重复提交返回原待审申请。
- 群主通过申请时再次检查当前人数。已满 200 人返回 ROOM_FULL，申请保持 PENDING，有人退出后须手动再次通过。待审申请已被处理时返回 REQUEST_RESOLVED。群主只能查看待审核者的账号和申请时间，不返回个人问卷和票向。
- 群目标在创建、修改时均去掉首尾空白，要求 1–500 字。PATCH G 只更新 Room.goal 和公共 revision。开始收集时在同一事务比较 expected_goal 与最新 Room.goal，不一致返回 409 GOAL_CHANGED。发布成功将目标复制为 Round.goal，并在 COLLECTING 消息中保留本轮目标。读取问卷、生成提案、重试、表决和展示历史时只用当轮目标。

- 两类开轮均为 3–200 人，按成员资格批次冻结名单。任意阶段均可入群，期间加入者 current.eligible=false，不能交卷或投票。退出立即撤权，删除私有复用记录，已接收的匿名提交仍计入。重新加入分配新成员批次，不恢复本轮资格。群主退出即解散，取消活动任务，失效群码和申请，拒绝迟到结果和后续读取。群主离线不触发退出。

### Room 读取与更新

- `current=null` 为等待群主首次发问卷或直接决策。房间人数 member_count 与历史轮 eligible_count 分开，role 来自认证上下文。eligible、submitted、voted 仅属于当前调用者，群快照不含成员列表、提交数和中途票数。成员列表由独立接口提供，不返回参与记录。只在 COLLECTING / VOTING 返回非空 deadline_at。PUBLISHED、VOTING、CLOSED 有 proposal，仅 CLOSED 有 tally。仅 FAILED 有 failure，其余 can_retry=false。
- 前台每 2 秒读取一次，页面隐藏暂停，恢复立即读。禁止并发轮询，快照以房间 revision 递增覆盖，仅公共状态变化时递增，个人提交和投票不改变公开版本。相同 revision 取更新的 server_now 校时，同轮本人回执只能从 false 变为 true，避免晚到的轮询覆盖回执。倒计时按 `deadline_at - server_now - 本地单调经过时间` 计算，归零锁按钮并刷新，等服务端推进。重连清除旧轮草稿，401 重新登录后用 room_id 恢复。URL 不携带令牌。
- 阶段、角色和时间决定按钮。收到 409 或提交超时先 GET，看本人回执，禁止无条件重放。群主创建房间禁双击，创建超时时不自动重建。旧 ID 的任何变更都拒绝。
- 问卷请求 Config 只传 prompt（0–1000 字）、notice（0–500 字）、sections（1–10 项）和 collect_seconds（30–1800 秒，默认 300）。不传独立的位置或出发时间字段。投票时默认传 vote_seconds=60。
- 首次编辑时前端预填“想要的”和“不想要的”，可改名、删除或调整顺序。两题与新增题遵循相同规则，总共最多 10 个。再次收集使用最近问卷的题目，提示词默认空，公告取当前值。模块 key 用于在本轮定位输入框，不能用来跨轮匹配。新建模块可使用全新的 key。标题去除首尾空白后为 1–20 字，同一轮内按完全相同的文字判重。entries 与 sections 一一对应，每项最多 300 字，未填或只有空格时传空串，允许全部为空。
- 配置错误返回 422 INVALID_INPUT，field 指向对应控件，例如 config.sections[2].title 表示第 3 个标题。成员不足返回 409 TOO_FEW_MEMBERS。未通过检查不得创建轮次、递增说明版本、追加消息或启动计时。A 留在原页，保留所有输入，在出错位置提示。遇到 GOAL_CHANGED 只更新目标并要求确认。如响应丢失则先 GET G，比对 previous_round_id 和实际阶段，未确认前禁止重复发布。

- 开启新轮时 B 先去除首尾空格、统一换行，再将 prompt 与上轮比较、notice 与当前群公告比较。初始版本为 0，首次非空、修改或清空各自 +1。提示词每轮非空就发 PROMPT，跨轮同文也发。公告仅在新增、变更或清空时发 NOTICE。问卷按 PROMPT → NOTICE → COLLECTING 排列，DIRECT 继承公告，按 PROMPT → DECIDING 排列。重试只发 DECIDING。历史消息保留当时公开文本。进入生成、公示、投票、结算、空轮、失败分别写同名阶段事件；重试可再次出现 DECIDING。公示含 proposal，结算含 tally，其他无关字段为 null。Event.text 最多 1200 字，完整容纳 1000 字提示词和消息标题。每次公共状态和相应事件同事务写入。无个人事件。
- A 比较 last_event_seq，按 next_after 补读至 has_more=false，按群和 seq 去重，按账号和群保存最近已提醒序号。首次进入使用快照展示当前说明，群页顶部固定最新非空 Room.notice，变更后更新，清空后撤下。公告变更单独提醒，群主输入按普通消息提示，历史消息不重弹。后端限制新成员只能补读本次入群后的公开事件，当前阶段及生效说明始终由快照提供。

**响应配置**　Room.notice 是群的当前公告，current.config.notice 是本轮发布时的公告快照。current.config.type 为 QUESTIONNAIRE 或 DIRECT，历史配置缺 type 按问卷读取。DIRECT 只含 type、prompt 和继承的 notice。若有前一问卷，current.questionnaire_template 提供 sections 和 collect_seconds 供下次编辑。StartRound 请求只传原四个配置字段。

### I2 · GET R/previous-answer

仅在当前轮次处于 COLLECTING、本人有填写资格、未提交且未截止时允许读取。依据登录身份和群成员资格查询，不接受指定用户或任意历史轮次。退群后重新加入不继承旧资格和个人副本。

1. 只读取同一群、同一成员资格下、当前轮之前最近一次问卷中本人的提交，跳过 DIRECT。若没有这份问卷，返回 `{"source_round_id": null, "entries": []}`。不能回溯更早轮次。
2. B 用上一轮发布的题目名称建立“名称 → 本人答案”映射。两轮标题均只去掉首尾空白，再逐字比较。区分大小写、标点与内部空格。判断名称是否存在，不能用答案是否非空判断。已提交但未填写的题目映射到空字符串。
3. 按本轮题目顺序逐题查找同名项。匹配到的条目返回**本轮 key** 和**上一轮 text**。不比较两轮的 key、题目顺序、题目总数或整份配置。已删除且本轮没有同名题的答案不得返回。无匹配项时返回空数组和 null 来源。
4. A 以返回数组是否包含本轮题目的 key 决定是否显示「使用上一轮答案」。有条目且 `text=""` 时显示按钮并标注“上一轮未填写”，无条目才隐藏按钮。用空值替换已有输入前须明确确认清空。点击只改这一题的草稿，用户仍须 POST answers。响应只留在本人填写页内存，禁止写入公共快照、消息流、日志或持久化缓存。

例如上轮 A、B、C 中 B 的回答为“40 元”，C 留空。本轮题目依次是重建的 B、新增的 D、原来的 C，对应 key 为 b2、d2、c1。接口返回以下内容。

```json
{"source_round_id":"r1","entries":[{"key":"b2","text":"40 元"},{"key":"c1","text":""}]}
```

### 状态机与时间

| 原状态 | 触发条件 | 原子提交后的状态 |
|---|---|---|
| 无轮 / PUBLISHED / CLOSED / EMPTY / FAILED | 群主带正确 previous_round_id 开始，3–200 人 | COLLECTING，冻结名单和配置，按 DB 时间计算截止 |
| 无轮 / PUBLISHED / CLOSED / EMPTY / FAILED | 群主直接输入，沿用开轮检查 | DECIDING，冻结名单，发送时刻写入 collection_closed_at，无收集截止 |
| COLLECTING | 主动结束或到期 | 已交至少一份（含全空）→ DECIDING 并插入任务，零提交 → EMPTY |
| DECIDING | I5 成功，job_id 仍生效 | PUBLISHED |
| DECIDING | 超时、服务错误或校验失败 | FAILED，保留原因码 |
| FAILED | 可重试且未用过重试 | DECIDING，新任务复用原输入及时间，旧任务失效 |
| PUBLISHED | 群主发起投票 | VOTING，建立独立截止 |
| VOTING | 主动结束或到期 | CLOSED，yes > no 才 passed，missed = eligible_count − yes − no |

B 在同一事务按 room → round 顺序加行锁，锁定后另取数据库当前 UTC 时间。提交必须满足当前轮、正确阶段、在名单内、未提交、`now < deadline`。唯一约束做第二道保护。提前关闭与到期扫描共用同一个关闭函数。若写请求发现已到期，先推进并提交，再返回迟到错误，避免抛异常回滚推进。已关闭后再次关闭返回 409，客户端刷新。阶段扫描每秒一次，窗口结束不依赖客户端请求。网络调用不占数据库锁。

**清空历史**　仅 OWNER 在无轮、PUBLISHED、CLOSED、EMPTY 或 FAILED 时可操作，无人数门槛。锁群后更换会话、清空父指针、递增 revision。FAILED 放弃原重试并清掉临时回答。保留原阶段、公告、事件、提案、表决和复用副本。清空与解散都在事务内登记旧会话，提交后由 B 后台调用 ClearHistory，成功后移除登记。失败保留旧 ID，下次继续处理。

## I4 · B 领取与完成任务

B 在直接开轮或关闭有提交问卷的 MySQL 事务内插入 decision_jobs，唯一键为 (round_id, attempt)。独立执行线程空闲后才领取任务。在短事务内把 PENDING 条件更新为 RUNNING，记录 job_id 和 65 秒租约，提交后再发起 I5。截止扫描不等待 gRPC。B 重启后继续领取 PENDING，超出租约的 RUNNING 置 FAILED / TIMEOUT，不自动重发。

写回时再次锁定群和轮次，核验群未解散、仍为当前轮、阶段为 DECIDING、active_job_id 与结果相同、任务仍为 RUNNING 且租约未过期。符合条件才保存并追加公示，同一任务只公示一次。旧任务的成功或失败都不能覆盖新任务。

**历史生效**　领取时从 rooms 读取 agent_session_id 和 agent_head_job_id，首次领取分配随机会话。C 按父链正序回放，通过校验后先按 job_id 保存本轮新增消息和提案。相同任务复用结果。B 只在 LIVE 或 DEGRADED 公示事务中更新历史指针，失败、迟到、事务回滚、演示结果均保留原指针。

## I5 · Spring Boot → Python Agent

**调用方式**　B 连接 `127.0.0.1:50051`，调用一元 RPC `howtosay.agent.v1.DecisionService/Decide` 和同服务的 ClearHistory。请求和响应均为 Protobuf 二进制。metadata 传 `authorization: Bearer <SERVICE_TOKEN>`，C 在调用 Runner 前验证。此令牌仅供两端使用，不转发用户 JWT。明文 gRPC 仅限本机回环。FastAPI 的 `GET /healthz` 只供本机检查，决策无 HTTP 入口。

**生成与联调**　B、C 共用仓库内唯一一份 [decision.proto](decision.proto)，禁止各自复制修改。B 在 Maven 中将 `../../docs/infra` 设为 proto 源目录，由 protoc 和 [protoc-gen-grpc-java](https://grpc.io/docs/languages/java/basics/) 生成消息与 `DecisionServiceGrpc`。C 从仓库根执行以下命令。Makefile 用虚拟 proto 路径生成包内导入，产物在 app/generated，不提交生成代码。

```sh
cd backend/fastapi_agents
make setup  # 已安装依赖时可直接 make proto
```

[请求与响应样例](grpc-examples.json) 包含旧问卷、直接输入、清空请求和提案结果。Java 用 protobuf-java-util 的 JsonFormat、Python 用 ParseDict 分别载入，JSON 只用于测试。新增字段使用新编号，删除的字段号保留。修改字段需两端重新生成并回放样例。

**容量检查**　建议两端显式设置接收上限为 4 MiB，并分别校验题目数、答案数和字数。用 200 份问卷、每份 10 题、每题 300 个四字节字符的合成请求验证序列化。该样例编码后约 2.43 MiB。消息传输和满载问卷的决策效果分开验证。

| 消息 | 值与校验 |
|---|---|
| DecisionRequest | job_id 为 1–64 字随机任务标识。goal 取本轮目标，传入脱敏 prompt、session_id、parent_job_id（首轮为空）、input_type。QUESTIONNAIRE=0 传发布题目和 1–200 份打乱、脱敏的 answers，as_of 为收集结束时刻。DIRECT=1 要求会话和非空提示词，题目与回答均为空数组，as_of 为首次发送时间。禁止发送账号、群 ID、个人提交时间、公告、投票和令牌 |
| Section、Answer、Entry | 沿用 HTTP 同名对象的长度要求。问卷轮 1–10 道题，key 和去除首尾空白的标题各自唯一。B 出站时将客户端 key 按题序映射为 q1 至 q10，答案同步映射，脱敏后标题冲突时另取唯一名称。每份 entries 必须恰好覆盖全部 key，无意见传空字符串，允许整份留空。C 从文字与工具获取时空信息 |
| DecisionResult | 回显 job_id 和一份 proposal。C 用 Pydantic 校验，B 映射到 OpenAPI 的 Proposal，复核长度、条数、枚举和来源。拒绝缺失消息、无效时间、未知枚举及 UNSPECIFIED。Timestamp 转 RFC 3339，枚举取名称，空列表显式输出 []，未填写的 text 保留空字符串 |
| Proposal | title、action、reasons、evidence、warnings、mode、conflicts 均须出现在公开 JSON 中。分歧逐项给出 issue、chosen、reason、basis（MAJORITY、TIE、FEASIBILITY）。来源仅允许 group、amap_mcp、open_meteo、campus_demo。证据包含概括事实和 observed_at。信息不足用 DEGRADED 并写明缺失项，虚构数据强制 DEMO。意见冲突仍是成功结果 |

⚠️ 修改说明（张津涛，2026-12-20 15:40，已解决）。原提案长度和条数校验会丢弃已查得的有效答案。按用户要求，DecisionResult 中的提案取消文本长度和数组条数上限，B、C 仍校验必填、非空、枚举、时间和来源。旧值及协调方案见 [CF07](../expected_conflicts/20261220-1540-design-提案输出长度.md#cf07-提案正文与列表)。

**会话规则**　空 session_id 且无父任务的旧问卷按单次执行。多轮消息依次为固定系统指令、有效历史、当前群主消息、可选匿名问卷。会话、任务及群标识不发送给模型。跨会话、父节点缺失或输入类型冲突返回 INVALID_ARGUMENT。历史库不可用返回 UNAVAILABLE。ClearHistory 接收旧 session_id，按会话删除所有分支并返回 google.protobuf.Empty，重复删除成功，仍在处理中的会话稍后重试。

**超时与失败**　B 复用 channel，单次调用的 [deadline](https://grpc.io/docs/guides/deadlines/) 由 `agent.grpc-deadline-seconds` 配置，默认 50 秒，可通过环境变量 `AGENT_GRPC_DEADLINE_SECONDS` 覆盖，关闭自动重试。C 的决策处理预算由环境变量 `DECISION_SECONDS` 配置，默认 45 秒；实际使用该预算与 RPC 剩余时间中的较小值，取消时停止后续工具调用。调整 deadline 时需兼顾 C 的处理预算和 B 的 65 秒任务租约，并为通信及结果写回预留时间；deadline 超过租约不会延长租约。B 将错误保存为本轮 failure，A 从 Room 读取，不转发原始异常、metadata 或上游正文。

| I5 结果 | B 写入的 failure | 群主操作 |
|---|---|---|
| DEADLINE_EXCEEDED，或本地租约过期 | TIMEOUT | 可重试 |
| UNAVAILABLE、RESOURCE_EXHAUSTED，或其他临时服务异常 | UPSTREAM | 可重试 |
| DATA_LOSS、返回结构错误、job_id 不符 | INVALID_RESULT | 可重试，拒绝公示 |
| INVALID_ARGUMENT、UNAUTHENTICATED、PERMISSION_DENIED、UNIMPLEMENTED | UPSTREAM | can_retry=false，开发者检查入参、令牌或契约 |
| 解散或任务失效导致取消 | 不写回 | 丢弃结果 |

仅初次任务的可重试故障允许群主手动重试一次，沿用冻结的目标、输入、as_of、会话和有效父任务，分配新 job_id。超时不能保证外部供应商未计费。

**联调记录（张津涛，2026-12-20 17:11，已解决）**　C 离线后，gRPC 通道可能仍在退避。B 保留首轮快速失败行为，仅在群主手动重试时使用 [wait-for-ready](../../backend/springboot_common/src/main/java/com/howtosay/business/modules/decision/infrastructure/client/GrpcDecisionGateway.java#L28)。等待连接和执行共用原 gRPC 期限，无自动重发，重试次数、HTTP 和 protobuf 字段不变。

## I1–I3 · HTTP 错误与模拟

错误体至少包含 code 和 message，例如 `{"code":"DEADLINE_PASSED","message":"已截止，请刷新房间"}`。B 用 Spring MVC 统一处理参数校验与业务异常，禁止回显原始问卷。字段错误可额外带 field。统一将响应标为 `Cache-Control: no-store`。

| HTTP | code | A 的动作 |
|---|---|---|
| 401 / 403 / 404 | UNAUTHORIZED / FORBIDDEN / NOT_FOUND | 重新登录 / 隐藏无权动作 / 检查群码或房间 |
| 409 | USERNAME_TAKEN、ROOM_FULL、CODE_EXPIRED、TOO_FEW_MEMBERS、REQUEST_RESOLVED、GOAL_CHANGED | 修正输入、转群 ID 申请或刷新审核列表 |
| 409 | STALE_ROUND、BAD_PHASE、DEADLINE_PASSED、ALREADY_SUBMITTED、ALREADY_VOTED | 重读 Room，以本人回执和最新阶段为准 |
| 403 / 410 | NOT_ELIGIBLE / DISSOLVED | 仅查看当前公开内容 / 清除群页面并返回首页 |
| 422 / 429 / 500 | INVALID_INPUT / RATE_LIMITED / INTERNAL | 提示修正 / 退避 / 保留当前页并允许刷新 |
| 502 / 504 | UPSTREAM / INVALID_RESULT / TIMEOUT | 提示生成失败，保留当前页；FAILED 且 can_retry=true 时由群主重试 |

A 读取 [rooms.json](rooms.json) 的 lobby → form → sent → thinking → published → voting → tie 或 pass → again，另有 empty、failed 和 direct 分支。示例为不同测试分支，不能把 tie 与 pass 顺序播放。切到 MEMBER 需替换 role 和本人布尔值。examples.json 中 UpdateGoal 与 Room 演示修改群目标后本轮目标保持不变，JoinOutcome 是通过群 ID 申请的响应，Feed 对应从 pass 到 again，PreviousAnswer 对应 again 中重建的“预算”和上轮留空的“不想要的”，新增的“最晚结束时间”不返回，Conflict 是独立的时间争议样例。B 使用 `AGENT_MODE=stub` 时在进程内读取 [DecisionResult](grpc-examples.json)，替换 job_id，保留 DEMO 标记。C 可独立回放同文件的 DecisionRequest。双方联调改用 `AGENT_MODE=grpc`，用 Python 测试服务返回合成结果。虚构地点不传真实地图。
