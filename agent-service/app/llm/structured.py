"""统一输出约束：把模型输出解析为 Pydantic 模型（架构说明书 4.5.4）。

策略：请求 → 提取 JSON（容忍 Markdown 围栏）→ Pydantic 校验；
校验失败时携带错误信息重试（默认 1 次），仍失败则返回 None + 原始文本（调用方降级处理）。
未通过校验/降级时调用方应从 prompt_tokens 计费（费用已发生）。
"""

import json
import re
from dataclasses import dataclass
from typing import Any

from pydantic import BaseModel, ValidationError

from .base import LLMClient

_JSON_FENCE = re.compile(r"```(?:json)?\s*(?P<body>.*?)```", re.S)


def extract_json(text: str) -> Any:
    """从模型输出中提取 JSON 值：优先取 Markdown 围栏块，其次取首尾大括号/方括号区间。

    @throws ValueError 无法提取或解析 JSON
    """
    fence = _JSON_FENCE.search(text)
    candidate = fence.group("body").strip() if fence else text.strip()

    try:
        return json.loads(candidate)
    except json.JSONDecodeError:
        pass

    # 兜底：截取首个 { 或 [ 到最后一个 } 或 ] 之间的内容
    start = min(
        (pos for pos in (candidate.find("{"), candidate.find("[")) if pos != -1),
        default=-1,
    )
    end = max(candidate.rfind("}"), candidate.rfind("]"))
    if start != -1 and end > start:
        try:
            return json.loads(candidate[start : end + 1])
        except json.JSONDecodeError as exc:
            raise ValueError(f"JSON 解析失败：{exc}") from exc
    raise ValueError("输出中未找到 JSON 内容")


@dataclass(slots=True)
class StructuredResult:
    """结构化输出结果：data 为 None 表示校验失败已降级，消费方改用 raw_text。"""

    data: BaseModel | None
    raw_text: str
    prompt_tokens: int
    completion_tokens: int

    @property
    def degraded(self) -> bool:
        return self.data is None


async def chat_structured(
    client: LLMClient,
    messages: list[dict],
    schema: type[BaseModel],
    *,
    max_repair: int = 1,
    **opts,
) -> StructuredResult:
    """请求模型并把输出解析为 schema；失败自动修复重试 max_repair 次，最终降级。

    @return StructuredResult（含最后一次调用的 token 用量，供 UsageTracker 计费）
    """
    conversation = list(messages)
    prompt_tokens = 0
    completion_tokens = 0
    last_text = ""

    for round_index in range(max_repair + 1):
        response = await client.chat(conversation, **opts)
        prompt_tokens += response.prompt_tokens
        completion_tokens += response.completion_tokens
        last_text = response.content

        try:
            payload = extract_json(last_text)
            return StructuredResult(
                data=schema.model_validate(payload),
                raw_text=last_text,
                prompt_tokens=prompt_tokens,
                completion_tokens=completion_tokens,
            )
        except (ValueError, ValidationError) as exc:
            if round_index >= max_repair:
                break
            conversation = conversation + [
                {"role": "assistant", "content": last_text},
                {
                    "role": "user",
                    "content": f"上一次输出无法通过 JSON 校验（{exc}）。请只输出符合目标结构的 JSON，不要包含其他任何内容。",
                },
            ]

    return StructuredResult(
        data=None,
        raw_text=last_text,
        prompt_tokens=prompt_tokens,
        completion_tokens=completion_tokens,
    )
