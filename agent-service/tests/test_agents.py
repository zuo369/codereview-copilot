"""C2-3 专职 Agent 与注册表测试：注册机制、仓库状态、Codediff、RAG 降级、总结压缩。"""

import pytest

from app.agents import create_agent, get_agent_class, list_agents
from app.agents.base import AgentContext
from app.agents.summary_agent import SummaryAgent
from app.llm.base import LLMClient, LLMError, LLMResponse
from app.schemas.review import ReviewCreateRequest

_DEMO_DIFF = """--- a/demo.py
+++ b/demo.py
@@ -1,3 +1,4 @@
 def add(a, b):
-    return a + b
+    return a + b
+
@@ -10,2 +11,3 @@
 def sub(a, b):
+    x = 1
-    return a - b
+    return a - b
"""


class StubLLM(LLMClient):
    """固定返回/抛错的假模型客户端，记录收到的对话。"""

    def __init__(self, content: str = "", error: Exception | None = None) -> None:
        self.content = content
        self.error = error
        self.received: list[list[dict]] = []

    async def chat(self, messages: list[dict], **opts) -> LLMResponse:
        self.received.append(list(messages))
        if self.error is not None:
            raise self.error
        return LLMResponse(content=self.content, prompt_tokens=80, completion_tokens=40)


def make_request() -> ReviewCreateRequest:
    return ReviewCreateRequest.model_validate(
        {
            "trigger": "file",
            "repository": {"id": 7, "branch": "feature/demo", "commit": "abc123def4567890"},
            "files": [
                {
                    "path": "demo.py",
                    "languageId": "python",
                    "content": "def add(a, b):\n    return a + b\n    pass\n",
                    "diff": _DEMO_DIFF,
                },
                {
                    "path": "util.py",
                    "languageId": "python",
                    "content": "x = 1\n",
                },
            ],
            "options": {},
        }
    )


# ---------- 注册机制 ----------


def test_registry_lists_all_five_agents():
    agents = {item["name"]: item for item in list_agents()}
    assert set(agents) == {"repo-status", "rag", "codediff", "summary", "review-agent"}
    for item in agents.values():
        assert item["description"]  # 每个 Agent 都有职责描述
        assert item["output_schema"]  # 每个 Agent 都声明输出 Schema


def test_registry_unknown_agent_raises():
    with pytest.raises(KeyError):
        get_agent_class("ghost-agent")


def test_create_agent_injects_custom_client():
    stub = StubLLM("摘要")
    agent = create_agent("summary", client=stub)
    assert isinstance(agent, SummaryAgent)
    assert agent.name == "summary"


def test_review_agent_metadata():
    cls = get_agent_class("review-agent")
    assert "search_code" in cls.tools


# ---------- 仓库状态 Agent ----------


async def test_repo_status_agent():
    agent = create_agent("repo-status")
    product = await agent.run(AgentContext(request=make_request()))

    assert product.agent == "repo-status"
    assert product.data["repository_id"] == 7
    assert product.data["file_count"] == 2
    assert "demo.py" in product.data["paths"]
    assert "feature/demo" in product.summary
    assert not product.degraded


# ---------- Codediff Agent ----------


async def test_codediff_agent_parses_hunks():
    agent = create_agent("codediff")
    product = await agent.run(AgentContext(request=make_request()))

    assert product.agent == "codediff"
    files = product.data["files"]
    assert len(files) == 1  # 仅 demo.py 带 diff
    demo = files[0]
    assert demo["hunks"] == 2
    assert demo["added_lines"] == 4
    assert demo["removed_lines"] == 2
    assert demo["new_line_ranges"] == [(1, 4), (11, 13)]
    assert product.data["total_added"] == 4
    assert product.data["total_removed"] == 2
    assert "+4/-2" in product.summary


async def test_codediff_agent_without_diff():
    request = ReviewCreateRequest.model_validate(
        {
            "trigger": "file",
            "repository": {"id": 7, "branch": "main", "commit": "abc123def4567890"},
            "files": [{"path": "util.py", "languageId": "python", "content": "x = 1\n"}],
            "options": {},
        }
    )
    agent = create_agent("codediff")
    product = await agent.run(AgentContext(request=request))

    assert product.data["files"] == []
    assert "未包含 diff" in product.summary


# ---------- RAG Agent（图谱检索，C2-4） ----------


async def test_rag_agent_graph_mode():
    agent = create_agent("rag")
    product = await agent.run(AgentContext(request=make_request()))

    assert product.agent == "rag"
    assert product.data["mode"] == "graph"  # demo.py 的 add 函数被解析，图谱可用
    assert not product.degraded
    assert "图谱检索" in product.summary


async def test_rag_agent_fallback_on_graph_error(monkeypatch):
    def boom(*args, **kwargs):
        raise RuntimeError("模拟图谱构建失败")

    monkeypatch.setattr("app.agents.rag_agent.build_graph", boom)
    agent = create_agent("rag")
    product = await agent.run(AgentContext(request=make_request()))

    assert product.agent == "rag"
    assert product.data["mode"] == "fallback"
    assert product.data["slices"] == []
    assert product.degraded  # 图谱不可用，按降级策略标记


# ---------- 总结 Agent ----------


async def test_summary_agent_llm_path():
    stub = StubLLM("本次变更修复了 add 函数实现并新增辅助变量。")
    agent = SummaryAgent(client=stub)
    product = await agent.run(AgentContext(request=make_request()))

    assert product.data["summary"] == "本次变更修复了 add 函数实现并新增辅助变量。"
    assert product.prompt_tokens == 80
    assert product.completion_tokens == 40
    assert not product.degraded
    user_message = stub.received[0][-1]["content"]
    assert "demo.py" in user_message  # 压缩提示词包含文件清单


async def test_summary_agent_uses_codediff_artifact():
    stub = StubLLM("摘要")
    agent = SummaryAgent(client=stub)
    ctx = AgentContext(
        request=make_request(),
        artifacts={
            "codediff": {
                "files": [{"path": "demo.py"}],
                "total_added": 4,
                "total_removed": 2,
            }
        },
    )
    await agent.run(ctx)

    assert "+4/-2" in stub.received[0][-1]["content"]  # 上游变更统计注入提示词


async def test_summary_agent_fallback_on_llm_error():
    stub = StubLLM(error=LLMError(4202, "模型服务暂不可用"))
    agent = SummaryAgent(client=stub)
    product = await agent.run(AgentContext(request=make_request()))

    assert product.degraded
    assert "本地规则摘要" in product.data["summary"]
    assert "2 个文件" in product.data["summary"]
