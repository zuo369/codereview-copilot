"""finding 级评测 CLI：对离线预测文件计算精确率 / 召回率 / F1。

用法（在 agent-service 目录下）：
    # 评测离线预测（每行 {"sample_id": ..., "findings": [...]}）
    python -m evaluation.evaluate --gold evaluation/datasets/splits/test.jsonl --pred preds.jsonl

    # 严格模式（要求 severity 一致）+ JSON 输出
    python -m evaluation.evaluate --gold ... --pred ... --strict --json

说明：SWE-bench Lite 为跨仓库主基准（需 docker harness，见 README 的评测协议），
本 CLI 负责 finding 级评审质量评测（评审 Agent 自研协议）。
"""

import argparse
import json
from pathlib import Path

from .dataset import GoldFinding, load_samples
from .metrics import MatchConfig, evaluate


def _load_predictions(path: Path) -> dict[str, list[GoldFinding]]:
    predictions: dict[str, list[GoldFinding]] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line.strip():
            continue
        payload = json.loads(line)
        predictions[payload["sample_id"]] = [
            GoldFinding.model_validate(item) for item in payload.get("findings", [])
        ]
    return predictions


def main() -> None:
    parser = argparse.ArgumentParser(description="finding 级评测（P/R/F1）")
    parser.add_argument("--gold", required=True, help="评测集 JSONL（ReviewSample，取 findings 作金标准）")
    parser.add_argument("--pred", required=True, help="预测 JSONL（sample_id + findings）")
    parser.add_argument("--line-tolerance", type=int, default=2, help="行号容差（默认 2）")
    parser.add_argument("--strict", action="store_true", help="严格模式：要求 severity 一致")
    parser.add_argument("--json", action="store_true", dest="as_json", help="输出 JSON 报告")
    args = parser.parse_args()

    samples = load_samples(Path(args.gold))
    golds = {sample.sample_id: sample.findings for sample in samples}
    predictions = _load_predictions(Path(args.pred))

    report = evaluate(
        predictions,
        golds,
        MatchConfig(line_tolerance=args.line_tolerance, match_severity=args.strict),
    )

    if args.as_json:
        print(report.model_dump_json(indent=2))
        return
    print(f"样本：{report.samples}（金标准 {report.gold_total} 条，预测 {report.pred_total} 条）")
    print(f"TP：{report.true_positive}")
    print(f"Precision：{report.precision:.4f}")
    print(f"Recall：{report.recall:.4f}")
    print(f"F1：{report.f1:.4f}")


if __name__ == "__main__":
    main()
