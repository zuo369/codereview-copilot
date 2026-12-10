"""ReAct + CoT 循环引擎：结构化的"推理—行动—观察"闭环（说明书 4.5.2）。

协议：每步模型只输出一个 JSON（thought / action / final 三选一），
用 chat_structured 校验，避免推理模型纯文本 ReAct 格式漂移问题。
"""

from dataclasses import dataclass, field
from typing import Awaitable, Callable

from pydantic import BaseModel, Field

from ..config import settings
from ..llm.base import LLMClient
from ..llm.structured import chat_structured
from ..schemas.review import Category, Severity
from .tools import ToolSpec

_MAX_OBSERVATION_CHARS = 2000


class ToolCall(BaseModel):
    tool: str
    input: dict = Field(default_factory=dict)


class ModelFinding(BaseModel):
    """模型输出的 finding（字段与契约对齐，agent_source 由服务侧填充）。"""

    file_path: str
    start_line: int = 1
    end_line: int = 1
    severity: Severity
    category: Category
    title: str
    message: str
    suggestion: str = ""


class ReviewOutput(BaseModel):
    summary: str = ""
    findings: list[ModelFinding] = Field(default_factory=list)


class ReActStep(BaseModel):
    thought: str = ""
    action: ToolCall | None = None
    final: ReviewOutput | None = None


@dataclass(slots=True)
class ReActOutcome:
    """循环结果：final 为 None 表示模型未能收敛（降级）。"""

    final: ReviewOutput | None
    steps: int
    prompt_tokens: int = 0
    completion_tokens: int = 0
    degraded: bool = False
    notes: list[str] = field(default_factory=list)


async def run_react_loop(
    client: LLMClient,
    messages: list[dict],
    tools: dict[str, ToolSpec],
    *,
    max_steps: int | None = None,
    on_step: Callable[[int, ReActStep], Awaitable[None]] | None = None,
) -> ReActOutcome:
    """执行 ReAct 循环：模型推理 → 工具观察 → … → final。

    @param on_step 每步回调（供编排器推送阶段事件）
    """
    max_steps = max_steps if max_steps is not None else settings.react_max_steps
    conversation = list(messages)
    prompt_tokens = 0
    completion_tokens = 0
    notes: list[str] = []

    for step_index in range(max_steps + 1):
        if step_index == max_steps:
            # 步数用尽：强制模型收敛
            conversation.append(
                {"role": "user", "content": "步数已用尽，请立即基于现有信息输出 final JSON，不要再调用工具。"}
            )

        result = await chat_structured(
            client,
            conversation,
            ReActStep,
            max_tokens=settings.react_max_tokens,
        )
        prompt_tokens += result.prompt_tokens
        completion_tokens += result.completion_tokens

        if result.degraded:
            notes.append(f"第 {step_index + 1} 步输出无法解析为 ReAct JSON")
            return ReActOutcome(
                final=None,
                steps=step_index + 1,
                prompt_tokens=prompt_tokens,
                completion_tokens=completion_tokens,
                degraded=True,
                notes=notes,
            )

        step: ReActStep = result.data  # type: ignore[assignment]
        if on_step is not None:
            await on_step(step_index, step)

        if step.final is not None:
            return ReActOutcome(
                final=step.final,
                steps=step_index + 1,
                prompt_tokens=prompt_tokens,
                completion_tokens=completion_tokens,
                notes=notes,
            )

        if step.action is not None:
            tool = tools.get(step.action.tool)
            if tool is None:
                observation = f"错误：未知工具 {step.action.tool}，可用工具：{', '.join(tools)}"
            else:
                try:
                    observation = await tool.run(step.action.input)
                except Exception as exc:  # noqa: BLE001 - 工具异常转为观察文本，不中断循环
                    observation = f"错误：工具执行失败（{exc}）"
            if len(observation) > _MAX_OBSERVATION_CHARS:
                observation = observation[:_MAX_OBSERVATION_CHARS] + "…（截断）"
            notes.append(f"第 {step_index + 1} 步调用 {step.action.tool}")
            conversation.append(
                {"role": "assistant", "content": result.raw_text}
            )
            conversation.append({"role": "user", "content": f"Observation：{observation}"})
        else:
            # 既无 action 也无 final：提示模型按协议输出
            conversation.append({"role": "assistant", "content": result.raw_text})
            conversation.append(
                {"role": "user", "content": "请按协议输出：要么给出 action 调用工具，要么给出 final 结束评审。"}
            )

    return ReActOutcome(
        final=None,
        steps=max_steps + 1,
        prompt_tokens=prompt_tokens,
        completion_tokens=completion_tokens,
        degraded=True,
        notes=notes,
    )
