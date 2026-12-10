"""Agent 统一接口（说明书 8.4 注册机制）。

每个专职 Agent 声明元数据（name / description / tools / input_schema / output_schema），
实现 run() 并注册到 registry；编排器按任务类型组装 Agent 链，新增角色无需改动编排核心。
"""

from abc import ABC, abstractmethod
from dataclasses import dataclass, field
from typing import Any, ClassVar

from pydantic import BaseModel

from ..schemas.review import ReviewCreateRequest


@dataclass(slots=True)
class AgentContext:
    """Agent 运行上下文：评审请求 + 上游 Agent 结构化产物（键为 Agent 名）。"""

    request: ReviewCreateRequest
    artifacts: dict[str, dict[str, Any]] = field(default_factory=dict)

    def upstream(self, agent_name: str) -> dict[str, Any]:
        """读取上游 Agent 的产出（未产出时返回空 dict）。"""
        return self.artifacts.get(agent_name, {})


@dataclass(slots=True)
class AgentProduct:
    """Agent 运行产物：结构化数据 + 摘要 + 用量统计（编排器汇总用）。"""

    agent: str
    data: dict[str, Any] = field(default_factory=dict)
    summary: str = ""
    prompt_tokens: int = 0
    completion_tokens: int = 0
    steps: int = 0
    degraded: bool = False


class BaseAgent(ABC):
    """所有专职 Agent 的统一抽象。"""

    name: ClassVar[str] = "base-agent"
    description: ClassVar[str] = ""
    tools: ClassVar[tuple[str, ...]] = ()
    input_schema: ClassVar[type[BaseModel] | None] = None
    output_schema: ClassVar[type[BaseModel] | None] = None

    @abstractmethod
    async def run(self, ctx: AgentContext, on_step=None) -> AgentProduct:
        """执行本 Agent 的子任务并返回结构化产物。"""
