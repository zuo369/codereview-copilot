"""Agent 注册表（说明书 8.4）：实现 BaseAgent 并注册，编排器自动纳入调度。"""

from typing import Any, TypeVar

from .base import BaseAgent

_REGISTRY: dict[str, type[BaseAgent]] = {}

_AgentT = TypeVar("_AgentT", bound=type[BaseAgent])


def register_agent(cls: _AgentT) -> _AgentT:
    """类装饰器：按 cls.name 注册（同名覆盖，便于实验性替换实现）。"""
    if not cls.name:
        raise ValueError("Agent 必须声明非空 name 才能注册")
    _REGISTRY[cls.name] = cls
    return cls


def get_agent_class(name: str) -> type[BaseAgent]:
    """按名称取 Agent 类；未注册抛 KeyError 并列出可用名称。"""
    try:
        return _REGISTRY[name]
    except KeyError:
        raise KeyError(f"未注册的 Agent：{name!r}（可用：{sorted(_REGISTRY)}）") from None


def create_agent(name: str, **kwargs: Any) -> BaseAgent:
    """按名称实例化 Agent（支持注入自定义 LLM client，便于测试与替换）。"""
    return get_agent_class(name)(**kwargs)


def list_agents() -> list[dict[str, Any]]:
    """注册表清单：name / description / tools / 输入输出 Schema，供编排器与调试展示。"""
    return [
        {
            "name": cls.name,
            "description": cls.description,
            "tools": list(cls.tools),
            "input_schema": cls.input_schema.__name__ if cls.input_schema else None,
            "output_schema": cls.output_schema.__name__ if cls.output_schema else None,
        }
        for cls in _REGISTRY.values()
    ]
