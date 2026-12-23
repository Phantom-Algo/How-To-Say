# 怎么说 · 手机端

最后更新 2026-12-20（Asia/Shanghai）

本入口和另一端共用 [Vue 页面](../shared/LiveApp.vue#L1)。先启动 B、C，按[运行与联调](../测试说明.md#启动)准备依赖。本目录运行以下命令。

```sh
pnpm install --frozen-lockfile
pnpm dev --host 127.0.0.1 --port 5173 --strictPort
```

使用服务端账号。请求路径默认为 `/api/v1`，Vite 将请求代理到本机 8080。构建与跨端验证见[双入口检查](../测试说明.md#双入口检查)。
