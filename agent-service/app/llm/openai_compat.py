"""OpenAI 兼容协议客户端（预留：DeepSeek 等），亦为文心千帆 v2 的基类。

调用规范（架构说明书 4.5.4）：
- 超时默认 60s；
- 重试：指数退避，最多 2 次（429 / 5xx / 网络超时重试；401/403/400 不重试）；
- 统一返回 token 用量，供计费估算与 usage 上报。
"""

import asyncio

import httpx

from ..config import settings
from .base import LLMClient, LLMError, LLMResponse


class _RetryableError(Exception):
    """内部标记：可重试的服务端/网络错误。"""

    def __init__(self, code: int, message: str) -> None:
        super().__init__(message)
        self.code = code
        self.message = message


class OpenAICompatibleClient(LLMClient):
    """OpenAI Chat Completions 兼容客户端（Bearer 鉴权）。"""

    def __init__(
        self,
        base_url: str,
        api_key: str,
        model: str | None = None,
        *,
        timeout: float | None = None,
        max_retries: int | None = None,
        backoff_base: float | None = None,
        client: httpx.AsyncClient | None = None,
    ) -> None:
        self._base_url = base_url.rstrip("/")
        self._api_key = api_key
        self._model = model or settings.model_default
        self._timeout = timeout if timeout is not None else settings.llm_timeout_seconds
        self._max_retries = max_retries if max_retries is not None else settings.llm_max_retries
        self._backoff_base = (
            backoff_base if backoff_base is not None else settings.llm_backoff_base_seconds
        )
        # 可注入外部 AsyncClient（测试注入 MockTransport；生产传 None 内部按请求创建）
        self._client = client

    async def chat(self, messages: list[dict], **opts) -> LLMResponse:
        if not self._api_key:
            raise LLMError(4203, "模型服务未配置 API Key")

        payload = {"model": opts.pop("model", None) or self._model, "messages": messages, **opts}
        url = f"{self._base_url}/chat/completions"
        headers = {"Authorization": f"Bearer {self._api_key}"}

        attempt = 0
        while True:
            try:
                return await self._post(url, headers, payload)
            except _RetryableError as exc:
                if attempt >= self._max_retries:
                    raise LLMError(exc.code, exc.message) from exc
                await asyncio.sleep(self._backoff_base * (2**attempt))
                attempt += 1

    async def _post(self, url: str, headers: dict, payload: dict) -> LLMResponse:
        try:
            if self._client is not None:
                response = await self._client.post(
                    url, json=payload, headers=headers, timeout=self._timeout
                )
            else:
                async with httpx.AsyncClient(timeout=self._timeout) as client:
                    response = await client.post(url, json=payload, headers=headers)
        except httpx.TimeoutException as exc:
            raise _RetryableError(4201, f"模型服务超时（{self._timeout:g}s）") from exc
        except httpx.HTTPError as exc:
            raise _RetryableError(4202, f"模型服务网络错误：{exc}") from exc

        if response.status_code in (401, 403):
            raise LLMError(4203, f"模型服务鉴权失败（HTTP {response.status_code}），请检查 API Key")
        if response.status_code == 429 or response.status_code >= 500:
            raise _RetryableError(4202, f"模型服务暂不可用（HTTP {response.status_code}）")
        if response.status_code >= 400:
            raise LLMError(4202, f"模型服务请求错误（HTTP {response.status_code}）：{response.text[:200]}")

        try:
            data = response.json()
            content = data["choices"][0]["message"]["content"]
        except (KeyError, IndexError, ValueError) as exc:
            raise LLMError(4204, "模型服务响应解析失败：缺少 choices[0].message.content") from exc

        usage = data.get("usage") or {}
        return LLMResponse(
            content=content or "",
            prompt_tokens=int(usage.get("prompt_tokens") or 0),
            completion_tokens=int(usage.get("completion_tokens") or 0),
        )
