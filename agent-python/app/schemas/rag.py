"""RAG 检索请求/响应模型（JSON 字段 camelCase，与 Java 侧契约一致）。"""

from pydantic import Field, field_validator

from app.schemas.common import CamelModel

SNIPPET_MAX_LENGTH = 240
MAX_TOP_K = 20
MAX_QUERY_LENGTH = 500
MAX_CATEGORY_IDS = 50


class RagSearchRequest(CamelModel):
    query: str = Field(min_length=1, max_length=MAX_QUERY_LENGTH)
    top_k: int = Field(default=5, ge=1, le=MAX_TOP_K)
    category_ids: list[int] | None = None
    score_threshold: float | None = Field(default=None, ge=0, le=1)

    @field_validator("query")
    @classmethod
    def _check_query(cls, value: str) -> str:
        stripped = value.strip()
        if not stripped:
            raise ValueError("query 不能为空")
        return stripped

    @field_validator("category_ids")
    @classmethod
    def _check_category_ids(cls, value: list[int] | None) -> list[int] | None:
        if value is None:
            return None
        cleaned = list(dict.fromkeys(value))
        if any(item < 1 for item in cleaned):
            raise ValueError("categoryIds 必须为正整数")
        if len(cleaned) > MAX_CATEGORY_IDS:
            raise ValueError(f"categoryIds 最多 {MAX_CATEGORY_IDS} 个")
        return cleaned


class RagChunk(CamelModel):
    """检索命中切片：snippet 为展示用截断文本，content 与 Java 契约同名并取相同内容。"""

    document_id: int
    document_title: str
    chunk_index: int
    score: float
    snippet: str
    content: str


class RagCitation(CamelModel):
    """回答引用来源，字段与 Java PythonCitation 一致。"""

    document_id: int
    document_title: str
    chunk_index: int
    score: float


class RagSearchData(CamelModel):
    chunks: list[RagChunk] = Field(default_factory=list)
