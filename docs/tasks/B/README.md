# B · Spring Boot 业务后端

[三人进度](../README.md) · [启动](../../../backend/README.md) · [Java 工程](../../../backend/springboot_common/README.md) · [HTTP](../../infra/openapi.yaml) · [事务与状态机](../../infra/contracts.md) · [验收](../../prd/acceptance.md)

**联调基线**　B 已挂载群、问卷、直接决策、清空历史和表决接口。C 未上线时用 `AGENT_MODE=stub` 开发收集与表决。下表中「已有」表示仓库现状，带复选框的步骤均待实现或验收。

| 时间预算 | 开发顺序 | 交付给谁 |
|---|---|---|
| D1 上午 · 3 h | B0 启动 → B1 群与成员 | A 用真实 JWT 创建、加入、重进房间 |
| D1 下午 · 4 h | B2 快照与事件 → B3 发布、提交 | A 能在手机完成一轮提交，C 收到脱敏样例 |
| D2 上午 · 4 h | B4 复用与表决 → B5 截止与任务 | 用桩完成四人双轮，平票和空轮可复测 |
| D2 下午 · 3 h | B6 联调、异常和清理 | C 真实传输，A 验证失败、重试、退群及解散 |
| D3 · 5 h + 2 h 缓冲 | B7 独立连接并发、压测和恢复 | 记录 T03、T04、T07、T09，协作 T01、T02、T05、T08 |

## B0　识别可复用代码

从 [业务根包](../../../backend/springboot_common/src/main/java/com/howtosay/business/) 开始，下文的 room/、round/、account/ 和 decision/ 均相对该包内的 [modules/](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/)。表结构由 [Flyway 迁移目录](../../../backend/springboot_common/src/main/resources/db/migration/) 管理。先按[统一启动说明](../../../backend/README.md)在仓库根目录运行 `sh backend/init-env.sh` 并配置业务库账号。业务集成测试需要独立的 hts_business_test 库，启动应用必须配置 JWT_SECRET 和 ANSWER_REUSE_KEY。

```sh
cd backend/springboot_common
mvn -v                         # 确认 JDK 21
mvn test                       # 无需 C，默认跳过 GrpcSmokeTest
AGENT_MODE=stub mvn spring-boot:run   # 自动校验并迁移 hts_business
```

**数据库变更**　只需预建业务库，[V1](../../../backend/springboot_common/src/main/resources/db/migration/V1__init_business.sql) 由 Flyway 在启动时执行。新增结构使用下一可用版本号，已执行的文件不可修改。合并前检查版本冲突，并在独立测试库上验证从空库创建和从上一版升级。运行 `mvn -Dhts.mysql.smoke=true -Dtest=FlywayMigrationTest test` 会对当前配置库执行待处理迁移并验证结果。

| 已有代码 | 新实现如何使用 |
|---|---|
| [AccountController](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/account/controller/AccountController.java) → [AccountAssembler](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/account/assembler/AccountAssembler.java) → [AccountCommandServiceImpl](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/account/app/cmd/impl/AccountCommandServiceImpl.java) → [AccountRepositoryImpl](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/account/infrastructure/repository/AccountRepositoryImpl.java) | Controller 取身份、校验请求、组装命令。应用服务组织事务，Repository 隔离 Mapper 和 DO |
| [SecurityConfig](../../../backend/springboot_common/src/main/java/com/howtosay/business/infrastructure/security/SecurityConfig.java)、[ApiExceptionHandler](../../../backend/springboot_common/src/main/java/com/howtosay/business/common/web/ApiExceptionHandler.java)、[错误码](../../../backend/springboot_common/src/main/java/com/howtosay/business/common/error/ErrorCodeEnum.java) | 身份只取 `actor.getName()`。直接返回响应对象，失败抛 BusinessException，禁止把请求原值拼到错误消息 |
| [RoomApi](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/room/controller/RoomApi.java)、[RoundApi](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/round/controller/RoundApi.java) | RoomController 与 RoundController 已挂载房间和轮次接口，含直接开轮及清空历史 |
| [DatabaseClock](../../../backend/springboot_common/src/main/java/com/howtosay/business/infrastructure/db/DatabaseClock.java)、[IdUtils](../../../backend/springboot_common/src/main/java/com/howtosay/business/common/utils/IdUtils.java)、[TextUtils](../../../backend/springboot_common/src/main/java/com/howtosay/business/common/utils/TextUtils.java) | 锁后获取 UTC 时间，使用随机 ID 和保留前导零的六位码，文本按 Unicode 码点计数 |
| [测试目录](../../../backend/springboot_common/src/test/java/com/howtosay/business/) | HttpContractTest 比对全部 HTTP 路径、方法和操作名。BusinessContractTest 校验 12 份快照和个人副本，DecisionContractTest 校验 I5。业务并发测试另加独立 MySQL 测试库 |

