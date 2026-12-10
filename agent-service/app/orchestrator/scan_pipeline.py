"""仓库扫描编排（C3-1）：阶段事件真实推送，按文件清单分批推进。

骨架范围（与说明书流程二对齐）：
- CONTEXT_BUILD：拉取仓库并构建知识图谱 —— 仓库 clone 与图谱构建待 C2-4 / 真实拉取能力接入，
  当前使用请求携带的 files（联调）或确定性示例清单；
- ANALYZING：分批扫描与模型分析 —— 每批产出示例 findings（确定性问题/级别），
  真实评审接入点见 _scan_batch 的 TODO(C3-1)；
- REPORTING：汇总扫描结果，done 事件携带全量 findings（聚合由后端 scan 模块完成）。
"""

import asyncio
import math
import time

from ..config import settings
from ..schemas.review import Category, Finding, Severity, Usage
from ..schemas.scan import ScanCreateRequest, ScanFile, ScanResult
from .events import EventType, TaskEvent
from .task_manager import ScanTask, TaskStatus

# 每批评审文件数（真实链路按模型上下文与限流调整）
BATCH_SIZE = 2

# ANALYZING 阶段占 30% → 85%，其余留给 REPORTING / done
_ANALYZE_START = 30
_ANALYZE_END = 85

_SEVERITY_POOL = [Severity.BLOCKER, Severity.MAJOR, Severity.MINOR, Severity.INFO]
_CATEGORY_POOL = [Category.BUG, Category.SECURITY, Category.MAINTAINABILITY, Category.STYLE]


class ScanFetchError(RuntimeError):
    """仓库拉取失败（错误码 5001，与后端 mock 网关语义一致）。"""

    code = 5001


def _stage_event(stage: str, progress: int, detail: str) -> TaskEvent:
    return TaskEvent(EventType.STAGE, {"stage": stage, "progress": progress, "detail": detail})


async def _emit(task: ScanTask, stage: str, progress: int, detail: str) -> None:
    """推送阶段事件并等待配置的阶段间隔（联调可调小）。"""
    await task.publish(_stage_event(stage, progress, detail))
    await asyncio.sleep(settings.scan_stage_delay_ms / 1000)


def _mock_files(request: ScanCreateRequest) -> list[ScanFile]:
    """示例文件清单（仓库拉取能力接入前使用；全量/增量模式给不同规模）。"""
    paths = ["src/main/App.java", "src/service/UserService.java", "src/util/Strings.java"]
    if request.mode.value == "FULL":
        paths.append("src/api/Handler.java")
    return [ScanFile(path=path) for path in paths]


def _scan_batch(batch: list[ScanFile]) -> list[Finding]:
    """单批扫描产出（骨架：确定性问题，按路径散列选取级别/类别与行号）。

    TODO(C3-1)：接入真实文件拉取（git clone / 平台 API）后将本函数替换为
    review-agent（或批量 LLM）评审，输出结构化 Finding；接口签名保持不变。
    """
    findings: list[Finding] = []
    for file in batch:
        seed = sum(ord(ch) for ch in file.path)
        line = 1 + seed % 80
        findings.append(
            Finding(
                file_path=file.path,
                start_line=line,
                end_line=line,
                severity=_SEVERITY_POOL[seed % len(_SEVERITY_POOL)],
                category=_CATEGORY_POOL[seed % len(_CATEGORY_POOL)],
                title=f"扫描示例问题：{file.path}",
                message="扫描编排骨架产出的示例问题，接入真实文件拉取与模型评审后替换。",
                suggestion="接入评审 Agent 后由模型推理结果给出修改建议。",
                agent_source="scan",
            )
        )
    return findings


def _summary(files: int, findings: list[Finding]) -> str:
    return f"共扫描 {files} 个文件，发现 {len(findings)} 个问题"


async def run_scan_pipeline(task: ScanTask) -> None:
    """扫描任务编排：QUEUED → CONTEXT_BUILD → ANALYZING（分批）→ REPORTING → done/error。"""
    task.status = TaskStatus.RUNNING
    started = time.perf_counter()
    try:
        await _emit(task, "QUEUED", 5, "任务已创建，等待调度")

        if "invalid" in task.request.repository_url.lower():
            raise ScanFetchError(f"无法拉取仓库：{task.request.repository_url}")

        await _emit(task, "CONTEXT_BUILD", 20, "拉取仓库并构建知识图谱")
        files = task.request.files or _mock_files(task.request)
        await _emit(
            task,
            "CONTEXT_BUILD",
            _ANALYZE_START,
            f"文件清单就绪（{len(files)} 个文件，{task.request.mode.value} 模式）",
        )

        findings: list[Finding] = []
        total_batches = max(1, math.ceil(len(files) / BATCH_SIZE))
        for batch_index in range(total_batches):
            batch = files[batch_index * BATCH_SIZE : (batch_index + 1) * BATCH_SIZE]
            progress = _ANALYZE_START + int(
                (_ANALYZE_END - _ANALYZE_START) * (batch_index + 1) / total_batches
            )
            await _emit(
                task,
                "ANALYZING",
                progress,
                f"第 {batch_index + 1}/{total_batches} 批评审（{len(batch)} 个文件）",
            )
            findings.extend(_scan_batch(batch))

        await _emit(task, "REPORTING", 90, "汇总扫描结果")

        result = ScanResult(
            findings=findings,
            summary=_summary(len(files), findings),
            usage=Usage(
                prompt_tokens=0,
                completion_tokens=0,
                cost=0.0,
                duration_ms=int((time.perf_counter() - started) * 1000),
            ),
        )
        task.result = result
        task.status = TaskStatus.DONE
        await task.publish(TaskEvent(EventType.DONE, result.model_dump(by_alias=True)))
    except Exception as exc:  # noqa: BLE001 - 扫描任务兜底降级
        task.status = TaskStatus.ERROR
        code = getattr(exc, "code", 5001)
        await task.publish(TaskEvent(EventType.ERROR, {"code": code, "message": str(exc)}))
