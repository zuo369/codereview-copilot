# clients/web — 模块 A：Web 控制台

Vue 3 + Vite + Element Plus + Pinia + Axios。页面与任务清单（A2-1 ~ A2-6）对应：

| 任务 | 页面 | 功能 | 实现位置 |
| --- | --- | --- | --- |
| A2-1 | 工程 | Vite + Router + Pinia + Axios 拦截器（JWT 注入、错误统一提示、401 过期跳转） | `src/main.ts`、`src/api/http.ts`、`src/router/` |
| A2-2 | 登录页 | 表单校验、登录、JWT 持久化（localStorage）与过期跳转 | `src/views/LoginView.vue`、`src/stores/auth.ts` |
| A2-3 | 评审历史 | 列表、按触发方式/状态筛选、分页、详情抽屉（findings 渲染） | `src/views/ReviewHistoryView.vue` |
| A2-4 | 扫描报告 | 扫描任务列表、发起扫描、EventSource 实时进度、报告聚合视图（按文件/类别/严重级别） | `src/views/ScanReportView.vue`、`src/views/ScanDetailView.vue` |
| A2-5 | 规则配置 | 规则 CRUD 表格、启用开关、严重级别下拉 | `src/views/RuleConfigView.vue` |
| A2-6 | 用量统计 | 按日/按模型的调用次数、token、费用图表（ECharts） | `src/views/UsageStatsView.vue` |

SSE 封装：`src/composables/useSse.ts`（EventSource + 断线重连 1 次 + 轮询降级，扫描进度与详情实时回显共用）。

## 快速上手

```bash
cd clients/web
npm install
npm run dev          # http://localhost:5173（/api 经 Vite 代理到后端 8081）
npm run build        # vue-tsc 类型检查 + vite 构建 → dist/
npm run lint         # ESLint
```

环境变量（复制 `.env.example` 为 `.env.local`）：

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `VITE_API_BASE_URL` | `http://127.0.0.1:8081` | 后端地址（开发环境经 Vite 代理） |
| `VITE_USE_MOCK` | `false` | 联调前自测：内置 mock 数据，五页可正常交互 |

## 联调前自测（mock 模式）

```bash
# PowerShell
$env:VITE_USE_MOCK='true'; npm run dev
```

打开 http://localhost:5173/ ：

1. 登录页输入任意用户名/密码（mock 模式任意值均可）；
2. 评审历史：列表 4 条 mock 任务，筛选/分页/详情抽屉可交互；
3. 扫描报告：列表含 DONE 与 ANALYZING 任务；「发起项目扫描」跳转详情页，mock SSE 事件流推动进度；
4. 规则配置：新建/编辑/启用开关/删除均生效（内存数据）；
5. 用量统计：汇总卡片、按日折线（三指标切换）、按模型饼图与表格。

## 自测验收（对齐架构说明书 9.3）

- 五页在 mock 数据下可正常交互；
- `npm run build` 与 `npm run lint` 通过；
- 涉及契约字段变更同步更新 `shared/contracts/examples/` 并通知组长。
