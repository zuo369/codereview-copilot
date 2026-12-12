# 评测（C2-6）

本项目评测分两层协议，互不替代：

| 协议 | 基准 | 状态 |
| --- | --- | --- |
| **SWE-bench Lite**（主基准，跨仓库） | 300 条精选 issue 修复任务，需 docker harness | 复用已有基线结果，微调后按相同协议复测 |
| **finding 级评测**（自研，评审质量） | 本项目构建的评审数据集 test 划分 | 框架就绪（`evaluate.py`） |

## SWE-bench Lite 基线记录

来源：中期报告，原型验证阶段结果（修复信息不对称 = 补全缺失上下文；上下文增强 = 结合本项目上下文构建模块）。

| 阶段 | 解决率 |
| --- | --- |
| 基线（原型） | 21.33% |
| 修复信息不对称后 | 23.00% |
| 结合上下文增强模块 | 26.67% |

后续 LoRA 微调完成后，在相同协议下复测并记录到 `experiments/`。

## finding 级评测（自研协议）

匹配规则：预测 finding 与金标准 finding 属于**同一文件**，且新文件侧行区间在容差
（默认 ±2 行）扩充后**存在交集**，视为匹配（一对一消费）。可选 `--strict` 要求 severity 一致。

```powershell
# 构造离线预测文件后评测（每行 {"sample_id": "...", "findings": [...]}）
& ".\.venv\Scripts\python.exe" -m evaluation.evaluate `
    --gold evaluation/datasets/splits/test.jsonl `
    --pred predictions.jsonl

# JSON 报告 / 严格模式
& ".\.venv\Scripts\python.exe" -m evaluation.evaluate --gold ... --pred ... --strict --json
```

输出：样本数、TP、Precision / Recall / F1。指标计算核心在 `evaluation/metrics.py`（有单测覆盖）。

## 目录

```
evaluation/
├── dataset.py          # 样本 Schema + 按仓库隔离划分 + 版本清单
├── build_dataset.py    # 数据集构建 CLI（见 dataset_build.md 流程文档）
├── metrics.py          # finding 级匹配与 P/R/F1
├── evaluate.py         # 评测 CLI（离线预测文件）
├── dataset_build.md    # 数据集构建流程（说明书第 7 章落地）
├── datasets/           # raw/ 与 splits/ 不入库；manifests/ 入库
└── experiments/        # 实验记录（配置、数据集版本、指标、结论）
```
