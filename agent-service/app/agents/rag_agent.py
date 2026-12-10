"""RAG / 调用图 Agent：知识图谱检索与层次调用图构建。

当前阶段（C2-3）图谱数据（模块 A 知识图谱 + C2-4 上下文构建）尚未接入，
按说明书 8.5 降级策略返回空切片列表并标记 degraded；
C2-4 接入时替换 run() 实现，接口与产物 Schema 不变。
"""

from pydantic import BaseModel, Field

from .base import AgentContext, AgentProduct, BaseAgent
from .registry import register_agent


class RagSlice(BaseModel):
    """检索到的代码切片（调用链字段按 C2-4 落地时扩展）。"""

    path: str
    start_line: int = 1
    end_line: int = 1
    reason: str = ""


class RagOutput(BaseModel):
    mode: str = "fallback"  # graph=图谱检索；fallback=未接入降级
    slices: list[RagSlice] = Field(default_factory=list)


@register_agent
class RagAgent(BaseAgent):
    name = "rag"
    description = "知识图谱检索、层次调用图构建，定位关联代码"
    output_schema = RagOutput

    async def run(self, ctx: AgentContext, on_step=None) -> AgentProduct:
        # TODO(C2-4): 接入图谱检索后返回真实切片并按调用链排序
        output = RagOutput(mode="fallback", slices=[])
        summary = "知识图谱尚未接入，按降级策略仅使用文件上下文"
        return AgentProduct(agent=self.name, data=output.model_dump(), summary=summary, degraded=True)
