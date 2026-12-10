"""模型调用抽象：所有模型客户端统一实现 chat 接口（C2-5 实现具体客户端）。"""

from abc import ABC, abstractmethod
from dataclasses import dataclass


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
