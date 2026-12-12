"""C2-2 编排器测试：上下文构建、工具、ReAct 循环、双引擎流水线。

用 ScriptedLLM 脚本化模型输出，不依赖真实 API。
"""

import json

import asyncio

import pytest

from app.agents.base import AgentContext
from app.agents.review_agent import ReviewAgent
from app.config import settings
from app.llm.base import LLMClient, LLMError, LLMResponse
from app.orchestrator import pipeline as pipeline_module
from app.orchestrator.context import MAX_FILE_CHARS, build_review_messages
from app.orchestrator.events import EventType
from app.orchestrator.pipeline import run_review_pipeline
from app.orchestrator.react import run_react_loop
from app.orchestrator.task_manager import AgentTask
from app.orchestrator.tools import build_review_tools
from app.schemas.review import ReviewCreateRequest


class ScriptedLLM(LLMClient):
    """按脚本顺序返回输出的假模型客户端；记录收到的对话以断言 Observation 注入。"""

    def __init__(self, outputs: list[dict | str]) -> None:
        self._outputs = list(outputs)
        self.received: list[list[dict]] = []

    async def chat(self, messages: list[dict], **opts) -> LLMResponse:
        self.received.append(list(messages))
        if not self._outputs:
            raise AssertionError("模型调用次数超出脚本")
        item = self._outputs.pop(0)
        content = item if isinstance(item, str) else json.dumps(item, ensure_ascii=False)
        return LLMResponse(content=content, prompt_tokens=100, completion_tokens=50)


def make_request() -> ReviewCreateRequest:
    return ReviewCreateRequest.model_validate(
        {
            "trigger": "selection",
            "repository": {"id": 1, "branch": "main", "commit": "abc123def456"},
            "files": [
                {
                    "path": "src/app.py",
                    "languageId": "python",
                    "content": "def add(a, b):\n    return a - b\n",
                }
            ],
            "options": {},
        }
    )


FINAL_STEP = {
    "thought": "分析完成",
    "final": {
        "summary": "发现 1 个问题",
        "findings": [
            {
                "file_path": "src/app.py",
                "start_line": 2,
                "end_line": 2,
                "severity": "MAJOR",
                "category": "BUG",
                "title": "减法实现错误",
                "message": "add 函数应执行加法，当前为减法。",
                "suggestion": "return a + b",
            }
        ],
    },
}


def stage_names(task: AgentTask) -> list[str]:
    return [e.data["stage"] for e in task.events if e.type is EventType.STAGE]


# ---------- 上下文构建 ----------


def test_context_build_contains_file_and_isolation():
    messages, build_info = build_review_messages(make_request())
    assert messages[0]["role"] == "system"
    assert "search_code" in messages[0]["content"]
    assert "<代码上下文>" in messages[1]["content"]
    assert "src/app.py" in messages[1]["content"]
    assert "return a - b" in messages[1]["content"]
    assert "【上下文摘要】" not in messages[1]["content"]
    assert build_info == {"files": 1, "chars": build_info["chars"], "truncated": False,
                          "rag_slices": 0}


def test_context_includes_summary_artifact():
    artifacts = {"summary": {"summary": "本次变更修复加法实现并调整缩进。"}}
    messages, _build_info = build_review_messages(make_request(), artifacts)
    assert "【上下文摘要】本次变更修复加法实现并调整缩进。" in messages[1]["content"]


