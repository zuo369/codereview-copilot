"""任务级用量聚合：累计 token 与费用，产出契约 Usage（供编排器写入 done 事件）。"""

from ..schemas.review import Usage
from . import registry
from .base import LLMResponse


class UsageTracker:
    """单个评审任务内的模型调用用量累计器。"""

    def __init__(self) -> None:
        self._prompt_tokens = 0
        self._completion_tokens = 0
        self._cost = 0.0

    def record(self, model_id: str, response: LLMResponse) -> None:
        """记录一次模型调用。"""
        self._prompt_tokens += response.prompt_tokens
        self._completion_tokens += response.completion_tokens
        self._cost += registry.estimate_cost(model_id, response.prompt_tokens, response.completion_tokens)

    def to_usage(self, duration_ms: int) -> Usage:
        """产出契约 Usage（cost 保留 6 位小数，单位元）。"""
        return Usage(
            prompt_tokens=self._prompt_tokens,
            completion_tokens=self._completion_tokens,
            cost=round(self._cost, 6),
            duration_ms=duration_ms,
        )
