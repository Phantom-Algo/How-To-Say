# A · Vue 3 移动端

[三人进度](../README.md) · [接口与错误](../../infra/contracts.md) · [OpenAPI](../../infra/openapi.yaml) · [11 份房间快照](../../infra/rooms.json) · [请求与事件样例](../../infra/examples.json) · [验收](../../prd/acceptance.md)

**第一步先跑通登录，再用快照做完整页面。** 当前 `frontend/` 尚未初始化。B 的注册、登录可以实调，群与轮次仅有 [RoomApi](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/room/controller/RoomApi.java) 和 [RoundApi](../../../backend/springboot_common/src/main/java/com/howtosay/business/modules/round/controller/RoundApi.java) 签名。不要把未挂载的 404 当成入群失败，也不要让页面直接调用 C。

| 时间预算 | 交付 | 联调对象 |
|---|---|---|
| D1 · 7 h | A1 工程与登录、A2 所有静态状态、A3 群与发布 | B 提供真实账号和首个房间 |
| D2 · 7 h | A4 轮询与信息流、A5 本人复用、A6 公示与投票 | B 的群/轮次接口，C 提供提案样例 |
| D3 · 5 h + 2 h 缓冲 | A7 真机双轮、异常路径、录屏 | 主验 T01、T02、T08，协作 T03、T05、T07、T09 |

## A1　新增工程和请求边界

以下路径均相对 frontend，属于待建文件。使用 Vue 3、Vite、TypeScript、Pinia、fetch 和 Vitest。提交依赖锁和不含密钥的环境模板。

| 新增位置 | 实现约定 |
|---|---|
| vite.config.ts | 复制[开发与预览代理](../../infra/README.md)到 server.proxy 和 preview.proxy。保留 /api/v1，使用 socket.remoteAddress **覆盖** X-HTS-Source，不能转发浏览器伪造的来源 |
| src/api/types.ts | 按 OpenAPI 建类型。可空字段和空数组分开，六位码用字符串，ID 不转数字，按 Unicode 码点计字 |
| src/api/http.ts | 相对地址、Bearer、JSON、AbortController、无 body 动作、401/409/422/429 处理。成功直接读响应对象，URL 和控制台不出现凭据或问卷 |
| src/api/rooms.ts、mock.ts | 真、假实现共享方法和返回类型。只在显式 VITE_MOCK 开关下读样例，真实请求失败不得自动回退假数据 |
| src/stores/auth.ts、room.ts | 登录态与房间态分开。登出清草稿、本人回执、上轮回答和轮询；重新登录按 room_id 恢复 |

- [ ] 用本机 B 验证注册成功自动进入首页，错误密码只显示统一提示。建群和加入走模拟适配器，等 B1 开通后切真实接口。

## A2　用快照验视图和权限

| 样例 | 屏幕和交互 |
|---|---|
| lobby | 当前目标、群 ID、人数、群码到期时间。群主可编辑配置，普通成员隐藏管理动作 |
| form → sent → thinking | 显示 Round.goal、说明、输入框和倒计时。本人交卷后锁表单。群主提前结束独立确认，可能放弃自己的未提交问卷 |
| published → voting | 单项提案、冲突、依据、未知项。成员和群主都有票权，未交卷也能投。中途没有票数 |
| tie / pass | 两个互斥结算样例。按 tally 展示三类人数，平票未通过，人数分母为 eligible_count |
| again / failed / empty | 新轮清回执和草稿。失败仅 can_retry 的群主能重试。无人提交不显示提案 |

- [ ] 每个样例分别切换 OWNER、MEMBER、eligible=false。样例时钟以 server_now 重置。本人状态随账号独立，页面不得自行推断他人的进度。

## A3　接群和发布

1. 接 myRooms、createRoom、joinRoom、applyToRoom 和审核流程。有效码保留前导零，过期引导群 ID 申请。PENDING 不进入房间。满员保留申请，群主手动再审。区分退出和解散的确认文案。
2. 目标去首尾空白后 1–500 字。PATCH 只改 Room.goal，已发布轮仍展示 Round.goal。配置从 current.config 深拷贝，首次预填「想要的」「不想要的」，允许删除、重命名和重排。只保留 1–10 题，标题 1–20 字且去首尾空白后唯一，不加独立地点或时间字段。
3. 提示词最多 1000 字、公告 500 字。收集与表决 30–1800 秒，分别默认 300、60 秒。发布传 previous_round_id、expected_goal 和完整 config。422 用 field 定位输入框，保留所有输入。GOAL_CHANGED 先确认最新目标，超时先 GET 再判断是否成功。

