"""AI 对话请求/响应模型：字段与 Java PythonChatRequest/PythonChatResponse 逐字对齐。"""

from typing import Literal

from pydantic import Field, field_validator

from app.schemas.common import CamelModel
from app.schemas.rag import MAX_QUERY_LENGTH

MAX_MESSAGES = 20
MAX_MESSAGE_LENGTH = 4000
MAX_ROLE_CODES = 20
MAX_REAL_NAME_LENGTH = 64
MAX_DEPARTMENT_NAME_LENGTH = 128

ChatRole = Literal["user", "assistant"]
ChatMode = Literal["AUTO", "KNOWLEDGE_QA", "TICKET_ASSIST"]


class ChatMessage(CamelModel):
    role: ChatRole
    content: str = Field(min_length=1, max_length=MAX_MESSAGE_LENGTH)

    @field_validator("content")
    @classmethod
    def _check_content(cls, value: str) -> str:
        stripped = value.strip()
        if not stripped:
            raise ValueError("content 不能为空")
        return stripped


class ChatUserContext(CamelModel):
    """最小用户上下文：只含展示所需字段，不含联系方式与权限明细。"""

    user_id: int = Field(ge=1)
    real_name: str = Field(default="", max_length=MAX_REAL_NAME_LENGTH)
    department_name: str = Field(default="", max_length=MAX_DEPARTMENT_NAME_LENGTH)
    role_codes: list[str] = Field(default_factory=list, max_length=MAX_ROLE_CODES)


class ChatRequest(CamelModel):
    conversation_id: int | None = Field(default=None, ge=1)
    messages: list[ChatMessage] = Field(min_length=1, max_length=MAX_MESSAGES)
    user_context: ChatUserContext
    ticket_id: int | None = Field(default=None, ge=1)
    mode: ChatMode = "AUTO"
    trace_id: str = Field(default="", max_length=64)
    run_no: str = Field(default="", max_length=40)

    @field_validator("messages")
    @classmethod
    def _check_messages(cls, value: list[ChatMessage]) -> list[ChatMessage]:
        if not value:
            raise ValueError("messages 不能为空")
        if len(value[-1].content) > MAX_QUERY_LENGTH * 4:
            raise ValueError("最新一条消息过长")
        return value


class ChatCitation(CamelModel):
    """回答引用来源，字段与 Java PythonCitation 一致。"""

    document_id: int
    document_title: str
    chunk_index: int
    score: float


class TokenUsage(CamelModel):
    """Token 用量；供应商未返回时为估算值，字段与 Java PythonTokenUsage 一致。"""

    prompt: int = Field(default=0, ge=0)
    completion: int = Field(default=0, ge=0)


class ChatStep(CamelModel):
    """工作流节点执行明细（不含提示词），字段与 Java PythonChatStep 一致。"""

    node_name: str
    node_type: str
    seq: int = Field(default=0, ge=0)
    status: str
    duration_ms: int = Field(default=0, ge=0)
    token_usage: int = Field(default=0, ge=0)


class ChatResponse(CamelModel):
    """同步/流式共用的回答结果；degraded=true 表示走了降级路径。"""

    content: str
    citations: list[ChatCitation] = Field(default_factory=list)
    model_name: str = ""
    latency_ms: int = Field(default=0, ge=0)
    degraded: bool = False
    token_usage: TokenUsage = Field(default_factory=TokenUsage)
    steps: list[ChatStep] = Field(default_factory=list)
