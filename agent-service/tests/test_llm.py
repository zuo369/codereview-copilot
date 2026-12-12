"""C2-5 模型适配层测试：兼容客户端、文心客户端、注册表、用量聚合、结构化输出。

无真实 API Key，全部通过 httpx.MockTransport 模拟服务端行为。
"""

import httpx
import pytest
from pydantic import BaseModel

from app.config import settings
from app.llm import registry
from app.llm.base import LLMError, LLMResponse
from app.llm.ernie_client import ErnieClient
from app.llm.openai_compat import OpenAICompatibleClient
from app.llm.structured import chat_structured, extract_json
from app.llm.usage_tracker import UsageTracker

_OK_BODY = {
    "choices": [{"message": {"content": "hello"}}],
    "usage": {"prompt_tokens": 120, "completion_tokens": 30},
}


def make_client(handler, **kwargs) -> OpenAICompatibleClient:
    """构造注入 MockTransport 的兼容客户端（关闭退避延迟）。"""
    kwargs.setdefault("max_retries", 0)
    return OpenAICompatibleClient(
        base_url="https://llm.example.com/v2",
        api_key="test-key",
        client=httpx.AsyncClient(transport=httpx.MockTransport(handler)),
        backoff_base=0,
        **kwargs,
    )


# ---------- OpenAI 兼容客户端 ----------


async def test_chat_ok():
    requests = []

    def handler(request: httpx.Request) -> httpx.Response:
        requests.append(request)
        return httpx.Response(200, json=_OK_BODY)

    client = make_client(handler)
    response = await client.chat([{"role": "user", "content": "hi"}])

    assert response.content == "hello"
    assert response.prompt_tokens == 120
    assert response.completion_tokens == 30
    assert str(requests[0].url) == "https://llm.example.com/v2/chat/completions"
    assert requests[0].headers["Authorization"] == "Bearer test-key"


async def test_retry_on_500_then_success():
    calls = {"n": 0}

    def handler(request: httpx.Request) -> httpx.Response:
        calls["n"] += 1
        if calls["n"] == 1:
            return httpx.Response(500)
        return httpx.Response(200, json=_OK_BODY)

    client = make_client(handler, max_retries=1)
    response = await client.chat([{"role": "user", "content": "hi"}])

    assert response.content == "hello"
    assert calls["n"] == 2


async def test_auth_error_no_retry():
    calls = {"n": 0}

    def handler(request: httpx.Request) -> httpx.Response:
        calls["n"] += 1
        return httpx.Response(401)

    client = make_client(handler, max_retries=2)
    with pytest.raises(LLMError) as excinfo:
        await client.chat([{"role": "user", "content": "hi"}])

    assert excinfo.value.code == 4203
    assert calls["n"] == 1  # 鉴权错误不重试


async def test_exhausted_retries():
    calls = {"n": 0}

    def handler(request: httpx.Request) -> httpx.Response:
        calls["n"] += 1
        return httpx.Response(503)

    client = make_client(handler, max_retries=2)
    with pytest.raises(LLMError) as excinfo:
        await client.chat([{"role": "user", "content": "hi"}])

    assert excinfo.value.code == 4202
    assert calls["n"] == 3  # 首次 + 2 次重试


async def test_timeout_retry_then_error():
    calls = {"n": 0}

    def handler(request: httpx.Request) -> httpx.Response:
        calls["n"] += 1
        raise httpx.ReadTimeout("timeout", request=request)

    client = make_client(handler, max_retries=1)
    with pytest.raises(LLMError) as excinfo:
        await client.chat([{"role": "user", "content": "hi"}])

    assert excinfo.value.code == 4201
    assert calls["n"] == 2


async def test_missing_api_key():
    client = OpenAICompatibleClient(base_url="https://x.example.com", api_key="")
    with pytest.raises(LLMError) as excinfo:
        await client.chat([{"role": "user", "content": "hi"}])
    assert excinfo.value.code == 4203


async def test_bad_response_shape():
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(200, json={"error": "oops"})

    client = make_client(handler)
    with pytest.raises(LLMError) as excinfo:
        await client.chat([{"role": "user", "content": "hi"}])
    assert excinfo.value.code == 4204


async def test_ernie_client_defaults():
    captured = {}

    def handler(request: httpx.Request) -> httpx.Response:
        captured["url"] = str(request.url)
        captured["auth"] = request.headers["Authorization"]
        return httpx.Response(200, json=_OK_BODY)

    client = ErnieClient(
        client=httpx.AsyncClient(transport=httpx.MockTransport(handler)),
        api_key="ernie-key",
    )
    await client.chat([{"role": "user", "content": "hi"}])

    assert captured["url"].startswith(settings.ernie_base_url)
    assert captured["url"].endswith("/chat/completions")
    assert captured["auth"] == "Bearer ernie-key"