**验收**　手机经 5173 完成建群、加入、审批、修改目标、发布和一次交卷。覆盖 T01、T02，重点检查同名标题、跨设备目标变更和响应丢失。

> ⚠️ 修改说明 · **待解决** · 修改人 张津涛 · 修改时间 2026-12-20 13:12（Asia/Shanghai） · [CF02](../../expected_conflicts/20261220-1307-design-群决策会话与信息流.md#cf02-直接决策与投票)、[CF06](../../expected_conflicts/20261220-1307-design-群决策会话与信息流.md#cf06-清空与数据留存)
>
> 为支持仅输入文字和重新开始，群主新增直接决策与清空历史入口。问卷设置只提交原 StartRound 字段。

## A4　轮询和信息流

- [ ] 在 `src/composables/useRoomPolling.ts` 前台每 2 秒请求，未完成时跳过，后台暂停、恢复立即刷新。检查账号、room_id、revision、round_id，旧响应不得覆盖新轮。同轮 submitted、voted 只从 false 变 true，同版本用较新的 server_now 校时。
- [ ] 倒计时使用 deadline_at 减 server_now 再减本地单调经过时间。归零禁用按钮并重读，不在客户端自行结算。409 或提交超时先看本人回执，不自动重发写请求。
- [ ] 按 last_event_seq 补读 events，使用 next_after 翻页直到 has_more=false。按群和 seq 去重。按账号和群保存已提醒序号，首次只读当前说明。更新、清空分别提醒，阅读旧消息时提示新消息并保持滚动位置。

> ⚠️ 修改说明 · **待解决** · 修改人 张津涛 · 修改时间 2026-12-20 13:12（Asia/Shanghai） · [CF01](../../expected_conflicts/20261220-1307-design-群决策会话与信息流.md#cf01-群主输入与公告)
>
> 提示词按轮出现，按 seq 去重。公告展示需覆盖无法回读旧事件的新成员，使用最新快照置顶，滚动区保留每条公告变更。

## A5　本人答案逐题复用

- [ ] 仅当前可填写的本人调用 previousAnswer，禁止传用户参数。按返回的**本轮 key** 建 Map，使用 `map.has(key)` 决定按钮。空串标「上一轮未填写」，缺 key 才隐藏。重建同名题无需沿用旧 key。
- [ ] 替换或清空已有内容先确认。只改变这一题，不自动交卷。提交时覆盖所有当前 key，每项最多 300 字，空白传空串，全空也可提交。上轮副本和草稿只留内存，退群、提交、轮次切换及截止后清掉。
- [ ] 以 [PreviousAnswer 示例](../../infra/examples.json) 回归 T08.5–T08.11。另测重命名保留旧 key、换设备登录、退出后重入和跳过一轮。

> ⚠️ 修改说明 · **待解决** · 修改人 张津涛 · 修改时间 2026-12-20 13:12（Asia/Shanghai） · [CF03](../../expected_conflicts/20261220-1307-design-群决策会话与信息流.md#cf03-跨轮问卷复用与人数)
>
> 直接决策不消耗复用机会，读取服务端返回的来源问卷，不能用轮号相邻判断。

## A6–A7　公示、表决和真机交付

- [ ] 单项提案纯文本渲染，展示行动、conflicts、依据时间、warnings。突出 DEMO 和 DEGRADED，Open-Meteo 提供署名、链接与时段筛选说明。发起表决、确认投票、提前结束分别处理。点「再来一轮」只进入编辑，确认发布才创建新轮。
- [ ] Vitest 覆盖晚到响应、时钟恢复、事件去重、同名空串和清空确认。用四个隔离会话跑[双轮脚本](../README.md)，补群外账号验证越权。检查长标题、键盘、断网、后台恢复及无个人信息泄漏。
- [ ] 从 frontend 运行以下命令，将地址换成演示电脑实际局域网 IP。用手机确认网络面板仅访问 5173。交付锁文件、测试结果、启动说明和两轮录屏。

```sh
npm run test -- --run
VITE_MOCK=false VITE_API_BASE=/api/v1 npm run build
npm run preview -- --host 192.168.1.23 --port 5173 --strictPort
```
