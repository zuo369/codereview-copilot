"""扫描任务 Pydantic 模型（C3-1，对齐 server 侧 scan 模块与契约 Finding）。

字段 snake_case、序列化 camelCase（与 review 模型一致），
内部接口见 internal.py 的 /scans 端点。
"""

from enum import Enum

from pydantic import Field

from .review import ContractModel, Finding, Usage


class ScanMode(str, Enum):
    INCREMENTAL = "INCREMENTAL"
    FULL = "FULL"


class ScanFile(ContractModel):
    """扫描文件（联调可选：后端未传文件时骨架按示例清单扫描）。"""

    path: str
    content: str = ""
    language_id: str = "plaintext"


class ScanCreateRequest(ContractModel):
    repository_url: str = Field(min_length=1)
    branch: str = "main"
    mode: ScanMode = ScanMode.INCREMENTAL
    files: list[ScanFile] = Field(default_factory=list)


class ScanResult(ContractModel):
    # scanId 为后端侧概念：Agent 服务返回占位值 0，由后端转发时替换（与 ReviewResult.reviewId 同理）
    scan_id: int = 0
    findings: list[Finding] = Field(default_factory=list)
    summary: str
    usage: Usage | None = None