def test_context_truncates_large_file():
    request = make_request()
    request.files[0].content = "x = 1\n" * (MAX_FILE_CHARS // 6 + 1000)
    messages, build_info = build_review_messages(request)
    assert build_info["truncated"] is True
    assert "已截断" in messages[1]["content"]


# ---------- 工具 ----------


async def test_search_code_hit_and_miss():
    tools = build_review_tools(make_request())
    tool = tools["search_code"]
    hit = await tool.run({"pattern": "return"})
    assert "src/app.py:2" in hit
    miss = await tool.run({"pattern": "不存在的模式xyz"})
    assert miss == "未找到匹配内容"
    empty = await tool.run({"pattern": ""})
    assert "错误" in empty


# ---------- ReAct 循环 ----------


async def test_react_action_then_final():
    scripted = ScriptedLLM(
        [
            {"thought": "先检索 return 语句", "action": {"tool": "search_code", "input": {"pattern": "return"}}},
            FINAL_STEP,
        ]
    )
    tools = build_review_tools(make_request())
    messages, _ = build_review_messages(make_request())

    outcome = await run_react_loop(scripted, messages, tools, max_steps=3)

    assert outcome.final is not None
    assert outcome.steps == 2
    assert (outcome.prompt_tokens, outcome.completion_tokens) == (200, 100)
    # 第二步的对话里应包含 Observation
    assert any("Observation" in m["content"] for m in scripted.received[1] if m["role"] == "user")


async def test_react_invalid_output_degraded():
    # 两次非法输出：chat_structured 修复重试一次后仍失败 → 降级
    scripted = ScriptedLLM(["这不是 JSON", "还不是 JSON"])
    messages, _ = build_review_messages(make_request())

    outcome = await run_react_loop(scripted, messages, {})

    assert outcome.final is None
    assert outcome.degraded is True


async def test_react_force_final_after_max_steps():
    # 持续调用工具不收敛：步数用尽后强制收敛仍失败 → 降级
    action_step = {"thought": "继续检索", "action": {"tool": "search_code", "input": {"pattern": "a"}}}
    scripted = ScriptedLLM([action_step] * 6)  # max_steps=1：首次 + 强制 final 各 1 次，留余量给修复
    messages, _ = build_review_messages(make_request())
    tools = build_review_tools(make_request())

    outcome = await run_react_loop(scripted, messages, tools, max_steps=1)

    assert outcome.degraded is True
    # 强制收敛提示词已注入
    assert any("步数已用尽" in m["content"] for m in scripted.received[-1])


# ---------- 防幻觉约束 ----------


async def test_review_agent_sanitize_hallucination():
    final = {
        "thought": "结论",
        "final": {
            "summary": "两个问题",
            "findings": [
                {
                    "file_path": "src/app.py",
                    "start_line": 999,
                    "end_line": 1200,
                    "severity": "MINOR",
                    "category": "STYLE",
                    "title": "超界行号",
                    "message": "行号被 clamp",
                    "suggestion": "",
                },
                {
                    "file_path": "ghost/file.py",
                    "start_line": 1,
                    "end_line": 1,
                    "severity": "INFO",
                    "category": "STYLE",
                    "title": "幻觉文件",
                    "message": "应被丢弃",
                    "suggestion": "",
                },
            ],
        },
    }
    agent = ReviewAgent(client=ScriptedLLM([final]))
    result = await agent.run(AgentContext(request=make_request()))

    findings = result.data["findings"]
    assert len(findings) == 1  # 幻觉文件被丢弃
    finding = findings[0]
    assert finding.start_line == 2 and finding.end_line == 2  # clamp 到文件行数（2 行）
    assert finding.agent_source == "review-agent"


# ---------- 双引擎流水线 ----------


async def test_pipeline_real_engine(monkeypatch):
    monkeypatch.setattr(settings, "review_engine", "real")
    scripted = ScriptedLLM([FINAL_STEP])
    monkeypatch.setattr("app.agents.review_agent.get_client", lambda model_id=None: scripted)

    task = AgentTask("t-real", make_request())
    await run_review_pipeline(task)

    assert stage_names(task) == [
        "QUEUED",
        "CONTEXT_BUILD",  # 仓库状态 Agent
        "CONTEXT_BUILD",  # Codediff Agent
        "RAG_RETRIEVE",  # RAG 降级
        "AGENT_REASONING",  # 总结 Agent
        "AGENT_REASONING",  # 评审 Agent 第 1 步
        "REVIEW_GENERATE",
    ]
    findings = [e for e in task.events if e.type is EventType.FINDING]
    assert len(findings) == 1
    assert findings[0].data["filePath"] == "src/app.py"

    # 总结 Agent 的摘要应注入评审提示词
    assert "离线测试摘要" in scripted.received[0][1]["content"]

    assert task.events[-1].type is EventType.DONE
    assert task.result is not None
    assert task.result.usage is not None
    assert task.result.usage.prompt_tokens == 110  # 评审 100 + 总结 10
    assert task.result.usage.completion_tokens == 55  # 评审 50 + 总结 5
    assert task.result.usage.cost > 0  # 真实计费估算（两模型分别计费后汇总）


async def test_pipeline_real_degraded_still_done(monkeypatch):
    monkeypatch.setattr(settings, "review_engine", "real")
    scripted = ScriptedLLM(["非法输出", "仍非法"])
    monkeypatch.setattr("app.agents.review_agent.get_client", lambda model_id=None: scripted)

    task = AgentTask("t-degraded", make_request())
    await run_review_pipeline(task)

    assert task.events[-1].type is EventType.DONE
    assert task.result is not None
    assert task.result.findings == []
    assert "未收敛" in task.result.summary


async def test_pipeline_mock_engine(monkeypatch):
    monkeypatch.setattr(settings, "review_engine", "mock")
    monkeypatch.setattr(settings, "mock_stage_delay_ms", 1)

    task = AgentTask("t-mock", make_request())
    await run_review_pipeline(task)

    assert len(stage_names(task)) == 5
    findings = [e for e in task.events if e.type is EventType.FINDING]
    assert len(findings) == 2
    assert task.events[-1].type is EventType.DONE


async def test_pipeline_error_to_error_event(monkeypatch):
    monkeypatch.setattr(settings, "review_engine", "real")

    def boom(model_id=None):
        raise RuntimeError("模型服务不可用")

    monkeypatch.setattr("app.agents.review_agent.get_client", boom)

    task = AgentTask("t-error", make_request())
    await run_review_pipeline(task)

    last = task.events[-1]
    assert last.type is EventType.ERROR
    assert last.data["code"] == 5001


# ---------- 第二轮：并发控制与错误码 ----------


class ConcurrencyProbeLLM(LLMClient):
    """并发探针：记录同时活跃的模型调用峰值。"""

    active = 0
    peak = 0

    def __init__(self, outputs: list[dict]) -> None:
        self._outputs = list(outputs)

    async def chat(self, messages: list[dict], **opts) -> LLMResponse:
        cls = type(self)
        cls.active += 1
        cls.peak = max(cls.peak, cls.active)
        try:
            await asyncio.sleep(0.05)  # 拉长调用窗口，让并发任务有机会重叠
            item = self._outputs.pop(0)
            return LLMResponse(
                content=json.dumps(item, ensure_ascii=False),
                prompt_tokens=100,
                completion_tokens=50,
            )
        finally:
            cls.active -= 1


async def test_pipeline_concurrency_limit(monkeypatch):
    monkeypatch.setattr(settings, "review_engine", "real")
    monkeypatch.setattr(settings, "max_concurrent_reviews", 1)
    ConcurrencyProbeLLM.active = 0
    ConcurrencyProbeLLM.peak = 0
    probe = ConcurrencyProbeLLM([FINAL_STEP, FINAL_STEP])
    monkeypatch.setattr("app.agents.review_agent.get_client", lambda model_id=None: probe)

    first = AgentTask("c1", make_request())
    second = AgentTask("c2", make_request())
    await asyncio.gather(run_review_pipeline(first), run_review_pipeline(second))

    assert probe.peak == 1  # 并发上限 1 生效，两次调用不重叠
    assert first.result is not None and second.result is not None


async def test_pipeline_llm_error_code_preserved(monkeypatch):
    """模型服务错误（4xxx）应保留原错误码，而非笼统 5001。"""
    monkeypatch.setattr(settings, "review_engine", "real")

    class FailingLLM(LLMClient):
        async def chat(self, messages: list[dict], **opts) -> LLMResponse:
            raise LLMError(4202, "模型服务暂不可用（HTTP 429）")

    monkeypatch.setattr("app.agents.review_agent.get_client", lambda model_id=None: FailingLLM())

    task = AgentTask("t-llm-error", make_request())
    await run_review_pipeline(task)

    last = task.events[-1]
    assert last.type is EventType.ERROR
    assert last.data["code"] == 4202
    assert "429" in last.data["message"]
