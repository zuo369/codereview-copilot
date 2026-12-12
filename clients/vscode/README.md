# clients/vscode — 模块 A：VS Code 插件

TypeScript + VS Code Extension API。基于大模型的代码评审插件，功能与任务清单（A1-1 ~ A1-8）对应：

| 任务 | 功能 | 实现位置 |
| --- | --- | --- |
| A1-1 | 工程初始化：贡献点（命令/菜单/快捷键/配置项）、esbuild 打包、F5 调试 | `package.json`、`esbuild.config.mjs`、`.vscode/` |
| A1-2 | 登录与令牌管理：后端地址设置项、令牌存 SecretStorage、登录/登出命令 | `src/config/`、`src/commands/login.ts` |
| A1-3 | 上下文采集：选区/整文件/保存 diff、git 分支与 commit | `src/context/` |
| A1-4 | 评审命令：评审选区、评审当前文件、项目扫描 | `src/commands/` |
| A1-5 | API 客户端：REST 封装 + SSE 流式订阅（断线重连 1 次、失败回退轮询） | `src/api/` |
| A1-6 | 结果渲染：Diagnostics 严重级映射（BLOCKER→Error 等）+ 侧边栏 Webview 分组列表（点击跳转行） | `src/providers/`、`src/views/` |
| A1-7 | 保存自检：`onDidSaveTextDocument` + 防抖（默认 3s）+ 仅 diff 静默评审 | `src/saveWatcher.ts` |
| A1-8 | 状态栏与进度：`withProgress` 进度、错误提示、扫描完成跳转 Web 报告页 | `src/statusBar.ts`、`src/commands/scanProject.ts` |

## 快速上手

```bash
cd clients/vscode
npm install
npm run build        # typecheck + esbuild 打包 → dist/extension.js
npm run lint         # ESLint
npm run package      # 打包 .vsix
```

F5 调试：`.vscode/launch.json` 已配置 `extensionHost`，按 F5 直接启动插件调试宿主（先执行 preLaunchTask 构建）。

## 配置项（设置 → CodeReview Copilot）

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `codeReviewCopilot.serverUrl` | `http://127.0.0.1:8081` | 后端服务地址 |
| `codeReviewCopilot.repositoryId` | `0` | 工作区在后端登记的仓库 ID（0=未登记） |
| `codeReviewCopilot.severityThreshold` | `INFO` | 仅回传不低于该级别的问题 |
| `codeReviewCopilot.saveReviewEnabled` | `true` | 保存自检开关 |
| `codeReviewCopilot.saveReviewDebounceMs` | `3000` | 保存自检防抖（毫秒） |
| `codeReviewCopilot.uploadMode` | `full` | `diff-only` 仅上传变更片段（隐私优先） |
| `codeReviewCopilot.mockMode` | `false` | 联调前本地自测：内置 mock 流式数据 |

## 联调前自测（无后端）

1. 设置 `codeReviewCopilot.mockMode = true`；
2. 命令面板执行「CodeReview Copilot: 登录 / 配置令牌」，输入任意值模拟登录；
3. 打开任意文件选中几行，右键「评审选区」（或 Ctrl+Alt+R）：
   预期按 `stage → finding → done` 顺序在侧边栏「评审结果」面板流式回显 3 条 mock 问题，
   编辑器出现对应 Diagnostics 标记，状态栏显示「评审：3 个问题」；
4. 修改文件后保存，等待防抖时间，验证保存自检静默评审；
5. 执行「项目扫描」，选择扫描模式后提示创建成功并可跳转 Web 报告页。

## 自测验收（对齐架构说明书 9.3）

- 登录 → 选区评审 → 问题面板全链路通过；
- `npm run build` 与 `npm run lint` 通过；
- 变更涉及契约字段时，同步更新 `shared/contracts/examples/` 并通知组长。
