"""知识文档索引与检索相关的请求/响应模型（JSON 字段 camelCase）。"""

from typing import Literal
from urllib.parse import urlparse

from pydantic import Field, field_validator

from app.schemas.common import CamelModel

DOC_TYPES: frozenset[str] = frozenset({"PDF", "DOCX", "TXT", "MD"})

_EXTENSION_TO_DOC_TYPE: dict[str, str] = {
    ".pdf": "PDF",
    ".docx": "DOCX",
    ".txt": "TXT",
    ".md": "MD",
    ".markdown": "MD",
}


def normalize_doc_type(value: str) -> str:
    normalized = value.strip().upper()
    if normalized == "MARKDOWN":
        normalized = "MD"
    if normalized not in DOC_TYPES:
        raise ValueError("docType 仅支持 PDF/DOCX/TXT/MD")
    return normalized


def doc_type_from_filename(filename: str) -> str | None:
    """按扩展名推断文档类型，未知扩展名返回 None（由调用方判定是否拒绝）。"""
    lowered = filename.strip().lower()
    dot_index = lowered.rfind(".")
    if dot_index < 0:
        return None
    return _EXTENSION_TO_DOC_TYPE.get(lowered[dot_index:])


class DocumentIndexMetadata(CamelModel):
    document_id: int = Field(ge=1)
    title: str = Field(min_length=1, max_length=255)
    doc_type: str
    category_id: int | None = Field(default=None, ge=1)
    version: int = Field(default=0, ge=0)
    enabled: bool = True
    # 上传人：解析结果回写时作为 X-Actor-User-Id，供 Java 内部过滤链校验操作人
    uploaded_by: int | None = Field(default=None, ge=1)
    callback_url: str = ""

    @field_validator("doc_type")
    @classmethod
    def _check_doc_type(cls, value: str) -> str:
        return normalize_doc_type(value)

    @field_validator("title")
    @classmethod
    def _strip_title(cls, value: str) -> str:
        stripped = value.strip()
        if not stripped:
            raise ValueError("title 不能为空")
        return stripped

    @field_validator("callback_url")
    @classmethod
    def _check_callback_url(cls, value: str) -> str:
        candidate = value.strip()
        if not candidate:
            return ""
        parsed = urlparse(candidate)
        if parsed.scheme not in ("http", "https") or not parsed.netloc:
            raise ValueError("callbackUrl 必须是 http/https 绝对地址")
        return candidate


class TextChunk(CamelModel):
    chunk_index: int = Field(ge=0)
    content: str = Field(min_length=1)


class IndexResult(CamelModel):
    document_id: int
    version: int
    status: Literal["PARSED", "FAILED"]
    chunk_count: int = Field(default=0, ge=0)
    parse_error: str | None = None


class DocumentEnabledRequest(CamelModel):
    enabled: bool


class DocumentEnabledResult(CamelModel):
    document_id: int
    enabled: bool
    updated: int = Field(default=0, ge=0)


class DocumentDeleteResult(CamelModel):
    document_id: int
    version: int | None = None
    deleted: bool


class RetrievalHit(CamelModel):
    document_id: int
    document_title: str
    chunk_index: int
    score: float
    content: str