# ---------- 注册表与费用估算 ----------


def test_registry_list_and_select():
    ids = [item["id"] for item in registry.list_models()]
    assert "ernie-5.1" in ids
    assert "deepseek-v4-pro" in ids
    # 默认模型具备 review 能力
    assert registry.select_model("review") == settings.model_default
    # summarize 能力选择轻量模型（ernie-5.1 不具备 summarize）
    assert registry.select_model("summarize") == "ernie-5.5-flash-preview"


def test_registry_get_client_cached_and_unknown():
    first = registry.get_client("ernie-5.1")
    second = registry.get_client("ernie-5.1")
    assert first is second
    assert isinstance(first, ErnieClient)
    with pytest.raises(KeyError):
        registry.get_client("gpt-unknown")


def test_estimate_cost():
    # ernie-5.1：输入 0.006 元/千 tokens，输出 0.022 元/千 tokens
    assert registry.estimate_cost("ernie-5.1", 1000, 1000) == pytest.approx(0.028)
    assert registry.estimate_cost("unknown-model", 100, 100) == 0.0


def test_usage_tracker_aggregates():
    tracker = UsageTracker()
    tracker.record("ernie-5.1", LLMResponse(content="a", prompt_tokens=1000, completion_tokens=500))
    tracker.record("ernie-5.1", LLMResponse(content="b", prompt_tokens=1000, completion_tokens=500))

    usage = tracker.to_usage(duration_ms=1403)
    assert usage.prompt_tokens == 2000
    assert usage.completion_tokens == 1000
    # 2 * 0.006 + 1 * 0.022 = 0.034
    assert usage.cost == pytest.approx(0.034)
    assert usage.duration_ms == 1403


# ---------- 统一输出约束 ----------


class FindingList(BaseModel):
    findings: list[dict]


def test_extract_json_from_fence():
    text = '分析结果如下：\n```json\n{"findings": []}\n```\n以上。'
    assert extract_json(text) == {"findings": []}


def test_extract_json_braces_fallback():
    text = '好的，结果：{"findings": []} 请查收。'
    assert extract_json(text) == {"findings": []}


def test_extract_json_not_found():
    with pytest.raises(ValueError):
        extract_json("这里没有任何 JSON 内容")


async def test_chat_structured_ok():
    def handler(request: httpx.Request) -> httpx.Response:
        content = '```json\n{"findings": [{"title": "t"}]}\n```'
        return httpx.Response(
            200,
            json={
                "choices": [{"message": {"content": content}}],
                "usage": {"prompt_tokens": 10, "completion_tokens": 5},
            },
        )

    client = make_client(handler)
    result = await chat_structured(
        client, [{"role": "user", "content": "review"}], FindingList
    )

    assert not result.degraded
    assert result.data is not None
    assert result.data.findings == [{"title": "t"}]
    assert (result.prompt_tokens, result.completion_tokens) == (10, 5)


async def test_chat_structured_repair_then_fail():
    calls = {"n": 0}

    def handler(request: httpx.Request) -> httpx.Response:
        calls["n"] += 1
        return httpx.Response(
            200,
            json={
                "choices": [{"message": {"content": "这不是 JSON"}}],
                "usage": {"prompt_tokens": 10, "completion_tokens": 5},
            },
        )

    client = make_client(handler)
    result = await chat_structured(
        client, [{"role": "user", "content": "review"}], FindingList
    )

    assert result.degraded
    assert result.raw_text == "这不是 JSON"
    assert calls["n"] == 2  # 首次 + 1 次修复重试
    assert result.prompt_tokens == 20  # 两次调用均计费


async def test_chat_structured_repair_success():
    calls = {"n": 0}

    def handler(request: httpx.Request) -> httpx.Response:
        calls["n"] += 1
        content = "非 JSON 输出" if calls["n"] == 1 else '{"findings": []}'
        return httpx.Response(
            200,
            json={
                "choices": [{"message": {"content": content}}],
                "usage": {"prompt_tokens": 10, "completion_tokens": 5},
            },
        )

    client = make_client(handler)
    result = await chat_structured(
        client, [{"role": "user", "content": "review"}], FindingList
    )

    assert not result.degraded
    assert calls["n"] == 2
