"""索引编排：解析 → 切片 → 向量化 → 删除旧向量 → 写入 → 回调 Java。"""

import logging
from functools import lru_cache

from app.core.config import Settings, get_settings
from app.schemas.documents import DocumentIndexMetadata, IndexResult
from app.services.callback import ParseResultCallback
from app.services.chunker import split_chunks
from app.services.embedding import EmbeddingProvider, build_embedding_provider
from app.services.parser import DocumentParseError, parse_document
from app.services.vector_store import QdrantVectorStore

logger = logging.getLogger(__name__)


class DocumentIndexService:
    """解析失败的确定性错误返回 FAILED；Embedding/Qdrant 依赖失败上抛 50302。"""

    def __init__(
        self,
        settings: Settings,
        embedding_provider: EmbeddingProvider,
        vector_store: QdrantVectorStore,
        callback: ParseResultCallback | None = None,
    ) -> None:
        self._settings = settings
        self._embedding = embedding_provider
        self._vector_store = vector_store
        self._callback = callback

    def index_document(
        self, content: bytes, doc_type: str, metadata: DocumentIndexMetadata
    ) -> IndexResult:
        try:
            text = parse_document(content, doc_type)
        except DocumentParseError as exc:
            return self._failed(metadata, str(exc))

        chunks = split_chunks(text, self._settings.chunk_size, self._settings.chunk_overlap)
        if not chunks:
            return self._failed(metadata, "文档未解析出可索引文本")

        vectors = self._embedding.embed_texts([chunk.content for chunk in chunks])
        self._vector_store.delete_document(metadata.document_id)
        self._vector_store.upsert_chunks(metadata, chunks, vectors)

        result = IndexResult(
            document_id=metadata.document_id,
            version=metadata.version,
            status="PARSED",
            chunk_count=len(chunks),
        )
        logger.info(
            "文档索引完成 documentId=%s version=%s chunks=%s",
            metadata.document_id,
            metadata.version,
            len(chunks),
        )
        self._notify(metadata, result)
        return result

    def _failed(self, metadata: DocumentIndexMetadata, reason: str) -> IndexResult:
        logger.warning(
            "文档解析失败 documentId=%s version=%s reason=%s",
            metadata.document_id,
            metadata.version,
            reason,
        )
        result = IndexResult(
            document_id=metadata.document_id,
            version=metadata.version,
            status="FAILED",
            chunk_count=0,
            parse_error=reason,
        )
        self._notify(metadata, result)
        return result

    def _notify(self, metadata: DocumentIndexMetadata, result: IndexResult) -> None:
        if self._callback is None:
            return
        self._callback.notify(
            metadata.callback_url, result, actor_user_id=metadata.uploaded_by
        )


@lru_cache(maxsize=1)
def _embedding_provider() -> EmbeddingProvider:
    return build_embedding_provider(get_settings())


@lru_cache(maxsize=1)
def _vector_store() -> QdrantVectorStore:
    return QdrantVectorStore(get_settings())


@lru_cache(maxsize=1)
def _callback() -> ParseResultCallback:
    return ParseResultCallback(get_settings())


def get_vector_store() -> QdrantVectorStore:
    return _vector_store()


def get_embedding_provider() -> EmbeddingProvider:
    return _embedding_provider()


def get_index_service() -> DocumentIndexService:
    return DocumentIndexService(
        settings=get_settings(),
        embedding_provider=_embedding_provider(),
        vector_store=_vector_store(),
        callback=_callback(),
    )
