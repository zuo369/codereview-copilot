# agent-service — 模块 C：Agent 智能服务

Python 3.11 + FastAPI。负责内容：

1. 内部接口（`/internal/v1/*`，INTERNAL_TOKEN 鉴权、health）
2. ReAct + CoT 多 Agent 编排（阶段事件 SSE 推送）
3. 专职 Agent：仓库状态 / RAG 调用图 / Codediff / 总结 / 评审（注册机制可扩展）
4. 上下文构建：知识图谱、MCTS 检索、代码切片、总结压缩
5. 模型适配层：文心大模型（主选）、OpenAI 兼容协议（预留）、token 计费上报
6. 微调与评测：数据集构建、PEFT/LoRA 实验、SWE-bench Lite 评测

完整任务清单见 [项目架构说明书](../../docs/项目架构说明书.md) 第 9.5 节（C2-1 ~ C2-6）。

## 目录结构

```
agent-service/
├── app/
│   ├── api/            # FastAPI 路由与鉴权
│   ├── orchestrator/   # ReAct 编排状态机
│   ├── agents/         # 专职 Agent 实现与注册表
│   ├── context/        # 知识图谱 / MCTS / 切片
│   ├── llm/            # 模型适配层（ernie_client / openai_compat / registry）
│   └── schemas/        # Pydantic 模型（对齐 shared/contracts）
├── training/           # LoRA 微调脚本（PEFT）
└── evaluation/         # 数据集构建与 SWE-bench Lite 评测
```

## 工程初始化步骤（C2-1）

```bash
cd agent-service
python -m venv .venv
.venv\Scripts\activate        # Windows
pip install fastapi uvicorn pydantic pydantic-settings httpx
uvicorn app.main:app --port 8000
```

## 知识图谱与检索（C2-4）

```
app/context/
├── graph.py      # CodeGraph：project→file→class→function 四级节点，contains/import/call/extends 边
├── parser.py     # 轻量解析：Python ast 精确；Java / TS 正则启发式（其他语言仅文件节点）
├── cache.py      # 磁盘 JSON 缓存：键 = 仓库标识 + 文件内容摘要（内容变化自动失效）
└── retriever.py  # 调用链切片（依赖/影响面 BFS）+ 轻量 MCTS 关键路径 + 行预算裁剪
```

- `RagAgent` 构建/加载图谱并检索，切片经 `build_review_messages` 的「相关代码切片」段落注入评审提示词；
- 构建/检索任何失败自动降级为「仅文件上下文」（`mode=fallback` + degraded，说明书 8.5）；
- 缓存目录由 `GRAPH_CACHE_DIR` 配置（默认 `~/.crc/graphs`），版本或内容变化自动失效；
- 当前图谱数据源为评审请求携带的文件内容（真实仓库拉取与全量建图待 C3-2）。

## 关键约定

- 内部接口以 `shared/contracts/` 为准（第 5.4 节）；Pydantic 模型与 Schema 字段一一对应；
- 文心 API Key 等密钥只通过环境变量注入（`.env` 不入库）；
- 实验记录写入 `evaluation/experiments/`（配置、数据集版本、指标、结论）。

## 提交前自测

- `ruff check` + `pytest` 通过；
- `/internal/v1/health` 可返回模型连通性状态；
- 契约相关变更同步更新 `shared/contracts/examples/`。
