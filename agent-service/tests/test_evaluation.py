"""C2-6 评测骨架测试：按仓库隔离划分、版本清单、finding 匹配与 P/R/F1。"""

import pytest

from evaluation.dataset import (
    GoldFinding,
    ReviewSample,
    dataset_manifest,
    dump_samples,
    load_samples,
    split_by_repo,
)
from evaluation.metrics import MatchConfig, evaluate, match_findings
from training.train_lora import _validate_config


def make_sample(sample_id: str, repo: str) -> ReviewSample:
    return ReviewSample(sample_id=sample_id, repo=repo, commit="abc123", file_path="f.py")


def make_dataset() -> list[ReviewSample]:
    """5 个仓库 × 4 条样本。"""
    return [make_sample(f"s{index}", f"org/repo{index % 5}") for index in range(20)]


def finding(path: str = "f.py", start: int = 10, end: int = 10, severity: str = "MAJOR") -> GoldFinding:
    return GoldFinding(filePath=path, startLine=start, endLine=end, severity=severity)


# ---------- 数据集划分 ----------


def test_split_isolates_repos_and_covers_all():
    samples = make_dataset()
    splits = split_by_repo(samples, seed=42)

    # 同一仓库不跨划分
    repos_per_split = [set(s.repo for s in items) for items in splits.values()]
    union = [repo for repos in repos_per_split for repo in repos]
    assert len(union) == len(set(union))

    # 并集完整、无重复样本
    all_ids = [s.sample_id for items in splits.values() for s in items]
    assert sorted(all_ids) == sorted(s.sample_id for s in samples)


def test_split_is_deterministic():
    def signature(splits):
        return {name: [s.sample_id for s in items] for name, items in splits.items()}

    assert signature(split_by_repo(make_dataset(), seed=7)) == signature(split_by_repo(make_dataset(), seed=7))


def test_split_single_repo_never_leaks():
    samples = [make_sample(f"s{i}", "org/only") for i in range(6)]
    splits = split_by_repo(samples)
    assert len(splits["train"]) == 6
    assert splits["val"] == [] and splits["test"] == []


def test_split_invalid_ratios():
    with pytest.raises(ValueError):
        split_by_repo(make_dataset(), ratios=(0.5, 0.2, 0.2))


def test_split_empty_raises():
    with pytest.raises(ValueError):
        split_by_repo([])


def test_manifest_fields_and_stability():
    splits = split_by_repo(make_dataset(), seed=42)
    manifest = dataset_manifest(splits)

    assert manifest["total"] == 20
    assert len(manifest["version"]) == 12
    assert set(manifest["splits"]) == {"train", "val", "test"}
    for info in manifest["splits"].values():
        assert len(info["sha256"]) == 64
    # 同划分 → 清单稳定（版本管理依赖此确定性）
    assert manifest == dataset_manifest(split_by_repo(make_dataset(), seed=42))


def test_jsonl_roundtrip(tmp_path):
    samples = [make_sample("s1", "org/r1"), make_sample("s2", "org/r2")]
    path = tmp_path / "samples.jsonl"
    dump_samples(path, samples)

    loaded = load_samples(path)
    assert [s.sample_id for s in loaded] == ["s1", "s2"]


# ---------- finding 匹配与指标 ----------


def test_match_exact():
    assert match_findings([finding()], [finding()]) == (1, 1, 1)


def test_match_different_file_no_match():
    tp, _, _ = match_findings([finding(path="a.py")], [finding(path="b.py")])
    assert tp == 0


def test_match_line_tolerance_boundary():
    assert match_findings([finding(start=13, end=13)], [finding(start=10, end=10)])[0] == 0  # 距离 3 超容差
    assert match_findings([finding(start=12, end=12)], [finding(start=10, end=10)])[0] == 1  # 距离 2 在容差内


def test_match_overlapping_ranges():
    tp, _, _ = match_findings([finding(start=9, end=11)], [finding(start=10, end=12)])
    assert tp == 1


def test_match_one_to_one_consumption():
    tp, _, _ = match_findings([finding(), finding()], [finding()])
    assert tp == 1  # 两条预测蹭同一条金标准，只算一次 TP


def test_match_strict_severity():
    config = MatchConfig(match_severity=True)
    assert match_findings([finding(severity="MINOR")], [finding(severity="MAJOR")], config)[0] == 0
    assert match_findings([finding()], [finding()], config)[0] == 1


def test_evaluate_report_metrics():
    golds = {"s1": [finding(), finding(start=20, end=20)]}
    predictions = {"s1": [finding()]}  # 命中 1，预测 1，金标准 2

    report = evaluate(predictions, golds)
    assert report.true_positive == 1
    assert report.precision == 1.0
    assert report.recall == 0.5
    assert abs(report.f1 - 2 / 3) < 1e-9


def test_evaluate_missing_prediction():
    report = evaluate({}, {"s1": [finding()]})
    assert (report.precision, report.recall, report.f1) == (0.0, 0.0, 0.0)


def test_gold_finding_accepts_contract_alias():
    item = GoldFinding.model_validate(
        {"filePath": "x.py", "startLine": 3, "endLine": 4, "severity": "MINOR", "agentSource": "review-agent"}
    )
    assert (item.file_path, item.start_line, item.end_line) == ("x.py", 3, 4)


# ---------- 训练配置校验 ----------


def test_train_config_validation():
    assert _validate_config({}) != []  # 空配置不通过
    valid = {
        "base_model": "Qwen/Qwen2.5-Coder-7B-Instruct",
        "lora": {"r": 8, "alpha": 16, "target_modules": ["q_proj"]},
        "training": {"output_dir": "training/outputs"},
    }
    assert _validate_config(valid) == []
