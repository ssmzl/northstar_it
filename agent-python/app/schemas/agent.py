"""Agent 工作流运行请求/响应模型：请求字段与 Java PythonAgentRunRequest 对齐。"""

from typing import Any, Literal
from urllib.parse import urlparse

from pydantic import Field, field_validator

from app.schemas.chat import ChatUserContext
from app.schemas.common import CamelModel

WorkflowCode = Literal["it_chat", "it_triage"]

WORKFLOW_VERSION = 1
MAX_RUN_NO_LENGTH = 40
MAX_TIMEOUT_SECONDS = 600
MAX_CALLBACK_URL_LENGTH = 500

STATUS_PENDING = "PENDING"
STATUS_RUNNING = "RUNNING"
STATUS_SUCCESS = "SUCCESS"
STATUS_FAILED = "FAILED"
STATUS_TIMEOUT = "TIMEOUT"


class AgentRunRequest(CamelModel):
    workflow_code: WorkflowCode
    input: dict[str, Any] = Field(default_factory=dict)
    user_context: ChatUserContext
    trace_id: str = Field(default="", max_length=64)
    run_no: str = Field(min_length=1, max_length=MAX_RUN_NO_LENGTH)
    callback_url: str = Field(default="", max_length=MAX_CALLBACK_URL_LENGTH)
    timeout_seconds: int | None = Field(default=None, ge=1, le=MAX_TIMEOUT_SECONDS)

    @field_validator("callback_url")
    @classmethod
    def _check_callback_url(cls, value: str) -> str:
        candidate = (value or "").strip()
        if not candidate:
            return ""
        parsed = urlparse(candidate)
        if parsed.scheme not in ("http", "https") or not parsed.netloc:
            raise ValueError("callbackUrl 必须是 http/https 绝对地址")
        if parsed.username or parsed.password:
            raise ValueError("callbackUrl 不允许包含用户信息")
        return candidate


class AgentRunResponse(CamelModel):
    """立即返回的受理结果：真正的执行与回写由后台任务完成。"""

    run_no: str
    status: str = STATUS_PENDING
