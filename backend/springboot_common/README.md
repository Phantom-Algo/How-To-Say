# B · 业务服务

[统一启动](../README.md) · [逐项开发说明](../../docs/tasks/B/README.md) · [配置模板](.env.example) · [Flyway 迁移目录](src/main/resources/db/migration/)

在本目录运行 `mvn test` 或 `mvn clean package`。准备好本地密钥和 MySQL 后，`mvn spring-boot:run` 默认仅监听 127.0.0.1:8080。Redis 失联时短期限频回退单机。Spring 从当前工作目录按 properties 格式读 .env，不要加 shell 引号，操作系统环境变量优先。

## Flyway 业务库迁移

1. 在 MySQL 中预建 `hts_business`，配置本目录的 `.env`。首次启动自动执行 [V1__init_business.sql](src/main/resources/db/migration/V1__init_business.sql)，创建 11 张业务表。[V2](src/main/resources/db/migration/V2__agent_history.sql#L1) 给 rooms 增加会话和有效父任务，并创建 agent_history_cleanup。Flyway 在同库的 `flyway_schema_history` 中记录版本与校验和。
2. [V3](src/main/resources/db/migration/V3__room_created_at.sql#L1) 新增建群时间，旧群按首次群码到期时间减 300 秒回填。[V4](src/main/resources/db/migration/V4__room_notice.sql#L1) 从当前轮次回填群公告和版本，允许独立公告不关联轮次。后续修改在同一目录新增脚本。并行开发时先协调版本号，合并前确认没有重号。已经应用的脚本保持不变。迁移只操作当前数据源，脚本中不切库。
3. 再次启动会校验历史并执行待处理版本。默认禁止 clean 和自动 baseline。若已有手工建表且无历史记录，先备份并逐项核对结构，再制定接管方案。不要直接删除表或跳过校验。

集成测试会迁移并清空专用库 `hts_business_test` 中的测试数据，需提前创建空库。运行下列命令会对当前配置的业务库应用待执行迁移，再检查历史记录和业务表。

```sh
mvn -Dhts.mysql.smoke=true -Dtest=FlywayMigrationTest test
```

本机 MySQL 9.4.0 在 Spring Boot 3.5.16 管理的 Flyway 11.7.2 下会出现版本兼容性警告。已在专用测试库验证 V1、V2 和重复启动。

## 决策会话

群主通过 [POST rounds/direct](../../docs/infra/openapi.yaml#L225) 直接开轮，或通过 [DELETE agent-history](../../docs/infra/openapi.yaml#L258) 清空历史。清空后新决策立即使用新会话。旧消息由 grpc 模式的调度器每两秒检查一次，C 忙或不可用时保留清理任务。先升级并启动 C，再启用 B 的 grpc 模式。

## 代码入口

在 [com.howtosay.business](src/main/java/com/howtosay/business/) 下按职责定位。

| 路径 | 使用方式 |
|---|---|
| common | BusinessException、ErrorCodeEnum、ErrorResponse、TextUtils、IdUtils。成功返回对象，异常只带公开文案和字段路径 |
| infrastructure | SecurityConfig、SessionTokens、AttemptLimiter、DatabaseClock、AgentConfig 和 WorkerConfig。业务锁定后读取 DB 时间 |
| [account](src/main/java/com/howtosay/business/modules/account/) | 可运行的 Controller → Assembler → CommandService → Repository → UserMapper 参考。用户 JWT 有效期 12 小时 |
| [room](src/main/java/com/howtosay/business/modules/room/) | RoomApi、读写服务接口、RoomView、RoomResponseAssembler、RoomCache。先鉴权查版本再读共享缓存 |
| [round](src/main/java/com/howtosay/business/modules/round/) | RoundApi、读写服务接口、问卷与计票值对象、个人副本加密。提交时按已发布问卷校验 |
| [decision](src/main/java/com/howtosay/business/modules/decision/) | DecisionJobService 定义短事务边界，DecisionGateway 已有 stub 和 grpc 两种实现。协议类只在适配层使用 |

新增业务按模块组织。协议只使用 dto/req、dto/resp，模块间传 dto/cmd、dto/query、dto/result、dto/view。应用服务实现在 app/cmd/impl 或 app/query/impl，领域规则和仓储接口放 domain，Mapper、DO、转换和仓储实现放模块内 infrastructure。不要将 DO 或生成的消息对象返回给前端。

## 运行边界

注册和登录只接受 username、password。账号按大小写区分，密码按 Unicode 码点计长，Argon2 保存哈希。限频初始值为每动作每分钟每账号 10 次、每来源 120 次。来源默认取直连地址。使用[项目代理配置](../../docs/infra/README.md)时，Vite 从实际连接覆盖 X-HTS-Source，B 只接受回环代理的单值来源头。服务令牌只用于 I5。不要开启 SQL 绑定参数、请求正文或调试令牌日志。
