"""编排流水线：双引擎（C2-2）。

- real：ReAct + CoT 真实评审（上下文构建 → 轻量检索占位 → Agent 推理 → 结构化产出）
- mock：固定示例数据（供模块 A/B 联调时免费用、速度可控）

阶段事件遵循 SSE 契约（sse-events.md）：QUEUED → CONTEXT_BUILD → RAG_RETRIEVE
→ AGENT_REASONING → REVIEW_GENERATE → (finding)* → done/error。
"""

import asyncio
import logging
import time

from ..agents.base import AgentContext
from ..agents.registry import create_agent
from ..agents.review_agent import ReviewAgent
from ..config import settings
from ..llm.base import LLMError
from ..llm.registry import estimate_cost, select_model
from ..schemas.review import Category, Finding, ReviewResult, Severity, Usage
from .events import EventType, ReviewStage, TaskEvent
from .task_manager import AgentTask, TaskStatus

logger = logging.getLogger(__name__)

# 全局并发信号量：按事件循环缓存（生产单循环共享；测试跨循环安全）
_semaphores: dict[asyncio.AbstractEventLoop, asyncio.Semaphore] = {}


def _get_review_semaphore() -> asyncio.Semaphore:
    loop = asyncio.get_running_loop()
    semaphore = _semaphores.get(loop)
    if semaphore is None:
        semaphore = asyncio.Semaphore(max(1, settings.max_concurrent_reviews))
        _semaphores[loop] = semaphore
    return semaphore


_MOCK_STAGE_PLAN: list[tuple[ReviewStage, int, str]] = [
    (ReviewStage.QUEUED, 5, "任务已入队，等待调度"),
    (ReviewStage.CONTEXT_BUILD, 25, "构建仓库状态与上下文"),
    (ReviewStage.RAG_RETRIEVE, 50, "知识图谱检索相关代码"),
    (ReviewStage.AGENT_REASONING, 75, "多 Agent 推理中（ReAct + CoT）"),
    (ReviewStage.REVIEW_GENERATE, 90, "生成结构化评审意见"),
]


async def _publish_stage(task: AgentTask, stage: ReviewStage, progress: int, detail: str) -> None:
    await task.publish(
        TaskEvent(EventType.STAGE, {"stage": stage.value, "progress": progress, "detail": detail})
    )


