# clients/vscode — 模块 A：VS Code 插件

TypeScript + VS Code Extension API。负责任码：

1. 登录与令牌管理（SecretStorage）
2. 上下文采集（选区/整文件/保存 diff、git 信息）
3. 评审命令（评审选区、评审当前文件、项目扫描）
4. API 客户端（REST + SSE，断线重连与轮询降级）
5. 结果渲染（Diagnostics 严重级映射、侧边栏 Webview）
6. 保存自检（防抖 + 静默评审）

完整任务清单见 [项目架构说明书](../../docs/项目架构说明书.md) 第 9.3 节（A1-1 ~ A1-8）。

## 工程初始化步骤（A1-1）

```bash
cd clients/vscode
npm init -y
npm install --save-dev typescript @types/vscode @types/node esbuild
npx tsc --init
```

- `package.json` 中声明 `engines.vscode`、`main`、`contributes`（命令/菜单/快捷键/配置项）；
- 打包：`esbuild src/extension.ts --bundle --platform=node --external:vscode --outfile=dist/extension.js`；
- F5 调试：`.vscode/launch.json` 使用 `extensionHost` 配置。

## 依赖约定

- 接口以 `shared/contracts/` 为准（Schema + SSE 事件）；
- 联调前使用模块 C 提供的 mock 服务（`/mock` 启动方式由模块 C 提供后补充到此处）。

## 提交前自测

- `npm run build` 通过；F5 启动插件宿主，执行三个命令无报错；
- 变更涉及契约字段时，同步更新 `shared/contracts/examples/` 并通知组长。
