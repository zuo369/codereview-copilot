"""评测指标：finding 级匹配与精确率/召回率/F1。

评审质量评测协议（自研，与 SWE-bench Lite 主基准互补）：
- 预测 finding 与金标准 finding 属于同一文件，且新文件侧行区间在容差扩充后
  存在交集，视为匹配（一对一消费，避免多条预测蹭同一条金标准）；
- 行号容差吸收模型定位偏差；严格模式可要求 severity 一致。
"""

from pydantic import BaseModel

from .dataset import GoldFinding


class MatchConfig(BaseModel):
    line_tolerance: int = 2  # 行号容差（上下扩展行数）
    match_severity: bool = False  # 严格模式：要求严重度一致


class EvalReport(BaseModel):
    samples: int = 0
    gold_total: int = 0
    pred_total: int = 0
    true_positive: int = 0
    precision: float = 0.0
    recall: float = 0.0
    f1: float = 0.0


def _overlaps(
    pred_start: int, pred_end: int,
    gold_start: int, gold_end: int,
    tolerance: int,
) -> bool:
    """行区间在容差扩充后是否有交集。"""
    return pred_start - tolerance <= gold_end and gold_start - tolerance <= pred_end


def match_findings(
    preds: list[GoldFinding],
    golds: list[GoldFinding],
    config: MatchConfig | None = None,
) -> tuple[int, int, int]:
    """对单样本做一对一匹配，返回 (true_positive, pred_total, gold_total)。"""
    config = config or MatchConfig()
    remaining = list(golds)
    true_positive = 0
    for pred in preds:
        for index, gold in enumerate(remaining):
            if pred.file_path != gold.file_path:
                continue
            if config.match_severity and pred.severity != gold.severity:
                continue
            if _overlaps(pred.start_line, pred.end_line, gold.start_line, gold.end_line, config.line_tolerance):
                true_positive += 1
                remaining.pop(index)
                break
    return true_positive, len(preds), len(golds)


def evaluate(
    predictions: dict[str, list[GoldFinding]],
    golds: dict[str, list[GoldFinding]],
    config: MatchConfig | None = None,
) -> EvalReport:
    """汇总多样本评测：预测与金标准按 sample_id 对齐，缺失预测按空列表处理。"""
    report = EvalReport(samples=len(golds))
    for sample_id, gold_items in golds.items():
        pred_items = predictions.get(sample_id, [])
        tp, pred_total, gold_total = match_findings(pred_items, gold_items, config)
        report.true_positive += tp
        report.pred_total += pred_total
        report.gold_total += gold_total

    report.precision = report.true_positive / report.pred_total if report.pred_total else 0.0
    report.recall = report.true_positive / report.gold_total if report.gold_total else 0.0
    if report.precision + report.recall > 0:
        report.f1 = 2 * report.precision * report.recall / (report.precision + report.recall)
    return report
