"""数据集构建 CLI：配对样本 JSONL → 按仓库隔离划分 → 输出划分文件与版本清单。

用法（在 agent-service 目录下）：
    python -m evaluation.build_dataset --input evaluation/datasets/raw/samples.jsonl

约定（说明书第 7 章）：
- 原始配对数据放 evaluation/datasets/raw/（不入库）；
- 划分产物写 evaluation/datasets/splits/（不入库）；
- 版本清单写 evaluation/datasets/manifests/manifest.json（入库）。
"""

import argparse
import json
from pathlib import Path

from .dataset import dataset_manifest, dump_samples, load_samples, split_by_repo

_BASE_DIR = Path(__file__).resolve().parent


def main() -> None:
    parser = argparse.ArgumentParser(description="按仓库隔离划分评审数据集")
    parser.add_argument("--input", required=True, help="配对样本 JSONL 路径")
    parser.add_argument("--out-dir", default=str(_BASE_DIR / "datasets" / "splits"))
    parser.add_argument(
        "--manifest",
        default=str(_BASE_DIR / "datasets" / "manifests" / "manifest.json"),
        help="版本清单输出路径（入库）",
    )
    parser.add_argument("--seed", type=int, default=42)
    parser.add_argument(
        "--ratios",
        type=float,
        nargs=3,
        default=(0.8, 0.1, 0.1),
        metavar=("TRAIN", "VAL", "TEST"),
    )
    args = parser.parse_args()

    samples = load_samples(Path(args.input))
    splits = split_by_repo(samples, ratios=tuple(args.ratios), seed=args.seed)
    manifest = dataset_manifest(splits)

    out_dir = Path(args.out_dir)
    for name, items in splits.items():
        dump_samples(out_dir / f"{name}.jsonl", items)

    manifest_path = Path(args.manifest)
    manifest_path.parent.mkdir(parents=True, exist_ok=True)
    manifest_path.write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )

    print(f"数据集版本：{manifest['version']}（共 {manifest['total']} 条）")
    for name, info in manifest["splits"].items():
        print(f"- {name}: {info['samples']} 条 / {len(info['repos'])} 个仓库")
    empty = [name for name, items in splits.items() if not items]
    if empty:
        print(f"[警告] 以下划分为空（仓库数不足，宁可留空也不跨仓泄漏）：{', '.join(empty)}")


if __name__ == "__main__":
    main()
