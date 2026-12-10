"""Codediff Agent：解析 unified diff，输出结构化变更描述（纯本地，无模型调用）。

在评审上下文中补充“变更边界”：hunk 数量、增删行统计与新文件侧的变更行范围，
供评审 Agent 聚焦改动区域（对应说明书 4.5.2「解析 diff，补充变更前后上下文」）。
"""

import re

from pydantic import BaseModel, Field

from .base import AgentContext, AgentProduct, BaseAgent
from .registry import register_agent

_HUNK_HEADER = re.compile(r"^@@ -\d+(?:,\d+)? \+(\d+)(?:,(\d+))? @@")


class FileDiffSummary(BaseModel):
    """单文件 diff 的结构化摘要（行号均指新文件侧）。"""

    path: str
    hunks: int = 0
    added_lines: int = 0
    removed_lines: int = 0
    new_line_ranges: list[tuple[int, int]] = Field(default_factory=list)


class CodediffOutput(BaseModel):
    files: list[FileDiffSummary] = Field(default_factory=list)
    total_added: int = 0
    total_removed: int = 0


@register_agent
class CodediffAgent(BaseAgent):
    name = "codediff"
    description = "解析 diff，补充变更前后上下文"
    output_schema = CodediffOutput

    async def run(self, ctx: AgentContext, on_step=None) -> AgentProduct:
        files = [
            _parse_diff(file.path, file.diff)
            for file in ctx.request.files
            if file.diff
        ]
        output = CodediffOutput(
            files=files,
            total_added=sum(item.added_lines for item in files),
            total_removed=sum(item.removed_lines for item in files),
        )
        if files:
            summary = (
                f"解析 {len(files)} 个文件的 diff："
                f"+{output.total_added}/-{output.total_removed} 行，"
                f"共 {sum(item.hunks for item in files)} 个变更块"
            )
        else:
            summary = "请求未包含 diff，变更描述为空"
        return AgentProduct(agent=self.name, data=output.model_dump(), summary=summary)


def _parse_diff(path: str, diff: str) -> FileDiffSummary:
    """统计 unified diff：hunk 头解析变更范围，正文 +/- 行计增删（跳过文件头）。"""
    summary = FileDiffSummary(path=path)
    for line in diff.splitlines():
        header = _HUNK_HEADER.match(line)
        if header:
            start = int(header.group(1))
            count = int(header.group(2)) if header.group(2) is not None else 1
            summary.hunks += 1
            if count > 0:
                summary.new_line_ranges.append((start, start + count - 1))
            continue
        if line.startswith("+++") or line.startswith("---"):
            continue
        if line.startswith("+"):
            summary.added_lines += 1
        elif line.startswith("-"):
            summary.removed_lines += 1
    return summary
