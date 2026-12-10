"""契约校验脚本（本地与 CI 共用）。

用法：
    pip install jsonschema
    python shared/contracts/validate_contracts.py

校验内容：
1. shared/contracts 下所有 JSON 文件语法合法；
2. examples/ 下的示例报文符合 review.schema.json 对应定义。
"""

import json
import sys
from pathlib import Path

CONTRACTS_DIR = Path(__file__).parent
EXAMPLES_DIR = CONTRACTS_DIR / "examples"

# 示例文件 -> schema 定义的映射
EXAMPLE_CHECKS = {
    "review-create-request.json": "ReviewCreateRequest",
    "finding-example.json": "Finding",
}


def load_json(path: Path) -> dict:
    with path.open(encoding="utf-8") as f:
        return json.load(f)


def main() -> int:
    errors: list[str] = []

    # 1. JSON 语法校验
    for p in CONTRACTS_DIR.rglob("*.json"):
        try:
            load_json(p)
            print(f"[OK] JSON 语法: {p.relative_to(CONTRACTS_DIR.parent.parent)}")
        except json.JSONDecodeError as e:
            errors.append(f"JSON 语法错误: {p}: {e}")

    # 2. 示例报文与 schema 校验
    try:
        import jsonschema
    except ImportError:
        print("[SKIP] 未安装 jsonschema（pip install jsonschema），跳过示例校验")
        return 0 if not errors else 1

    schema = load_json(CONTRACTS_DIR / "review.schema.json")
    for example_name, definition in EXAMPLE_CHECKS.items():
        example_path = EXAMPLES_DIR / example_name
        if not example_path.exists():
            errors.append(f"缺少示例文件: {example_name}")
            continue
        try:
            jsonschema.validate(
                instance=load_json(example_path),
                schema={"$ref": f"#/definitions/{definition}", **{
                    "definitions": schema["definitions"]
                }},
            )
            print(f"[OK] 契约校验: {example_name} -> {definition}")
        except jsonschema.ValidationError as e:
            errors.append(f"契约校验失败: {example_name} ({definition}): {e.message}")

    if errors:
        print("\n===== 契约校验未通过 =====")
        for err in errors:
            print("[ERR]", err)
        return 1

    print("\n全部契约校验通过。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
