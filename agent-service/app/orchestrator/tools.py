"""编排器工具集：文件读取 / 代码检索。

第一轮实现 search_code（在请求携带的文件内容中检索）；
图谱查询 / diff 解析工具随 C2-3 / C2-4 扩展。
"""

import re
from dataclasses import dataclass
from typing import Awaitable, Callable

from ..schemas.review import ReviewCreateRequest

_MAX_SEARCH_HITS = 20


@dataclass(slots=True, frozen=True)
class ToolSpec:
    """工具声明：名称、描述（供提示词说明）、异步执行函数。"""

    name: str
    description: str
    run: Callable[[dict], Awaitable[str]]


def build_review_tools(request: ReviewCreateRequest) -> dict[str, ToolSpec]:
    """按请求上下文构造可用工具集（文件内容闭包捕获，工具只在本任务内可见）。"""
    files = request.files

    async def search_code(params: dict) -> str:
        pattern = str(params.get("pattern", "")).strip()
        if not pattern:
            return "错误：pattern 不能为空"
        try:
            regex = re.compile(pattern, re.IGNORECASE)
        except re.error:
            regex = re.compile(re.escape(pattern), re.IGNORECASE)

        hits: list[str] = []
        for file in files:
            for lineno, line in enumerate(file.content.splitlines(), start=1):
                if regex.search(line):
                    hits.append(f"{file.path}:{lineno}: {line.strip()[:200]}")
                    if len(hits) >= _MAX_SEARCH_HITS:
                        return "\n".join(hits) + f"\n（已达 {_MAX_SEARCH_HITS} 条上限）"
        return "\n".join(hits) if hits else "未找到匹配内容"

    return {
        "search_code": ToolSpec(
            name="search_code",
            description="在本次评审的文件内容中按正则检索代码行，返回 path:line: 内容（最多 20 条）。",
            run=search_code,
        ),
    }
