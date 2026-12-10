"""千帆平台客户端（文心为主选）：百度千帆 v2 聚合端点，OpenAI 兼容协议 + Bearer 鉴权。

端点与鉴权说明：
- 千帆 v2：POST {base_url}/chat/completions，Authorization: Bearer {ERNIE_API_KEY}
- 千帆平台同时提供文心（ernie-5.x）与聚合的第三方模型（deepseek-v4-pro 等），同一 API Key 调用；
- 默认 base_url 见 config.ernie_base_url（https://qianfan.baidubce.com/v2）。
"""

from ..config import settings
from .openai_compat import OpenAICompatibleClient


class ErnieClient(OpenAICompatibleClient):
    """千帆客户端：复用 OpenAI 兼容协议实现，仅绑定千帆默认端点与密钥。"""

    def __init__(self, model: str | None = None, **kwargs) -> None:
        kwargs.setdefault("base_url", settings.ernie_base_url)
        kwargs.setdefault("api_key", settings.ernie_api_key)
        super().__init__(model=model, **kwargs)
