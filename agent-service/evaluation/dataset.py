"""数据集构建核心：样本 Schema、按仓库隔离的划分与版本清单（说明书 4.5.5 / 第 7 章）。

约定：
- 同一仓库的全部样本只进入一个划分（train/val/test），防止信息泄漏；
- 清单（仓库、commit、样本数、内容哈希）入库做版本管理，原始数据与划分产物不入库。
"""

import hashlib
import random
from pathlib import Path

from pydantic import BaseModel, ConfigDict, Field


class GoldFinding(BaseModel):
    """金标准评审意见（字段别名对齐契约 Finding，camelCase / snake_case 均可解析）。"""

    model_config = ConfigDict(populate_by_name=True)

    file_path: str = Field(alias="filePath")
    start_line: int = Field(default=1, alias="startLine")
    end_line: int = Field(default=1, alias="endLine")
    severity: str = "MAJOR"
    category: str = "BUG"
    title: str = ""
    message: str = ""
    suggestion: str = ""


class ReviewSample(BaseModel):
    """一条训练/评测样本：代码上下文 + 评审意见配对。"""

    sample_id: str
    repo: str  # 仓库全名（owner/name），划分与清单的依据
    commit: str = ""
    language: str = ""
    file_path: str
    content: str = ""  # 代码上下文
    diff: str = ""
    findings: list[GoldFinding] = Field(default_factory=list)


def split_by_repo(
    samples: list[ReviewSample],
    ratios: tuple[float, float, float] = (0.8, 0.1, 0.1),
    seed: int = 42,
) -> dict[str, list[ReviewSample]]:
    """按仓库隔离划分 train/val/test。

    - 仓库顺序按 seed 洗牌后逐个整仓分配，直到对应配额填满，其余归 test；
    - 仓库数不足时允许 test/val 为空：宁可评测集小，也不让同仓库样本跨划分泄漏。
    """
    if abs(sum(ratios) - 1.0) > 1e-6:
        raise ValueError("划分比例之和必须为 1")
    if not samples:
        raise ValueError("样本列表为空")

    groups: dict[str, list[ReviewSample]] = {}
    for sample in samples:
        groups.setdefault(sample.repo, []).append(sample)

    repos = sorted(groups)
    random.Random(seed).shuffle(repos)

    total = len(samples)
    quota = {"train": int(total * ratios[0]), "val": int(total * ratios[1])}

    splits: dict[str, list[ReviewSample]] = {"train": [], "val": [], "test": []}
    for repo in repos:
        batch = groups[repo]
        if len(splits["train"]) + len(batch) <= max(quota["train"], 1):
            target = "train"
        elif len(splits["val"]) + len(batch) <= max(quota["val"], 1):
            target = "val"
        else:
            target = "test"
        splits[target].extend(batch)

    # train 兜底：配额小于单仓批量导致 train 为空时，把 test 中样本最多的仓库挪回 train
    if not splits["train"] and splits["test"]:
        repo_sizes: dict[str, int] = {}
        for sample in splits["test"]:
            repo_sizes[sample.repo] = repo_sizes.get(sample.repo, 0) + 1
        largest = max(repo_sizes, key=lambda repo: repo_sizes[repo])
        splits["train"] = [s for s in splits["test"] if s.repo == largest]
        splits["test"] = [s for s in splits["test"] if s.repo != largest]

    # test 兜底：val/test 都空且仍有可调整空间时，把最后一个 train 仓库挪到 test
    if not splits["test"] and len(repos) > 1 and splits["train"]:
        last_repo = max({sample.repo for sample in splits["train"]})
        splits["train"] = [s for s in splits["train"] if s.repo != last_repo]
        splits["test"] = [s for s in groups[last_repo]]

    return splits


def dataset_manifest(splits: dict[str, list[ReviewSample]]) -> dict:
    """版本清单：仓库、commit、样本数与内容哈希（入库做版本管理）。"""

    def _hash(items: list[ReviewSample]) -> str:
        digest = hashlib.sha256()
        for sample in sorted(items, key=lambda s: s.sample_id):
            digest.update(sample.model_dump_json().encode("utf-8"))
        return digest.hexdigest()

    all_repos = sorted({s.repo for items in splits.values() for s in items})
    all_commits = sorted({s.commit for items in splits.values() for s in items if s.commit})
    return {
        "version": hashlib.sha256("".join(all_repos + all_commits).encode("utf-8")).hexdigest()[:12],
        "total": sum(len(items) for items in splits.values()),
        "splits": {
            name: {
                "samples": len(items),
                "repos": sorted({s.repo for s in items}),
                "sha256": _hash(items),
            }
            for name, items in splits.items()
        },
    }


def load_samples(path: Path) -> list[ReviewSample]:
    """读取配对样本 JSONL（每行一个 ReviewSample）。"""
    samples: list[ReviewSample] = []
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.strip():
            samples.append(ReviewSample.model_validate_json(line))
    return samples


def dump_samples(path: Path, samples: list[ReviewSample]) -> None:
    """写出样本 JSONL（划分产物，本地卷保存，不入库）。"""
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8") as handle:
        for sample in samples:
            handle.write(sample.model_dump_json() + "\n")
