# 数据集构建流程（说明书第 7 章落地）

评审数据集 = "代码上下文 + 评审意见"配对样本。构建脚本：`evaluation/build_dataset.py`；
核心逻辑：`evaluation/dataset.py`（按仓库隔离划分 + 版本清单）。

## 五步流程

### 1. 仓库筛选

| 标准 | 要求 |
| --- | --- |
| 语言 | Python / Java / TypeScript（与产品支持语言一致） |
| 规模 | 活跃维护、有 PR review 记录的开源仓库（star 数作为参考） |
| License | MIT / Apache-2.0 等允许衍生使用的许可证（排除 copyleft 传染性仓库） |
| 排除项 | 生成代码（protobuf 产物等）、vendored 第三方目录、超大文件（>5000 行） |

### 2. diff 与评审意见配对

- 数据来源：GitHub PR 中"变更过的文件 + reviewer 的评审评论"
- 配对单元：一条样本 = 单个文件（`content` 上下文 + `diff` 变更 + `findings` 评审意见）
- findings 规范化：文件路径、行区间（新文件侧）、严重度、类别、标题、说明、建议
  （字段定义见 `evaluation/dataset.py::GoldFinding`，别名对齐契约 Finding）

### 3. 清洗去重

- 丢弃：findings 为空的 diff、纯格式变更（仅有空白/import 排序）、无法定位行号的评论
- 去重：同一仓库同 commit 同文件只保留一条；语义重复的评审意见合并
- 抽样复核：按 10% 抽样人工复核 finding 质量

### 4. 划分（按仓库隔离，防泄漏）

```powershell
& ".\.venv\Scripts\python.exe" -m evaluation.build_dataset --input evaluation/datasets/raw/samples.jsonl
```

- 同一仓库的全部样本只进入一个划分（train/val/test），避免同仓库相似代码跨划分泄漏
- 默认比例 80/10/10，`--seed` 保证划分可复现
- 仓库数不足时允许 val/test 为空（宁可评测集小也不跨仓泄漏）

### 5. 版本管理

| 产物 | 位置 | 是否入库 |
| --- | --- | --- |
| 原始配对数据 | `evaluation/datasets/raw/` | 否（`.gitignore` 忽略） |
| 划分产物 JSONL | `evaluation/datasets/splits/` | 否 |
| 版本清单 manifest | `evaluation/datasets/manifests/manifest.json` | **是** |

manifest 字段：`version`（仓库+commit 哈希，12 位）、`total`、各划分的 `samples` / `repos` / `sha256`（样本内容哈希）。
数据集任何变动都会改变 `sha256` 与 `version`，实验记录引用该版本号即可追溯。

## 样本 Schema（ReviewSample）

```json
{
  "sample_id": "owner__repo__pr123__file.py",
  "repo": "owner/repo",
  "commit": "abc123...",
  "language": "python",
  "file_path": "src/file.py",
  "content": "……代码上下文……",
  "diff": "……unified diff……",
  "findings": [
    {"filePath": "src/file.py", "startLine": 10, "endLine": 12,
     "severity": "MAJOR", "category": "BUG", "title": "……", "message": "……", "suggestion": "……"}
  ]
}
```