- [ ] 用两个临时账号验证注册、错误密码、重名、同名不同大小写。确认响应只有 `access_token/user_id/expires_at`，错误请求不含密码。Redis 停机时复测限频。
- [ ] 与 A 对齐 [Vite 代理](../../infra/README.md)。代理必须覆盖 X-HTS-Source，B 只在回环连接上读该头。登录和猜码均按账号、来源分别限制。

## B1　群与成员事务

**落点**　新增 `room/controller/RoomController`、`room/app/{cmd,query}/impl`，实现 [RoomCommandService](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/room/app/cmd/RoomCommandService.java) 和 [RoomQueryService](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/room/app/query/RoomQueryService.java)。在 room/domain/repository 定义锁群、读取有效成员、处理待审申请等方法。用 room/infrastructure 下的 repository、mapper、dataobject、converter 访问 rooms、room_members 和 join_requests。

| 待实现方法 | 写入顺序与判定 | 返回 / 验收 |
|---|---|---|
| createRoom、updateGoal | 用 [RoomPolicy](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/room/domain/value/RoomPolicy.java) 校验目标。建群同事务写 rooms 和群主成员行，code 到期为 DB 时间 + 300 秒。唯一键冲突后换码，过期码置空后可复用。修改仅允许 owner_id，递增 revision | 命令后调用 getRoom。PATCH 后旧 Round.goal 保持不变 |
| joinRoom | 调 `AttemptLimiter.check("join", userId, ClientAddress.source(http))`。按码定位后锁群并复核码、解散状态和到期时间。仅 now < expiresAt 有效 | 299.999 秒可加入，300 秒拒绝。曾退出、被拒或待审都可凭有效码免审 |
| applyToRoom、listRequests、reviewRequest | 已在群返回 JOINED，未入群复用唯一 PENDING。列表仅群主可读。审批核验 request_id 所属群、待审状态、群主和容量 | JoinOutcomeResponse 两分支互斥，满员保持 PENDING，已处理返回 REQUEST_RESOLVED |
| leaveRoom | 普通成员设 left_at，删除私有副本。群主退出写 dissolved_at，失效群码、申请、活动任务，登记旧会话清理任务，清理匿名原文、选票与副本 | 返回 LEFT 或 DISSOLVED。后续读取、提交和旧任务写回均被拒绝 |

- [ ] 凭码和审批共用同一个入群函数。锁群后先判断已有有效成员，再数 `left_at IS NULL`。最多 200 人，待审不占位。重入更新原成员行并递增 membership_epoch，保存当下 last_event_seq 到 joined_after_seq。凭码成功同步关闭该人的待审申请。
- [ ] **交给 A**　两账号通过 5173 创建、凭码加入、刷新。重复加入不增加人数，退出再加入不能恢复当前轮资格。对应 T01.2–T01.14。

## B2　本人快照和公开事件

