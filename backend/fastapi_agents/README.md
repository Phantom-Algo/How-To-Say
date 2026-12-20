# C · 决策服务

[统一启动](../README.md) · [逐项开发说明](../../docs/tasks/C/README.md) · [配置模板](.env.example) · [统计库迁移](alembic/versions/)

在本目录执行 `make setup`，按 uv.lock 安装 Python 3.12 依赖并从仓库唯一的 decision.proto 生成 app/generated。执行 `make test` 会在临时端口启动真实 grpc.aio 服务，独立于 Java 和 MySQL。运行 `make run` 需要配置 SERVICE_TOKEN。HTTP 只有 GET /healthz，默认端口 8100。gRPC 默认端口 50051。不要并行启动两个 worker。

| 代码 | 已有行为 |
|---|---|
| [main.py](app/main.py) | create_app(settings, engine) 注入服务，lifespan 绑定和停止 gRPC |
| [rpc.py](app/modules/decision/rpc.py) | 认证、解码、校验、超时控制、错误映射和统计，job_id 由服务端回填 |
| [models.py](app/modules/decision/models.py) | DecisionInput、Proposal 和嵌套模型，校验题目覆盖、来源与模式 |
| [engine.py](app/modules/decision/engine.py) | DecisionEngine 接口、DemoEngine、按请求记录 Token 和工具调用的 RunUsage |
| [history.py](app/modules/decision/history.py#L13) | 按会话和公示父任务还原历史、保存本轮增量、删除旧会话所有分支 |
| [model.py](app/infrastructure/model.py) | 通过 OpenAIResponsesModel 接入 DeepSeek，关闭追踪和客户端重试 |
| [database.py](app/infrastructure/database.py) | SQLAlchemy Core 表定义和异步连接工厂，应用写入与 Alembic 共用 |
| [stats.py](app/infrastructure/stats.py) | 只接收任务号、结果码、耗时、输入输出 Token 和工具调用次数，最多 64 个待写任务 |

## 决策引擎

默认 `ENGINE_MODE=demo` 回放固定样例，供 B 的 GrpcSmokeTest 使用。切到 `live` 后，[LiveEngine.decide](app/modules/decision/live.py#L58) 按 B 选择的有效历史追加群主消息，问卷轮再追加匿名问卷。系统指令每次只注入一次。模型只生成标题、行动、理由、待确认项和分歧。C 用群主发送时间或问卷批次和收集时间生成 group 证据。直接输入引用历史问卷时另列该批次证据，有待确认项返回 DEGRADED，否则返回 LIVE。

在本目录的 `.env` 中配置下列参数。密钥使用 `DEEPSEEK_API_KEY`，可由当前终端环境提供，环境变量优先于文件。SDK 在基础地址后自动追加 `/responses`。思考强度支持 `none`（关闭）、`low`、`high`、`max`，见 [DeepSeek 接口说明](https://api-docs.deepseek.com/zh-cn/api/create-response/)。

```dotenv
ENGINE_MODE=live
MODEL_NAME=deepseek-flash
DEEPSEEK_BASE_URL=https://api.deepseek.com
DEEPSEEK_REASONING_EFFORT=none
```

修改后重启服务。执行 `ENGINE_MODE=live make run` 可临时启用真实引擎。`/healthz` 返回 `demo: false` 表示已选择 LiveEngine。模型账户和输出可通过下面的合成读书会问卷单独验证，会产生 API 费用。

`DECISION_SECONDS` 是 C 的单次决策处理预算（秒，默认 45，须为正整数）。实际截止时间取它和 B 传入的 gRPC deadline 剩余时间中的较小值；因此把它调得比 B 的 `agent.grpc-deadline-seconds` 更大不会延长等待。修改后需重启服务。

```sh
make proto
HTS_DEEPSEEK_SMOKE=1 .venv/bin/python -m pytest -q -s tests/test_live.py::test_deepseek_responses
```

带 session_id 的 live 决策需要完成下方迁移。历史存储失败返回错误，旧版单次问卷仍可独立运行。地图、天气、按人数分批聚合和完整事实核验见 [C 后续任务](../../docs/tasks/C/README.md#c2先实现可单测的工具)。

## Alembic 统计库迁移

本机预建 `hts_agent`，将连接信息写入本目录的 `.env`。Alembic 直接加载 [DatabaseSettings](app/common/config.py)，无需启动 FastAPI、生成协议代码或配置服务令牌。迁移和统计只接受 `127.0.0.1` 上的 `mysql+asyncmy` 连接，库名必须是 `hts_agent`。

```sh
# 首次使用先安装锁定依赖
uv sync --locked
make migrate       # alembic upgrade head
make db-check      # 当前版本到达 head，数据库结构与 metadata 一致
```

首次迁移执行 [0001](alembic/versions/0001_create_agent_runs.py)，创建 agent_runs 和版本表 alembic_version。[0002](alembic/versions/0002_add_agent_token_usage.py) 增加 input_tokens 和 output_tokens，旧记录填 0。已部署 0001 的库也需升级，迁移账号需要 ALTER 权限。重复执行 `make migrate` 只应用待处理版本。服务启动和普通单元测试不执行 DDL。空库初始化需要 CREATE 及维护版本表的读写权限。若使用独立迁移账号，可在运行命令时通过环境变量覆盖 AGENT_DATABASE_URL，运行期账号需要向 agent_runs 写入，并对 [0003](alembic/versions/0003_agent_turns.py#L13) 创建的 agent_turns 有 SELECT、INSERT、DELETE 权限。表内保留脱敏消息和已校验提案，直到群主清空或解散群。

**变更流程**　先修改 [SQLAlchemy 表定义](app/infrastructure/database.py)，再在已升级到最新版本的开发库生成新版本。审核升级和回滚内容，确认没有误删表或敏感列。已应用的版本保持不变。多人合并前检查只有一个 head。

```sh
.venv/bin/alembic revision --autogenerate -m "describe change"
.venv/bin/alembic heads
# 审核生成的版本后
make migrate
make db-check
```

**验证**　`make test` 默认不连接 MySQL。显式执行 `HTS_MYSQL_SMOKE=1 make test` 会测试跨轮回放和清空，并验证统计写入与去重，需对 agent_runs 有 SELECT、INSERT、DELETE 权限。若已有手工创建的表但缺少版本记录，先检查结构和备份，不要直接覆盖历史。首版降级会删除统计表。

## 本地配置

AGENT_DATABASE_URL 留空时无法使用多轮 live、历史清理与统计。启用时按模板设置 mysql+asyncmy，密码要做 URL 编码。使用 MySQL 8+ 的密码认证时，如首次连接出现 2061，可把可信 MySQL 实例的 **public_key.pem** 路径写到 AGENT_DATABASE_PUBLIC_KEY。不要使用私钥。统计失败检查服务日志中的异常类型和数据库授权，禁止打印连接串、工具参数或原始异常。
