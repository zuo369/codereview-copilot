"""Agent 包：统一接口、注册表与五个专职 Agent（说明书 4.5.2 / 8.4）。"""

from .base import AgentContext, AgentProduct, BaseAgent
from .registry import create_agent, get_agent_class, list_agents, register_agent

# 导入即注册：编排器与调试接口通过 registry 按名称调度
from . import codediff_agent, rag_agent, repo_status_agent, review_agent, summary_agent

__all__ = [
    "AgentContext",
    "AgentProduct",
    "BaseAgent",
    "create_agent",
    "get_agent_class",
    "list_agents",
    "register_agent",
]
