"""M1 mock 编排流水线：按 SSE 契约推进阶段事件并产出示例 findings。

C2-2 / C2-3 将在此接入 ReAct + CoT 状态机与五个专职 Agent
（仓库状态 / RAG 调用图 / Codediff / 总结 / 评审），对外接口保持不变。
"""

import asyncio
import time

from ..config import settings
from ..schemas.review import Category, Finding, ReviewResult, Severity, Usage
from .events import EventType, ReviewStage, TaskEvent
from .task_manager import AgentTask, TaskStatus

_STAGE_PLAN: list[tuple[ReviewStage, int, str]] = [
    (ReviewStage.QUEUED, 5, "任务已入队，等待调度"),
    (ReviewStage.CONTEXT_BUILD, 25, "构建仓库状态与上下文"),
    (ReviewStage.RAG_RETRIEVE, 50, "知识图谱检索相关代码"),
    (ReviewStage.AGENT_REASONING, 75, "多 Agent 推理中（ReAct + CoT）"),
    (ReviewStage.REVIEW_GENERATE, 90, "生成结构化评审意见"),
]


def _build_mock_findings(task: AgentTask) -> list[Finding]:
    """构造与请求文件对应的示例 findings（mock 数据，接入真实 Agent 后移除）。"""
    first = task.request.files[0]
    return [
        Finding(
            file_path=first.path,
            start_line=1,
            end_line=max(1, min(10, first.content.count("\n") + 1)),
            severity=Severity.MINOR,
            category=Category.MAINTAINABILITY,
            title="mock：示例评审意见一",
            message="这是 M1 阶段 mock 编排产出的示例意见，用于联调 SSE 链路。",
            suggestion="接入真实评审 Agent 后，此条将由模型推理结果替换。",
            agent_source="review-agent",
        ),
        Finding(
            file_path=first.path,
            start_line=1,
            end_line=1,
            severity=Severity.INFO,
            category=Category.STYLE,
            title="mock：示例评审意见二",
            message="第二条示例意见，验证同一任务可流式推送多条 finding。",
            suggestion="无。",
            agent_source="review-agent",
        ),
    ]


async def run_review_pipeline(task: AgentTask) -> None:
    """mock 流水线：阶段事件 → finding 流式推送 → done。异常统一转为 error 事件。"""
    started = time.monotonic()
    delay = max(settings.mock_stage_delay_ms, 0) / 1000
    try:
        task.status = TaskStatus.RUNNING
        for stage, progress, detail in _STAGE_PLAN:
            await asyncio.sleep(delay)
            await task.publish(
                TaskEvent(EventType.STAGE, {"stage": stage.value, "progress": progress, "detail": detail})
            )

        findings = _build_mock_findings(task)
        for finding in findings:
            await asyncio.sleep(delay / 2)
            await task.publish(TaskEvent(EventType.FINDING, finding.model_dump(by_alias=True)))

        result = ReviewResult(
            review_id=0,  # 占位：后端转发时替换为自身 reviewId
            findings=findings,
            summary=f"共发现 {len(findings)} 个问题（mock 编排输出）",
            usage=Usage(
                prompt_tokens=1200,
                completion_tokens=300,
                cost=0.0,
                duration_ms=int((time.monotonic() - started) * 1000),
            ),
        )
        task.result = result
        task.status = TaskStatus.DONE
        await task.publish(TaskEvent(EventType.DONE, result.model_dump(by_alias=True)))
    except Exception as exc:  # noqa: BLE001 - 兜底转为契约 error 事件
        task.status = TaskStatus.ERROR
        await task.publish(TaskEvent(EventType.ERROR, {"code": 5001, "message": f"编排执行失败：{exc}"}))
