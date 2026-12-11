"""RAG / 调用图 Agent：知识图谱检索与层次调用图构建。

C2-4 接入：从评审请求携带的文件构建或加载知识图谱（磁盘缓存），
执行调用链切片 + MCTS 关键路径检索，产物注入评审上下文；
图谱构建/检索任何失败按说明书 8.5 降级策略返回空切片并标记 degraded
（接口与产物 Schema 向后兼容，仅新增可选字段）。
"""

import logging

from pydantic import BaseModel, Field

from ..context.cache import cache_key, load_cached, save_cached
from ..context.graph import CodeGraph
from ..context.parser import build_graph
from ..context.retriever import retrieve
from ..schemas.review import ReviewCreateRequest
from .base import AgentContext, AgentProduct, BaseAgent
from .registry import register_agent

logger = logging.getLogger(__name__)


class RagSlice(BaseModel):
    """检索到的代码切片（path 行范围 + 检索依据说明）。"""

    path: str
    start_line: int = 1
    end_line: int = 1
    reason: str = ""


class RagOutput(BaseModel):
    mode: str = "fallback"  # graph=图谱检索；fallback=未接入/失败降级
    slices: list[RagSlice] = Field(default_factory=list)
    # 新增可选字段：MCTS 关键路径（节点 ID 序列，展示/排查用）
    mcts_path: list[str] = Field(default_factory=list)


@register_agent
class RagAgent(BaseAgent):
    name = "rag"
    description = "知识图谱检索、层次调用图构建，定位关联代码"
    output_schema = RagOutput

    async def run(self, ctx: AgentContext, on_step=None) -> AgentProduct:
        request = ctx.request
        try:
            graph = self._load_graph(request)
            target_paths = [file.path for file in request.files]
            result = retrieve(graph, target_paths)
            slices = [
                RagSlice(
                    path=item.path,
                    start_line=item.start_line,
                    end_line=item.end_line,
                    reason=item.reason,
                )
                for item in result.slices
            ]
            output = RagOutput(mode="graph", slices=slices, mcts_path=result.mcts_path)
            stats = result.stats
            summary = (
                f"图谱检索：{stats['nodes']} 节点 / {stats['edges']} 边，"
                f"命中 {len(slices)} 个切片（调用链 + MCTS 关键路径 {len(result.mcts_path)} 跳）"
            )
            return AgentProduct(agent=self.name, data=output.model_dump(), summary=summary)
        except Exception:  # noqa: BLE001 - 任何检索失败按说明书 8.5 降级
            logger.warning("图谱检索失败，降级为仅文件上下文", exc_info=True)
            output = RagOutput(mode="fallback", slices=[])
            summary = "知识图谱不可用，按降级策略仅使用文件上下文"
            return AgentProduct(agent=self.name, data=output.model_dump(),
                                summary=summary, degraded=True)

    @staticmethod
    def _load_graph(request: ReviewCreateRequest) -> CodeGraph:
        """加载图谱：优先磁盘缓存，未命中则从请求文件构建并回写缓存。"""
        key = cache_key(request.repository, request.files)
        cached = load_cached(key)
        if cached is not None:
            return cached
        graph = build_graph(request.files, project_name=f"repo-{request.repository.id}")
        try:
            save_cached(key, graph)
        except OSError:
            logger.warning("图谱缓存写入失败（忽略，不影响本次检索）", exc_info=True)
        return graph
