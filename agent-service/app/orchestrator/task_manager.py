"""任务管理：内存态任务注册表 + 事件广播。

M1 为单实例内存实现；后续如需多实例可迁移 Redis（说明书 4.4 节机制 2）。
"""

import asyncio
import time
import uuid
from enum import Enum

from ..schemas.review import ReviewCreateRequest, ReviewResult
from ..schemas.scan import ScanCreateRequest, ScanResult
from .events import TaskEvent


class TaskStatus(str, Enum):
    QUEUED = "QUEUED"
    RUNNING = "RUNNING"
    DONE = "DONE"
    ERROR = "ERROR"


class TaskBase:
    """任务运行态基类：请求、事件日志、终态与 SSE 等待。"""

    def __init__(self, task_id: str, request) -> None:
        self.id = task_id
        self.request = request
        self.status = TaskStatus.QUEUED
        self.result = None
        self.events: list[TaskEvent] = []
        self.created_at = time.time()
        self._cond = asyncio.Condition()

    @property
    def finished(self) -> bool:
        return self.status in (TaskStatus.DONE, TaskStatus.ERROR)

    async def publish(self, event: TaskEvent) -> None:
        """追加事件并唤醒所有 SSE 订阅者。"""
        async with self._cond:
            self.events.append(event)
            self._cond.notify_all()

    async def wait_events(self, index: int, timeout: float) -> tuple[list[TaskEvent], int]:
        """从 index 起读取新事件；无新事件时最多等待 timeout 秒（供心跳）。"""
        async with self._cond:
            if index >= len(self.events) and not self.finished:
                try:
                    await asyncio.wait_for(self._cond.wait(), timeout=timeout)
                except asyncio.TimeoutError:
                    pass
            return self.events[index:], len(self.events)


class AgentTask(TaskBase):
    """单个评审任务的运行态：请求、事件流、最终结果。"""

    def __init__(self, task_id: str, request: ReviewCreateRequest) -> None:
        super().__init__(task_id, request)
        self.result: ReviewResult | None = None


class ScanTask(TaskBase):
    """单个仓库扫描任务的运行态（C3-1）。"""

    def __init__(self, task_id: str, request: ScanCreateRequest) -> None:
        super().__init__(task_id, request)
        self.result: ScanResult | None = None


class TaskManager:
    """任务注册表：创建即启动后台编排流水线。"""

    def __init__(self) -> None:
        self._tasks: dict[str, AgentTask] = {}
        self._scan_tasks: dict[str, ScanTask] = {}

    async def create_review_task(self, request: ReviewCreateRequest) -> AgentTask:
        # 延迟导入避免与 pipeline 循环依赖
        from .pipeline import run_review_pipeline

        task = AgentTask(uuid.uuid4().hex, request)
        self._tasks[task.id] = task
        asyncio.create_task(run_review_pipeline(task), name=f"review-{task.id}")
        return task

    async def create_scan_task(self, request: ScanCreateRequest) -> ScanTask:
        # 延迟导入避免循环依赖（与 review 一致）
        from .scan_pipeline import run_scan_pipeline

        task = ScanTask(uuid.uuid4().hex, request)
        self._scan_tasks[task.id] = task
        asyncio.create_task(run_scan_pipeline(task), name=f"scan-{task.id}")
        return task

    def get(self, task_id: str) -> AgentTask | None:
        return self._tasks.get(task_id)

    def get_scan(self, task_id: str) -> ScanTask | None:
        return self._scan_tasks.get(task_id)


# 模块级单例：单实例内存实现，重启即清空（与 M1 范围一致）
manager = TaskManager()
