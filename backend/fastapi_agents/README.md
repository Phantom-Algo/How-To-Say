# C · 决策服务

[统一启动](../README.md) · [逐项开发说明](../../docs/tasks/C/README.md) · [配置模板](.env.example) · [统计库迁移](alembic/versions/)

在本目录执行 `make setup`，按 uv.lock 安装 Python 3.12 依赖并从仓库唯一的 decision.proto 生成 app/generated。执行 `make test` 会在临时端口启动真实 grpc.aio 服务，独立于 Java 和 MySQL。运行 `make run` 需要配置 SERVICE_TOKEN。HTTP 只有 GET /healthz，默认端口 8100。gRPC 默认端口 50051。不要并行启动两个 worker。

| 代码 | 已有行为 |
|---|---|
| [main.py](app/main.py) | create_app(settings, engine) 注入服务，lifespan 绑定和停止 gRPC |
| [rpc.py](app/modules/decision/rpc.py) | 认证、解码、校验、超时控制、错误映射和统计，job_id 由服务端回填 |
| [models.py](app/modules/decision/models.py) | DecisionInput、Proposal 和嵌套模型，校验题目覆盖、来源与模式 |
| [engine.py](app/modules/decision/engine.py) | DecisionEngine 接口、DemoEngine、按请求记录工具调用的 RunUsage |
| [model.py](app/infrastructure/model.py) | 提供关闭跟踪和 SDK 重试的 DeepSeek 运行配置，尚未接入 Runner |
| [database.py](app/infrastructure/database.py) | SQLAlchemy Core 表定义和异步连接工厂，应用写入与 Alembic 共用 |
| [stats.py](app/infrastructure/stats.py) | 只接收任务号、结果码、耗时和工具调用次数，最多 64 个待写任务 |

## Alembic 统计库迁移

本机预建 `hts_agent`，将连接信息写入本目录的 `.env`。Alembic 直接加载 [DatabaseSettings](app/common/config.py)，无需启动 FastAPI、生成协议代码或配置服务令牌。迁移和统计只接受 `127.0.0.1` 上的 `mysql+asyncmy` 连接，库名必须是 `hts_agent`。

```sh
# 首次使用先安装锁定依赖
uv sync --locked
make migrate       # alembic upgrade head
make db-check      # 当前版本到达 head，数据库结构与 metadata 一致
```

首次迁移执行 [0001](alembic/versions/0001_create_agent_runs.py)，创建 agent_runs 和版本表 alembic_version。重复执行 `make migrate` 只应用待处理版本。服务启动和普通单元测试不执行 DDL。空库初始化需要 CREATE 及维护版本表的读写权限。若使用独立迁移账号，可在运行命令时通过环境变量覆盖 AGENT_DATABASE_URL，运行期账号只需向 agent_runs 写入。

**变更流程**　先修改 [SQLAlchemy 表定义](app/infrastructure/database.py)，再在已升级到最新版本的开发库生成新版本。审核升级和回滚内容，确认没有误删表或敏感列。已应用的版本保持不变。多人合并前检查只有一个 head。

```sh
.venv/bin/alembic revision --autogenerate -m "describe change"
.venv/bin/alembic heads
# 审核生成的版本后
make migrate
make db-check
```

**验证**　`make test` 默认不连接 MySQL。显式执行 `HTS_MYSQL_SMOKE=1 make test` 会用 RunStats 异步写入一条随机编号的合成记录，读回后删除该记录，需对 agent_runs 有 SELECT、INSERT、DELETE 权限。若已有手工创建的表但缺少版本记录，先检查结构和备份，不要直接覆盖历史。首版降级会删除统计表。

## 本地配置

AGENT_DATABASE_URL 留空时关闭统计。启用时按模板设置 mysql+asyncmy，密码要做 URL 编码。使用 MySQL 8+ 的密码认证时，如首次连接出现 2061，可把可信 MySQL 实例的 **public_key.pem** 路径写到 AGENT_DATABASE_PUBLIC_KEY。不要使用私钥。统计失败检查服务日志中的异常类型和数据库授权，禁止打印连接串、工具参数或原始异常。

DEMO 不读取真实凭据发起请求。运行真实 Runner、接高德官方 MCP 和 Open-Meteo、按人数汇总与事实核验均在 C 的待办中。
