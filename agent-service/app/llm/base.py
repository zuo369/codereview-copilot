"""模型调用抽象：所有模型客户端统一实现 chat 接口（C2-5 实现具体客户端）。"""

from abc import ABC, abstractmethod
from dataclasses import dataclass


class LLMError(Exception):
    """模型服务异常：code 对齐契约错误码 4xxx 段。

    4201 超时；4202 服务不可用/请求错误；4203 鉴权失败；4204 响应解析失败。
    """

    def __init__(self, code: int, message: str) -> None:
        super().__init__(message)
        self.code = code
        self.message = message


@dataclass(slots=True)
class LLMResponse:
    content: str
    prompt_tokens: int
    completion_tokens: int


class LLMClient(ABC):
    """模型客户端抽象基类。"""

    @abstractmethod
    async def chat(self, messages: list[dict], **opts) -> LLMResponse:
        """发送对话请求，返回统一响应。messages 采用 OpenAI 风格 [{role, content}]。"""
        raise NotImplementedError
