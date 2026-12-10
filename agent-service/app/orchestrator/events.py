"""SSE 任务事件定义，对齐 shared/contracts/sse-events.md 与 review.schema.json。"""

import json
from dataclasses import dataclass
from enum import Enum


class EventType(str, Enum):
    STAGE = "stage"
    FINDING = "finding"
    DONE = "done"
    ERROR = "error"
    PING = "ping"


class ReviewStage(str, Enum):
    """阶段枚举：QUEUED → CONTEXT_BUILD → RAG_RETRIEVE → AGENT_REASONING → REVIEW_GENERATE → DONE/ERROR。"""

    QUEUED = "QUEUED"
    CONTEXT_BUILD = "CONTEXT_BUILD"
    RAG_RETRIEVE = "RAG_RETRIEVE"
    AGENT_REASONING = "AGENT_REASONING"
    REVIEW_GENERATE = "REVIEW_GENERATE"
    DONE = "DONE"
    ERROR = "ERROR"


@dataclass(slots=True)
class TaskEvent:
    """一条 SSE 事件。data 为已序列化友好的 dict（字段对齐契约）。"""

    type: EventType
    data: dict

    def to_sse(self) -> str:
        """转为 SSE 帧：event: <type>\\ndata: <json>\\n\\n"""
        payload = json.dumps(self.data, ensure_ascii=False)
        return f"event: {self.type.value}\ndata: {payload}\n\n"
