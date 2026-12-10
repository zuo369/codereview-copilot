# clients/web — 模块 A：Web 控制台

Vue 3 + Element Plus + Vite。负责页面：

| 页面 | 功能 |
| --- | --- |
| 登录页 | 账号密码登录，JWT 存储 |
| 评审历史 | 列表、筛选、分页、详情抽屉 |
| 扫描报告 | 扫描任务列表、EventSource 实时进度、报告聚合 |
| 规则配置 | 规则 CRUD、启用开关、严重级别 |
| 用量统计 | 按日/模型的次数、token、费用图表 |

完整任务清单见 [项目架构说明书](../../docs/项目架构说明书.md) 第 9.3 节（A2-1 ~ A2-6）。

## 工程初始化步骤（A2-1）

```bash
cd clients/web
npm create vite@latest . -- --template vue-ts
npm install vue-router pinia axios element-plus
```

- Axios 拦截器：统一注入 JWT、统一错误提示（错误码分段见契约）；
- SSE：封装 `EventSource` hook，断线重连一次 + 轮询降级；
- 环境变量：`VITE_API_BASE_URL`（见根目录 `.env.example`）。

## 提交前自测

- `npm run build` 通过；
- 五页在 mock 数据下可正常交互；涉及契约字段变更同步更新 `shared/contracts/examples/`。
