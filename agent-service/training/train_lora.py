"""PEFT/LoRA 微调入口骨架（C2-6）。

本期状态：骨架。默认干跑（--dry-run 语义）仅校验配置、数据集与依赖环境，
不初始化 CUDA、不下载模型；接入真实训练环境（GPU）后实现 run_training() 即可。

用法（在 agent-service 目录下）：
    # 干跑校验（默认）
    python -m training.train_lora --config training/lora_config.yaml

    # 真实训练（当前为占位，依赖缺失时报错退出）
    python -m training.train_lora --execute
"""

import argparse
import importlib.util
import sys
from pathlib import Path

import yaml

_REQUIRED_DEPS = ("torch", "transformers", "peft", "trl")


def _check_deps() -> dict[str, bool]:
    return {name: importlib.util.find_spec(name) is not None for name in _REQUIRED_DEPS}


def _validate_config(config: dict) -> list[str]:
    """校验必填字段，返回问题列表（空列表 = 通过）。"""
    problems: list[str] = []
    if not config.get("base_model"):
        problems.append("缺少 base_model（开源基座模型名）")

    lora = config.get("lora") or {}
    for key in ("r", "alpha", "target_modules"):
        if not lora.get(key):
            problems.append(f"缺少 lora.{key}")

    training = config.get("training") or {}
    if not training.get("output_dir"):
        problems.append("缺少 training.output_dir")
    return problems


def _dataset_stats(dataset_dir: Path, train_file: str, val_file: str) -> dict[str, int]:
    """统计划分样本数（行数）；文件缺失记 0。"""
    stats: dict[str, int] = {}
    for name, filename in (("train", train_file), ("val", val_file)):
        path = dataset_dir / filename
        if path.exists():
            stats[name] = sum(1 for line in path.read_text(encoding="utf-8").splitlines() if line.strip())
        else:
            stats[name] = 0
    return stats


def run_training(config: dict) -> None:
    """真实训练入口占位：接入 GPU 环境后实现（transformers + peft + trl）。"""
    raise NotImplementedError(
        "真实训练尚未接入：需 GPU 环境与 torch/transformers/peft/trl 依赖，见 training/README.md"
    )


def main() -> None:
    parser = argparse.ArgumentParser(description="LoRA 微调入口（默认干跑校验）")
    parser.add_argument("--config", default="training/lora_config.yaml", help="LoRA 配置文件路径")
    parser.add_argument("--execute", action="store_true", help="真实训练（当前为占位）")
    args = parser.parse_args()

    config_path = Path(args.config)
    if not config_path.exists():
        print(f"[错误] 配置文件不存在：{config_path}")
        sys.exit(1)
    config = yaml.safe_load(config_path.read_text(encoding="utf-8")) or {}

    problems = _validate_config(config)
    if problems:
        print("[错误] 配置校验未通过：")
        for problem in problems:
            print(f"  - {problem}")
        sys.exit(1)

    dataset = config.get("dataset") or {}
    dataset_dir = Path(dataset.get("dir", "evaluation/datasets/splits"))
    stats = _dataset_stats(dataset_dir, dataset.get("train_file", "train.jsonl"), dataset.get("val_file", "val.jsonl"))
    deps = _check_deps()

    print("== LoRA 微调干跑校验 ==")
    print(f"基座模型：{config['base_model']}")
    print(f"数据集目录：{dataset_dir}")
    print(f"  - train：{stats['train']} 条")
    print(f"  - val：{stats['val']} 条")
    for name, installed in deps.items():
        print(f"依赖 {name}：{'已安装' if installed else '未安装'}")

    if stats["train"] == 0:
        print("[警告] 训练集为空：先运行 evaluation/build_dataset.py 构建数据集")
    missing = [name for name, installed in deps.items() if not installed]
    if missing:
        print(f"[提示] 真实训练需安装：pip install {' '.join(missing)}（建议 GPU 环境单独安装）")

    if not args.execute:
        print("[干跑完成] 未执行真实训练；确认环境后使用 --execute")
        return

    if missing:
        print("[错误] 依赖缺失，无法开始真实训练")
        sys.exit(2)
    try:
        run_training(config)
    except NotImplementedError as exc:
        print(f"[未实现] {exc}")
        sys.exit(2)


if __name__ == "__main__":
    main()
