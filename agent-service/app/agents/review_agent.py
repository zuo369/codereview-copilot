"""评审 Agent：ReAct 循环 + finding 输出校验 + 防幻觉约束。

防幻觉约束：
- file_path 必须在请求文件清单内，否则丢弃该条；
- 行号 clamp 到目标文件实际范围；
- title 截断到契约上限（120 字符）。
"""

from pydantic import BaseModel, Field

from ..llm.base import LLMClient
from ..llm.registry import get_client, select_model
from ..orchestrator.context import build_review_messages
from ..orchestrator.react import ModelFinding, run_react_loop
from ..orchestrator.tools import build_review_tools
from ..schemas.review import Finding, ReviewCreateRequest
from .base import AgentContext, AgentProduct, BaseAgent
from .registry import register_agent

_TITLE_MAX = 120  # 契约约束：title ≤ 120 字符

_DEGRADED_SUMMARY = "评审已降级：模型输出未按协议收敛，未生成结构化评审意见。"


class ReviewAgentOutput(BaseModel):
    """评审 Agent 的结构化产出（与契约 Finding 对齐）。"""

    findings: list[Finding] = Field(default_factory=list)
    summary: str = ""


@register_agent
class ReviewAgent(BaseAgent):
    """评审 Agent：ReAct 循环产出结构化 findings。"""

    name = "review-agent"
    description = "结合上下文逐问题推理，生成结构化评审意见"
    tools = ("search_code",)
    output_schema = ReviewAgentOutput

    def __init__(self, client: LLMClient | None = None) -> None:
        self._client = client

    async def run(self, ctx: AgentContext, on_step=None) -> AgentProduct:
        request = ctx.request
        messages, _build_info = build_review_messages(request, ctx.artifacts)
        tools = build_review_tools(request)
        client = self._client or get_client(select_model("review"))

        outcome = await run_react_loop(client, messages, tools, on_step=on_step)

        if outcome.final is None:
            return AgentProduct(
                agent=self.name,
                data={"findings": [], "summary": _DEGRADED_SUMMARY},
                summary=_DEGRADED_SUMMARY,
                prompt_tokens=outcome.prompt_tokens,
                completion_tokens=outcome.completion_tokens,
                steps=outcome.steps,
                degraded=True,
            )

        findings = self._sanitize(outcome.final.findings, request)
        summary = outcome.final.summary.strip() or f"共发现 {len(findings)} 个问题"
        return AgentProduct(
            agent=self.name,
            data={"findings": findings, "summary": summary},
            summary=summary,
            prompt_tokens=outcome.prompt_tokens,
            completion_tokens=outcome.completion_tokens,
            steps=outcome.steps,
        )

    def _sanitize(self, model_findings: list[ModelFinding], request: ReviewCreateRequest) -> list[Finding]:
        """把模型输出转换为契约 Finding：丢弃幻觉文件、clamp 行号、截断标题。"""
        file_map = {file.path: file for file in request.files}
        findings: list[Finding] = []
        for item in model_findings:
            target = file_map.get(item.file_path)
            if target is None:
                continue
            line_count = max(1, target.content.count("\n") + 1)
            start_line = min(max(item.start_line, 1), line_count)
            end_line = min(max(item.end_line, start_line), line_count)
            findings.append(
                Finding(
                    file_path=item.file_path,
                    start_line=start_line,
                    end_line=end_line,
                    severity=item.severity,
                    category=item.category,
                    title=item.title.strip()[:_TITLE_MAX] or "未命名问题",
                    message=item.message.strip(),
                    suggestion=item.suggestion.strip(),
                    agent_source=self.name,
                )
            )
        return findings