- [ ] 实现 `getRoom(RoomQuery)`。同一读快照查群是否解散、当前成员和 revision。通过后才能调用 [RoomCache.readAuthorized](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/room/infrastructure/cache/RoomCache.java)。缓存只放 [RoomView.Shared](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/room/dto/view/RoomView.java)，按版本 30 秒过期。MySQL 逐次取 role、有效码、serverNow、本人资格和回执，再用 [RoomResponseAssembler](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/room/assembler/RoomResponseAssembler.java) 输出。
- [ ] 资格要求 round_members 与当前成员的 membership_epoch 一致。未开始时 current=null。仅收集和投票有 deadline_at，仅结算有 tally，仅失败有 failure。个人交卷或投票不改变公开 revision。分别实现 myRooms、listRequests 和 listEvents 的响应装配。
- [ ] 在群锁内统一分配递增 seq。公开变化、revision、last_event_seq 和事件同事务提交。读取条件为 `seq > max(after, joined_after_seq)`，升序取 51 条判 has_more，最多发 50 条，用最后已发序号做 next_after。新成员从快照读当前说明。
- [ ] **验收**　同一 revision 下两个用户读同群，只有本人回执不同。断开 Redis 仍可读，退群后留下的缓存无法绕过权限。对照 [rooms.json](../../infra/rooms.json)、[Feed 样例](../../infra/examples.json) 和 T05.1、T08.2–T08.4。

## B3　发布、冻结名单和匿名提交

**落点**　新增 `round/controller/RoundController` 和 `round/app/cmd/impl/RoundCommandServiceImpl`，实现 [RoundCommandService](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/round/app/cmd/RoundCommandService.java)。在 round/domain 放阶段、批次和时间规则。跨模块通过公开服务或领域端口协调，避免直接调用其他模块 Mapper。

1. **发布**　调用 [RoundCommandAssembler.start](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/round/assembler/RoundCommandAssembler.java)。事务内先锁 room，校验 OWNER、previous_round_id、expected_goal，再锁旧轮。首次或 PUBLISHED、CLOSED、EMPTY、FAILED 才能发布，人数 3–200。失败不写任何变更。GOAL_CHANGED 与 STALE_ROUND 要区分。
2. **冻结**　写 rounds.goal、config_json、eligible_count、deadline_at，复制 user_id 与 membership_epoch 至 round_members，更新 current_round_id。prompt 与 notice 分别规范换行、去首尾空白再比较，版本从 0 独立递增。每轮非空提示词均发 PROMPT，公告仅在新增、修改、清空时追加 NOTICE，再追加 COLLECTING。DIRECT 继承公告，按 PROMPT → DECIDING 写入并建任务，跳过收集与副本清理。快照保留公告和可选的最近问卷模板。
3. **交卷**　用 `RoundCommandAssembler.entries` 转换，再以发布快照的 [Questionnaire.validateAnswer](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/round/domain/value/Questionnaire.java) 检查题目覆盖。锁顺序固定为 room → 核对 current_round_id → round → DatabaseClock.now()。核验资格、阶段、严格早于截止。条件更新 `submitted=false` 必须影响 1 行，同事务插入独立随机 ID 的 answers 及 B4 私有副本。正文不带用户、时间、客户端标识或回执外键。
4. **到期写入**　若锁后才发现到期，调用 B5 的统一关闭逻辑。让事务方法先返回迟到结果，提交后由外层抛 DEADLINE_PASSED。不要在同一事务里抛异常回滚截止推进。

- [ ] **验收**　测试 0/1/10/11 题、重复标题字段路径、全空提交、两个会话同时交卷、旧 ID 写入。全空算已交，零份才 EMPTY。对应 T02、T03、T04。

## B4　上一轮副本和表决

- [ ] 提交时构造「发布标题 → 本人答案」映射，包括空串。[AnswerReuseCipher.Scope](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/round/infrastructure/security/AnswerReuseCipher.java) 绑定群、本人、成员批次、源轮次。序列化后加密写 answer_reuse。加密或写入失败必须连同回执、正文一起回滚。
- [ ] 实现 [RoundQueryService.previousAnswer](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/round/app/query/RoundQueryService.java)。只允许本轮仍可填写的本人读取同群、同批次、最近一次前序问卷的副本，跳过 DIRECT。解密后调用 `Questionnaire.matchPrevious`，返回本轮题序和 key，匹配空串也保留，无匹配返回 null 来源和空列表。提交后清掉本人的上一轮副本，收集截止清掉余下上一轮副本，保留本轮副本。退群、解散立即清除相关记录。
- [ ] startVote 仅从 PUBLISHED 开启 30–1800 秒新窗口。castVote 只查冻结资格和 voted，不要求 submitted。更新回执和写匿名 ballots 同事务。endVote 与自然到期共用 [Tally.settle](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/round/domain/value/Tally.java)，以冻结人数计算 missed，只有 yes > no 通过。结算留汇总与回执并清票向。
- [ ] **验收**　跑 T08.5–T08.11，构造同名重建、改名保留 key、空串、跨设备、退群重入和跨用户读取。跑 T07 的五种计票组合，检查公示前后均不泄漏个人记录。

