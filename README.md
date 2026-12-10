# CodeReview Copilot

基于大模型的跨 IDE 代码评审系统（大创项目）。为开发者提供 **编码阶段实时自检** 与 **项目级代码扫描** 两大功能闭环：IDE 插件实时提交评审请求，后端与大模型多 Agent 服务返回流式进度与结构化评审意见。

## 模块划分

项目按三个模块组织开发，模块间通过 `shared/contracts/` 接口契约衔接：

| 模块 | 名称 | 技术栈 | 负责目录 |
| --- | --- | --- | --- |
| 模块 A | 前端与 VS Code 插件模块 | TypeScript + Vue 3 | `clients/vscode/`、`clients/web/` |
| 模块 B | JetBrains 插件与业务后端模块 | Java + Spring Boot 3 | `clients/jetbrains/`、`server/`（auth/review/rule/usage/common/config） |
| 模块 C | Agent 智能与集成模块 | Python + FastAPI | `agent-service/`、`shared/contracts/`、`deploy/`、`server/`（scan/gateway） |

模块任务清单（编号 A1-1 ～ C3-3）见 [项目架构说明书](docs/项目架构说明书.md) 第 9 章。

## 目录结构

```
codereview-copilot/
├── clients/
│   ├── vscode/                # 模块 A：VS Code 插件（TypeScript）
│   ├── jetbrains/             # 模块 B：JetBrains 插件（Java, Gradle）
│   └── web/                   # 模块 A：Web 控制台（Vue 3 + Element Plus）
├── server/                    # 模块 B：业务后端（auth/review/rule/usage）
│                              # 模块 C：scan/gateway
├── agent-service/             # 模块 C：Agent 智能服务（FastAPI）
│   ├── app/                   # api / orchestrator / agents / context / llm / schemas
│   ├── training/              # LoRA 微调脚本（PEFT）
│   └── evaluation/            # SWE-bench Lite 评测脚本与实验记录
├── shared/contracts/          # 跨端契约（JSON Schema + SSE 事件 + 示例报文）
├── docs/                      # 架构说明书、ADR、用户手册
├── deploy/                    # docker-compose.yml、nginx.conf（后期启用）
└── .github/                   # CI 工作流、PR 模板
```

## 快速上手

### 环境要求

| 工具 | 版本 |
| --- | --- |
| Node.js | 20 LTS |
| JDK | 17 |
| Python | 3.11 |
| MySQL | 8.0 |
| Redis | 7 |
| Git | 2.40+ |

### 本地启动顺序（各模块工程初始化后生效）

```
1. 复制 .env.example 为 .env 并填写配置（.env 不入库）
2. docker compose up -d mysql redis     # 或本地安装（deploy/）
3. cd agent-service && uvicorn app.main:app --port 8000
4. cd server && ./mvnw spring-boot:run  # 8081
5. cd clients/web && npm run dev        # 5173
6. VS Code 中 F5 启动插件调试宿主；JetBrains 使用 ./gradlew runIde
```

### 端口约定

| 服务 | 端口 |
| --- | --- |
| Nginx（对外入口） | 8080 / 443 |
| Spring Boot 后端 | 8081 |
| Agent 服务 | 8000 |
| Web 开发服务器 | 5173 |

## 分支与协作流程

- `main`：集成分支，受保护，禁止直接 push，必须经 Pull Request 合入；
- 每人常驻自己的模块分支：`dev/module-a-vscode-web`、`dev/module-b-jetbrains-server`、`dev/module-c-agent-integration`；
- 任务完成后推送模块分支 → 提 PR（目标 `main`）→ 组长 Review 合并 → 组长整合调试；
- 合入后各组员将 `main` 合并回自己的模块分支保持同步。

详细流程（含命令示例）见架构说明书 6.2 节。

## 契约先行

`shared/contracts/` 是三端接口的唯一事实来源：

- `review.schema.json` — 评审请求 / Finding / 结果 / 统一响应体定义；
- `sse-events.md` — SSE 事件协议（stage / finding / done / error / ping）；
- `examples/` — 各端开发与契约测试使用的示例报文；
- `validate_contracts.py` — 本地与 CI 共用的契约校验脚本。

修改契约必须：提 issue → 组长评审 → 更新契约与示例 → 通知三端同步修改。

## 文档

- [项目架构说明书](docs/项目架构说明书.md)（总体架构、接口设计、模块任务清单、里程碑）
- [ADR 模板](docs/adr/000-template.md)（重要架构决策记录）
