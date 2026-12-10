"""Agent 统一接口（说明书 8.4 注册机制）：name / tools / prompt / input/output Schema。

编排器面向本接口调度 Agent，新增角色只需实现 run() 并注册，不改编排核心。
"""

from abc import ABC, abstractmethod
from dataclasses import dataclass, field

from ..schemas.review import Finding, ReviewCreateRequest


@dataclass(slots=True)
class AgentRunResult:
    """Agent 运行结果：finding 列表 + 摘要 + 用量统计（编排器汇总用）。"""

    findings: list[Finding] = field(default_factory=list)
    summary: str = ""
    prompt_tokens: int = 0
    completion_tokens: int = 0
    steps: int = 0
    degraded: bool = False


class BaseReviewAgent(ABC):
    """评审 Agent 抽象：对外统一 run()，内部实现（ReAct / 单轮 CoT 等）自由。"""

    name: str = "base-agent"

    @abstractmethod
    async def run(
        self,
        request: ReviewCreateRequest,
        on_step=None,
    ) -> AgentRunResult:
        """执行本 Agent 的评审子任务。"""
