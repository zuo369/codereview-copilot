"""模型注册表：登记可用模型与能力，按任务类型选型。

M1 仅登记元数据并暴露 /internal/v1/models；真实客户端（ernie_client /
openai_compat）在 C2-5 实现，届时 get_client() 返回对应 LLMClient。
"""

from ..config import settings
from .base import LLMClient

_REGISTRY: dict[str, dict] = {
    "ernie-4.0": {"provider": "ernie", "capabilities": ["review", "reasoning"]},
    "ernie-speed": {"provider": "ernie", "capabilities": ["summarize"]},
    "ernie-tiny": {"provider": "ernie", "capabilities": ["summarize"]},
}


def list_models() -> list[dict]:
    """返回模型清单（含可用性：是否已配置 API Key）。"""
    available = bool(settings.ernie_api_key)
    return [{"id": model_id, **meta, "available": available} for model_id, meta in _REGISTRY.items()]


def get_client(model_id: str | None = None) -> LLMClient:
    """按模型标识返回客户端实例。C2-5 实现前调用将抛出 NotImplementedError。"""
    model_id = model_id or settings.model_default
    if model_id not in _REGISTRY:
        raise KeyError(f"未注册的模型：{model_id}")
    raise NotImplementedError("模型客户端将在 C2-5 实现（ernie_client / openai_compat）")
