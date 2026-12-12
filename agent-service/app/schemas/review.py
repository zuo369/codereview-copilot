"""评审相关 Pydantic 模型，与 shared/contracts/review.schema.json v1.0 字段一一对应。

Python 侧字段用 snake_case，序列化输出 camelCase（alias_generator），
保证与契约 JSON 无缝对接。修改本文件必须同步更新 shared/contracts/。
"""

from enum import Enum

from pydantic import BaseModel, ConfigDict, Field
from pydantic.alias_generators import to_camel


class ContractModel(BaseModel):
    """契约模型基类。"""

    model_config = ConfigDict(
        alias_generator=to_camel,
        populate_by_name=True,
        str_strip_whitespace=True,
    )


class Severity(str, Enum):
    BLOCKER = "BLOCKER"
    MAJOR = "MAJOR"
    MINOR = "MINOR"
    INFO = "INFO"


class Category(str, Enum):
    BUG = "BUG"
    SECURITY = "SECURITY"
    PERFORMANCE = "PERFORMANCE"
    MAINTAINABILITY = "MAINTAINABILITY"
    STYLE = "STYLE"


class ReviewTrigger(str, Enum):
    SELECTION = "selection"
    FILE = "file"
    SAVE = "save"
    SCAN = "scan"


class RepositoryRef(ContractModel):
    id: int
    branch: str
    commit: str


class Selection(ContractModel):
    start_line: int = Field(ge=1)
    end_line: int = Field(ge=1)


class FileContext(ContractModel):
    path: str
    language_id: str
    content: str
    selection: Selection | None = None
    diff: str | None = None


class ReviewOptions(ContractModel):
    severity_threshold: Severity = Severity.INFO
    rule_ids: list[int] = Field(default_factory=list)


class ReviewCreateRequest(ContractModel):
    trigger: ReviewTrigger
    repository: RepositoryRef
    files: list[FileContext] = Field(min_length=1, max_length=20)
    options: ReviewOptions = Field(default_factory=ReviewOptions)


class Finding(ContractModel):
    file_path: str
    start_line: int = Field(ge=1)
    end_line: int = Field(ge=1)
    severity: Severity
    category: Category
    title: str = Field(max_length=120)
    message: str
    suggestion: str
    agent_source: str


class Usage(ContractModel):
    prompt_tokens: int = Field(ge=0)
    completion_tokens: int = Field(ge=0)
    cost: float = Field(ge=0)
    duration_ms: int = Field(ge=0)


class ReviewResult(ContractModel):
    # reviewId 为后端侧概念：Agent 服务返回占位值 0，由后端转发时替换为自身 reviewId
    review_id: int
    findings: list[Finding]
    summary: str
    usage: Usage | None = None
