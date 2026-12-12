"""内部接口路由（/internal/v1/*），仅供 Spring Boot 后端调用。

接口定义见架构说明书 5.4 节与 shared/contracts/：
- POST /reviews                      创建评审任务（同步返回 agentTaskId）
- GET  /reviews/{id}/stream          阶段事件流（SSE）
- GET  /reviews/{id}                 拉取最终结构化结果
- POST /scans                        创建仓库扫描任务（C3-1）
- GET  /scans/{id}/stream            扫描阶段事件流（SSE，done 携带全量 findings）
- GET  /models                       可用模型与策略清单
- GET  /health                       健康检查
"""

from fastapi import APIRouter, Depends
from fastapi.responses import StreamingResponse

from ..config import settings
from ..errors import ApiError
from ..llm import registry
from ..orchestrator.events import EventType, TaskEvent
from ..orchestrator.task_manager import TaskStatus, manager
from ..schemas.review import ReviewCreateRequest
from ..schemas.scan import ScanCreateRequest
from .deps import verify_internal_token

router = APIRouter(
    prefix="/internal/v1",
    tags=["internal"],
    dependencies=[Depends(verify_internal_token)],
)

PING_INTERVAL_SECONDS = 15  # SSE 心跳间隔，与契约一致


@router.post("/reviews", status_code=201)
async def create_review(request: ReviewCreateRequest) -> dict:
    """创建评审任务：立即返回 agentTaskId，编排在后台执行。"""
    task = await manager.create_review_task(request)
    return {"agentTaskId": task.id}


@router.get("/reviews/{task_id}/stream")
async def stream_review_events(task_id: str) -> StreamingResponse:
    """SSE 阶段事件流：回放已产生事件，之后实时推送，done/error 后关闭。"""
    task = manager.get(task_id)
    if task is None:
        raise ApiError(3001, "任务不存在", status_code=404)

    async def event_generator():
        index = 0
        while True:
            events, new_index = await task.wait_events(index, timeout=PING_INTERVAL_SECONDS)
            if not events:
                yield TaskEvent(EventType.PING, {}).to_sse()
                continue
            for event in events:
                yield event.to_sse()
                if event.type in (EventType.DONE, EventType.ERROR):
                    return
            index = new_index

    return StreamingResponse(
        event_generator(),
        media_type="text/event-stream",
        headers={
            "Cache-Control": "no-cache",
            "Connection": "keep-alive",
            "X-Accel-Buffering": "no",  # 禁用 Nginx 缓冲，保证流式
        },
    )


@router.get("/reviews/{task_id}")
async def get_review_result(task_id: str) -> dict:
    """拉取任务最终结果；未完成返回 3002，不存在返回 3001。"""
    task = manager.get(task_id)
    if task is None:
        raise ApiError(3001, "任务不存在", status_code=404)
    if task.status is not TaskStatus.DONE or task.result is None:
        raise ApiError(3002, "任务尚未完成", status_code=409)
    return task.result.model_dump(by_alias=True)


@router.post("/scans", status_code=201)
async def create_scan(request: ScanCreateRequest) -> dict:
    """创建仓库扫描任务：立即返回 agentScanId，扫描编排在后台执行（C3-1）。"""
    task = await manager.create_scan_task(request)
    return {"agentScanId": task.id}


@router.get("/scans/{task_id}/stream")
async def stream_scan_events(task_id: str) -> StreamingResponse:
    """扫描 SSE 事件流：回放已产生事件后实时推送。

    事件：stage（QUEUED/CONTEXT_BUILD/ANALYZING/REPORTING）→ done（全量 findings）或 error。
    """
    task = manager.get_scan(task_id)
    if task is None:
        raise ApiError(3001, "扫描任务不存在", status_code=404)

    async def event_generator():
        index = 0
        while True:
            events, new_index = await task.wait_events(index, timeout=PING_INTERVAL_SECONDS)
            if not events:
                yield TaskEvent(EventType.PING, {}).to_sse()
                continue
            for event in events:
                yield event.to_sse()
                if event.type in (EventType.DONE, EventType.ERROR):
                    return
            index = new_index

    return StreamingResponse(
        event_generator(),
        media_type="text/event-stream",
        headers={
            "Cache-Control": "no-cache",
            "Connection": "keep-alive",
            "X-Accel-Buffering": "no",  # 禁用 Nginx 缓冲，保证流式
        },
    )


@router.get("/models")
async def list_models() -> dict:
    """可用模型与策略清单。"""
    return {"default": settings.model_default, "models": registry.list_models()}


@router.get("/health")
async def health() -> dict:
    """健康检查（含模型配置状态，真实连通性探测在 C2-5 接入）。"""
    return {
        "status": "ok",
        "service": settings.app_name,
        "version": settings.version,
        "model": {
            "default": settings.model_default,
            "configured": bool(settings.ernie_api_key),
        },
    }