## B5　自动截止和决策任务

**落点**　[WorkerConfig](../../../backend/springboot_common/src/main/java/com/howtosay/business/infrastructure/config/WorkerConfig.java) 已启用调度并提供独立线程池。新增截止扫描器、任务调度器及 [DecisionJobService](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/decision/app/cmd/DecisionJobService.java) 的独立 Spring 实现。避免同类自调用导致事务失效。

| 步骤 | 必须实现的行为 |
|---|---|
| 每秒补扫 | 按 (phase, deadline_at) 查候选。closeIfDue 重新锁群和轮次，锁后复查。提前结束和自然截止共用内部函数，重复扫描无副作用 |
| 关闭收集 | 零份进入 EMPTY。有提交则保存 collection_closed_at，进入 DECIDING，同事务创建 attempt=1、PENDING 的唯一任务，写 active_job_id 和事件。立即返回 Room |
| 领取 | 先让 decisionExecutor 接受任务，工作线程内调用 claimNext，条件更新 PENDING → RUNNING，设置 65 秒租约。池满等下一次扫描，不要先占租约 |
| 调用 | 领取事务提交后再调 [DecisionGateway.decide](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/decision/domain/service/DecisionGateway.java)。传会话和已公示父任务，使用 Round.goal、prompt 和原 collection_closed_at。仅问卷轮附题目、已提交正文。禁止从 Room.goal、公告或私有副本取值 |
| 完成或失败 | complete 和 fail 分别开短事务重锁。必须同时满足群有效、当前轮、DECIDING、活跃 job_id 一致、RUNNING、租约有效。成功写 Proposal 和 PUBLISHED 事件，LIVE 或 DEGRADED 同事务推进 agent_head_job_id，失败保存受控错误码。过时结果直接丢弃 |
| 重启和重试 | 继续取 PENDING，expireLeases 将过租约任务标为 TIMEOUT，不自动重发。仅初次可重试失败允许一次手动 retryDecision，新 job_id、attempt=2，沿用原 as_of。成功、不可重试、重开或解散时清理匿名正文 |

**清空**　OWNER 清空时在群锁内更换会话、清除父指针、取消旧重试。解散或清空后由 HistoryCleanup 取出旧会话 ID，调用 C 删除成功后再移除任务。

## B6–B7　联调与交付证据

先启动 C 的 DEMO，在 B 执行 `mvn -Dhts.grpc.smoke=true test`。该测试断言 DEMO，真实引擎另跑 LiveHistorySmokeTest。核对 [GrpcDecisionGateway.mapError](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/decision/infrastructure/client/GrpcDecisionGateway.java) 和 [错误表](../../infra/contracts.md)，禁止把上游原文转给 A。

- [ ] **并发**　使用真实 MySQL 独立会话争第 200 个名额、重复交卷/投票、提前结束与定时关闭竞争。断言每人一份、每轮一条初始任务。截止前 1 ms 接受，等于或晚于截止拒绝。
- [ ] **恢复**　停止 C 或模拟超时，验证其他群正常截止。重启 B 补扫过租约任务。故意延迟旧结果，再重开或解散，成功和失败都不能写回。停 Redis 确认限频回退、鉴权与计票不受影响。
- [ ] **容量与交付**　200 人每 2 秒轮询并集中提交，记录延迟、错误数和错计数。提交启动、临时账号、演示库重置与恢复步骤。按 [验收表](../../prd/acceptance.md) 记录版本、用例、结果和脱敏证据，不把框架测试记成业务验收。
