"""模型注册表：模型元数据、按任务选型、客户端工厂、费用估算（C2-5）。

单价为配置值（元 / 千 tokens，输入, 输出），以千帆/DeepSeek 官网价为准，
价格调整时仅需修改本文件。
"""

from ..config import settings
from .base import LLMClient
from .ernie_client import ErnieClient
from .openai_compat import OpenAICompatibleClient

# 模型元数据：provider / 能力 / 单价（元 / 千 tokens：(输入, 输出)）
# 2026-12 经 /v2/models 实测可用；千帆平台模型 ID 为完整模型名（不再带 -8k 后缀）
_REGISTRY: dict[str, dict] = {
    "ernie-5.1": {"provider": "qianfan", "capabilities": ["review", "reasoning"], "pricing": (0.006, 0.022)},
    "ernie-5.5-flash-preview": {"provider": "qianfan", "capabilities": ["review", "summarize"], "pricing": (0.002, 0.008)},
    "ernie-light-dt-1.0": {"provider": "qianfan", "capabilities": ["summarize"], "pricing": (0.008, 0.028)},
    # 千帆平台上聚合的 DeepSeek（同一 API Key 可调；文心主线之外的备选）
    "deepseek-v4-pro": {"provider": "qianfan", "capabilities": ["review", "reasoning"], "pricing": (0.012, 0.024)},
}

# 客户端实例缓存：同一模型复用同一客户端
_clients: dict[str, LLMClient] = {}


def _provider_available(provider: str) -> bool:
    if provider == "qianfan":
        return bool(settings.ernie_api_key)
    if provider == "openai-compat":
        return bool(settings.openai_compat_base_url and settings.openai_compat_api_key)
    return False


def list_models() -> list[dict]:
    """返回模型清单（含 provider、能力与可用性）。"""
    return [
        {
            "id": model_id,
            "provider": meta["provider"],
            "capabilities": meta["capabilities"],
            "available": _provider_available(meta["provider"]),
        }
        for model_id, meta in _REGISTRY.items()
    ]


def select_model(task_type: str) -> str:
    """按任务类型选型：默认模型具备该能力则用之，否则取首个具备该能力的模型。"""
    default = settings.model_default
    if task_type in _REGISTRY.get(default, {}).get("capabilities", []):
        return default
    for model_id, meta in _REGISTRY.items():
        if task_type in meta["capabilities"]:
            return model_id
    return default


def get_client(model_id: str | None = None) -> LLMClient:
    """按模型标识返回客户端（带缓存）。未注册模型抛 KeyError。"""
    model_id = model_id or settings.model_default
    meta = _REGISTRY.get(model_id)
    if meta is None:
        raise KeyError(f"未注册的模型：{model_id}")

    client = _clients.get(model_id)
    if client is None:
        provider = meta["provider"]
        if provider == "qianfan":
            client = ErnieClient(model=model_id)
        elif provider == "openai-compat":
            client = OpenAICompatibleClient(
                base_url=settings.openai_compat_base_url,
                api_key=settings.openai_compat_api_key,
                model=model_id,
            )
        else:
            raise KeyError(f"未支持的模型提供方：{provider}")
        _clients[model_id] = client
    return client


def estimate_cost(model_id: str, prompt_tokens: int, completion_tokens: int) -> float:
    """按单价估算费用（元）。未注册模型按 0 计。"""
    meta = _REGISTRY.get(model_id)
    if meta is None:
        return 0.0
    input_price, output_price = meta["pricing"]
    return prompt_tokens / 1000 * input_price + completion_tokens / 1000 * output_price
