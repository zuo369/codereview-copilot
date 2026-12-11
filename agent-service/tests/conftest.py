"""测试全局夹具：默认禁止任何测试误发真实模型调用。"""

import pytest

from app.llm.base import LLMClient, LLMResponse


class OfflineLLM(LLMClient):
    """离线桩：未被显式注入 client 的 LLM 调用统一走这里（不发网络请求）。"""

    async def chat(self, messages: list[dict], **opts) -> LLMResponse:
        return LLMResponse(content="离线测试摘要", prompt_tokens=10, completion_tokens=5)


@pytest.fixture(autouse=True)
def offline_summary_client(monkeypatch):
    """总结 Agent 默认注入离线桩，防止测试误调真实模型（个别测试可自行覆盖）。"""
    monkeypatch.setattr("app.agents.summary_agent.get_client", lambda model_id=None: OfflineLLM())


@pytest.fixture(autouse=True)
def isolated_graph_cache(tmp_path, monkeypatch):
    """知识图谱磁盘缓存隔离到测试临时目录（每测试独立，避免污染用户目录）。"""
    from app.config import settings

    monkeypatch.setattr(settings, "graph_cache_dir", str(tmp_path / "graphs"))
