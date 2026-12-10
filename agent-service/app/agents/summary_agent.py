"""总结 Agent：压缩全局上下文，控制 token 预算。

输入为请求元数据与上游 Agent 产出（仓库状态 / 变更描述），输出 ≤150 字中文摘要。
使用轻量模型（select_model("summarize")）；模型失败时降级为本地规则摘要，不中断评审。
"""

from pydantic import BaseModel

from ..llm.base import LLMClient
from ..llm.registry import get_client, select_model
from ..schemas.review import ReviewCreateRequest
from .base import AgentContext, AgentProduct, BaseAgent
from .registry import register_agent

_SYSTEM_PROMPT = (
    "你是代码评审的上下文压缩助手。根据给定的变更概要与文件清单，"
    "输出不超过 150 字的中文摘要，概括本次变更的意图与评审关注点。"
    "只输出摘要正文，不要任何前缀、后缀或解释。"
)

_MAX_LISTED_FILES = 30  # 文件清单展示上限，控制提示词预算
_SUMMARY_MAX_TOKENS = 1024  # 推理模型需要空间输出思考过程


class SummaryOutput(BaseModel):
    summary: str


@register_agent
class SummaryAgent(BaseAgent):
    name = "summary"
    description = "压缩全局上下文，控制 token 预算"
    output_schema = SummaryOutput

    def __init__(self, client: LLMClient | None = None) -> None:
        self._client = client

    async def run(self, ctx: AgentContext, on_step=None) -> AgentProduct:
        messages = _build_messages(ctx.request, ctx.artifacts)
        client = self._client or get_client(select_model("summarize"))
        try:
            response = await client.chat(messages, max_tokens=_SUMMARY_MAX_TOKENS)
            summary = response.content.strip()
            if not summary:
                raise ValueError("模型返回空摘要")
            return AgentProduct(
                agent=self.name,
                data={"summary": summary},
                summary=summary,
                prompt_tokens=response.prompt_tokens,
                completion_tokens=response.completion_tokens,
            )
        except Exception:  # noqa: BLE001 - 摘要失败必须降级而非中断评审
            fallback = _fallback_summary(ctx.request)
            return AgentProduct(
                agent=self.name,
                data={"summary": fallback},
                summary=fallback,
                degraded=True,
            )


def _build_messages(
    request: ReviewCreateRequest,
    artifacts: dict[str, dict],
) -> list[dict]:
    """组装压缩提示词：仓库元数据 + 文件清单 + 上游变更统计（控制预算）。"""
    repo = request.repository
    commit_short = repo.commit[:8] if repo.commit else "未知"
    lines = [f"仓库 #{repo.id}（分支：{repo.branch or '未知'}，commit：{commit_short}）"]

    listed = request.files[:_MAX_LISTED_FILES]
    lines.append(f"文件清单（共 {len(request.files)} 个，展示 {len(listed)} 个）：")
    for file in listed:
        line_count = file.content.count("\n") + 1
        lines.append(f"- {file.path}（{file.language_id}，{line_count} 行）")

    codediff = artifacts.get("codediff") or {}
    if codediff.get("files"):
        lines.append(
            f"变更统计：+{codediff.get('total_added', 0)}"
            f"/-{codediff.get('total_removed', 0)} 行，"
            f"涉及 {len(codediff['files'])} 个文件"
        )

    return [
        {"role": "system", "content": _SYSTEM_PROMPT},
        {"role": "user", "content": "\n".join(lines)},
    ]


def _fallback_summary(request: ReviewCreateRequest) -> str:
    """本地规则摘要：模型不可用时保证上下文压缩链路不中断。"""
    languages = sorted({file.language_id for file in request.files})
    diff_files = sum(1 for file in request.files if file.diff)
    return (
        f"共 {len(request.files)} 个文件（{'、'.join(languages) or '未知语言'}），"
        f"其中 {diff_files} 个含 diff 变更；模型摘要不可用，已使用本地规则摘要。"
    )
