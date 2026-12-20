# 双后端联调

[分工与进度](../docs/tasks/README.md) · [Spring Boot](springboot_common/README.md) · [FastAPI](fastapi_agents/README.md) · [协议](../docs/infra/contracts.md)

| 要验证的内容 | 需要的进程 | 通过标志 |
|---|---|---|
| Java 分层、HTTP 样例、桩、加密 | JDK 21、Maven 3.9 | `mvn test`，业务集成测试使用专用库 hts_business_test，跨进程测试默认跳过 |
| 业务库迁移 | B、MySQL 8+ | `mvn -Dhts.mysql.smoke=true -Dtest=FlywayMigrationTest test` 应用待执行的迁移并检查表结构 |
| Python 入参、鉴权、取消、满载 | uv、Python 3.12、make | `make setup && make test` |
| Java → gRPC → Python | 先启动 C，再在 B 运行联调测试 | `GrpcSmokeTest` 返回 DEMO |
| Agent 历史与统计库迁移 | C、MySQL 8+ | `make migrate && make db-check` 更新至最新版本并检查结构 |
| 注册登录 | B、MySQL 8+、Redis | 注册后登录得到相同 user_id，错误口令为 401 |
| 完整群流程、真实工具 | 待 [B](../docs/tasks/B/README.md) 和 [C](../docs/tasks/C/README.md) 补齐用例 | 见 [T01–T10](../docs/prd/acceptance.md) |

## 首次配置

在**仓库根目录**执行。脚本只生成本地配置，检测到已有文件即退出。两个文件共享一个随机服务令牌，JWT 与个人副本使用两个独立的 32 字节 Base64 密钥。切勿提交或输出密钥。保留旧的复用密钥，否则原副本将无法解密。

```sh
sh backend/init-env.sh
mysql -u root -p -e 'CREATE DATABASE IF NOT EXISTS hts_business CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin'
mysql -u root -p -e 'CREATE DATABASE IF NOT EXISTS hts_agent CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin'
```

运行 Java 集成测试前请单独预建 `hts_business_test`。测试会清空测试库业务数据。已有库可跳过对应的建库命令。B 启动时由 [Flyway 迁移](springboot_common/README.md#flyway-业务库迁移)自动建表和升级，C 配置 AGENT_DATABASE_URL 后，在 fastapi_agents 目录显式运行 [Alembic 迁移](fastapi_agents/README.md#alembic-统计库迁移)。将实际连接参数写入各自目录下的 `.env`。单独配置某端时从其 `.env.example` 复制，按注释生成独立密钥，联调时手动对齐 SERVICE_TOKEN。

推荐为两个应用分别配置限定到各自库的账号。B 默认用数据源账号迁移，除了 SELECT、INSERT、UPDATE、DELETE，V1、V2 还需要 CREATE、REFERENCES 和 ALTER 等迁移权限。若将迁移账号与运行账号分开，在启动环境中额外设置 SPRING_FLYWAY_USER、SPRING_FLYWAY_PASSWORD，确保两者连接同一业务库。C 迁移时需要建表、读写 alembic_version 等权限，运行时需要对 agent_runs 执行 INSERT，对 agent_turns 执行 SELECT、INSERT 和 DELETE。

## 两个终端验证 I5

**终端 C** 在仓库根执行以下命令。生成代码只在本地，首次安装和修改 proto 后均需生成。

```sh
cd backend/fastapi_agents
make setup
# 多轮 live 须配置 AGENT_DATABASE_URL，首次启动和版本更新前执行
make migrate && make db-check
make test
make run
```

**终端 B** 也从仓库根执行。最后一个命令启动应用，前面的联调测试会单独创建 Spring 容器，直接调用 C。

```sh
curl -fsS http://127.0.0.1:8100/healthz
cd backend/springboot_common
mvn -Dhts.grpc.smoke=true test
AGENT_MODE=grpc mvn spring-boot:run
```

健康检查只反映 gRPC 已绑定和当前引擎类型。B 的 `AGENT_MODE=stub` 在进程内读取样例，`grpc` 走真实传输。GrpcSmokeTest 要求 C 使用默认 demo。C 切换到 [LiveEngine](fastapi_agents/README.md#决策引擎) 后，gRPC 决策会调用 DeepSeek 并产生费用。此时在 B 目录执行 `mvn -Dhts.grpc.live=true -Dtest=LiveHistorySmokeTest test` 可验证问卷、追问、重放与清空。A 只访问同源 `/api/v1`，唯一局域网入口为 Vite 5173。

## 故障定位

| 现象 | 先检查 |
|---|---|
| 缺生成文件 | C 执行 `make proto`，B 执行 `mvn clean test`。保持 docs/infra 相对路径 |
| UNAUTHENTICATED 或 UNAVAILABLE | 核对服务令牌、回环端口、进程和重启后的配置，不打印 metadata |
| 统计表无记录 | 检查是否启用统计、独立账号权限和可信公钥。写入异步完成，失败不会重发模型请求 |
| HTTP 401 / 404 | 携带有效用户 JWT。当前只有注册登录已挂载，其他接口按任务接入 |
| 构建或启动异常 | 用 `mvn -v` 确认 JDK 21，运行 jar 时先停旧进程再重新打包。C 使用一个 worker，关闭 reload |