def _build_mock_findings(task: AgentTask) -> list[Finding]:
    """构造与请求文件对应的示例 findings（mock 引擎专用）。"""
    first = task.request.files[0]
    return [
        Finding(
            file_path=first.path,
            start_line=1,
            end_line=max(1, min(10, first.content.count("\n") + 1)),
            severity=Severity.MINOR,
            category=Category.MAINTAINABILITY,
            title="mock：示例评审意见一",
            message="这是 mock 引擎产出的示例意见，用于联调 SSE 链路。",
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


async def _run_mock(task: AgentTask) -> None:
    """mock 流水线：固定阶段与示例 findings。"""
    started = time.monotonic()
    delay = max(settings.mock_stage_delay_ms, 0) / 1000
    task.status = TaskStatus.RUNNING

    for stage, progress, detail in _MOCK_STAGE_PLAN:
        await asyncio.sleep(delay)
        await _publish_stage(task, stage, progress, detail)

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


async def _run_real(task: AgentTask) -> None:
    """真实流水线：多 Agent 链（状态→差异→检索→总结→评审），usage 为真实计量。"""
    started = time.monotonic()
    review_model = select_model("review")
    summary_model = select_model("summarize")

    await _publish_stage(task, ReviewStage.QUEUED, 5, "任务已入队，等待调度")

    semaphore = _get_review_semaphore()
    if semaphore.locked():
        await _publish_stage(task, ReviewStage.QUEUED, 8, "并发已满，等待评审配额")
    async with semaphore:
        task.status = TaskStatus.RUNNING
        ctx = AgentContext(request=task.request)

        # 1. 仓库状态 Agent：确认分支/commit 与文件清单
        repo_product = await create_agent("repo-status").run(ctx)
        ctx.artifacts["repo-status"] = repo_product.data
        await _publish_stage(task, ReviewStage.CONTEXT_BUILD, 15, repo_product.summary)

        # 2. Codediff Agent：解析变更边界
        diff_product = await create_agent("codediff").run(ctx)
        ctx.artifacts["codediff"] = diff_product.data
        await _publish_stage(task, ReviewStage.CONTEXT_BUILD, 30, diff_product.summary)

        # 3. RAG / 调用图 Agent：图谱检索（未接入时自动降级为空切片）
        rag_product = await create_agent("rag").run(ctx)
        ctx.artifacts["rag"] = rag_product.data
        await _publish_stage(task, ReviewStage.RAG_RETRIEVE, 50, rag_product.summary)

        # 4. 总结 Agent：压缩全局上下文（失败自动降级本地摘要）
        summary_product = await create_agent("summary").run(ctx)
        ctx.artifacts["summary"] = summary_product.data
        await _publish_stage(
            task,
            ReviewStage.AGENT_REASONING,
            55,
            f"上下文摘要：{summary_product.summary[:60]}",
        )

        # 5. 评审 Agent：ReAct 循环（上下文含摘要与变更统计）
        agent = ReviewAgent()

        async def on_step(index: int, step) -> None:
            if step.action is not None:
                detail = f"第 {index + 1} 步：调用 {step.action.tool} 查证"
            elif step.final is not None:
                detail = f"第 {index + 1} 步：输出最终评审结论"
            else:
                detail = f"第 {index + 1} 步：推理中"
            await _publish_stage(task, ReviewStage.AGENT_REASONING, min(60 + index * 5, 85), detail)

        run_result = await agent.run(ctx, on_step=on_step)
        findings = run_result.data.get("findings", [])
        await _publish_stage(
            task,
            ReviewStage.REVIEW_GENERATE,
            90,
            f"生成 {len(findings)} 条评审意见",
        )

        for finding in findings:
            await task.publish(TaskEvent(EventType.FINDING, finding.model_dump(by_alias=True)))

        summary = run_result.data.get("summary") or f"共发现 {len(findings)} 个问题"
        if run_result.degraded:
            summary = f"{summary}（模型输出未收敛，结果可能不完整）"

        # 用量按模型分别计费后汇总（总结走轻量模型，评审走主模型）
        prompt_tokens = summary_product.prompt_tokens + run_result.prompt_tokens
        completion_tokens = summary_product.completion_tokens + run_result.completion_tokens
        cost = estimate_cost(
            summary_model, summary_product.prompt_tokens, summary_product.completion_tokens
        ) + estimate_cost(review_model, run_result.prompt_tokens, run_result.completion_tokens)

        result = ReviewResult(
            review_id=0,  # 占位：后端转发时替换为自身 reviewId
            findings=findings,
            summary=summary,
            usage=Usage(
                prompt_tokens=prompt_tokens,
                completion_tokens=completion_tokens,
                cost=cost,
                duration_ms=int((time.monotonic() - started) * 1000),
            ),
        )
        task.result = result
        task.status = TaskStatus.DONE
        await task.publish(TaskEvent(EventType.DONE, result.model_dump(by_alias=True)))


async def run_review_pipeline(task: AgentTask) -> None:
    """按配置选择引擎执行；异常统一兜底为契约 error 事件。

    LLMError（4xxx）保留原错误码，便于后端区分“模型服务不可用”与系统错误。
    """
    try:
        if settings.review_engine.lower() == "mock":
            await _run_mock(task)
        else:
            await _run_real(task)
    except LLMError as exc:
        logger.warning("模型服务失败 task=%s code=%s %s", task.id, exc.code, exc.message)
        task.status = TaskStatus.ERROR
        await task.publish(TaskEvent(EventType.ERROR, {"code": exc.code, "message": exc.message}))
    except Exception as exc:  # noqa: BLE001 - 兜底转为契约 error 事件
        logger.exception("编排执行失败 task=%s", task.id)
        task.status = TaskStatus.ERROR
        await task.publish(TaskEvent(EventType.ERROR, {"code": 5001, "message": f"编排执行失败：{exc}"}))
