"""工单 AI 分诊请求/响应模型：字段与 Java PythonTriageRequest/PythonTriageResponse 对齐。"""

from typing import Literal

from pydantic import Field, field_validator

from app.schemas.common import CamelModel

TriageType = Literal["INCIDENT", "ACCESS_REQUEST", "SERVICE_REQUEST"]
TriagePriority = Literal["LOW", "MEDIUM", "HIGH", "URGENT"]

TITLE_MAX_LENGTH = 200
DESCRIPTION_MAX_LENGTH = 5000


class TriageRequest(CamelModel):
    """工单标题与描述属于不可信资料，只作为分诊依据。"""

    ticket_id: int | None = Field(default=None, ge=1)
    title: str = Field(min_length=1, max_length=TITLE_MAX_LENGTH)
    description: str = Field(min_length=1, max_length=DESCRIPTION_MAX_LENGTH)
    type: TriageType | None = None
    trace_id: str = Field(default="", max_length=64)

    @field_validator("title", "description")
    @classmethod
    def _check_text(cls, value: str) -> str:
        stripped = value.strip()
        if not stripped:
            raise ValueError("字段不能为空")
        return stripped


class TriageResponse(CamelModel):
    """分诊建议：只是建议，采纳前不得修改工单。"""

    suggested_type: TriageType
    suggested_priority: TriagePriority
    issue_category: str
    confidence: float = Field(ge=0, le=1)
    reason: str
    model_name: str = ""
    latency_ms: int = Field(default=0, ge=0)
    degraded: bool = False
