"""RAG 检索服务：查询向量化 → 向量库检索 → 去重排序 → 上下文与引用构造。"""

import logging
import re
from collections.abc import Sequence
from functools import lru_cache

from app.core.config import Settings, get_settings
from app.schemas.documents import RetrievalHit
from app.schemas.rag import MAX_TOP_K, SNIPPET_MAX_LENGTH, RagChunk, RagCitation
from app.services.embedding import EmbeddingProvider
from app.services.indexing import get_embedding_provider, get_vector_store
from app.services.vector_store import QdrantVectorStore

logger = logging.getLogger(__name__)

_CONTEXT_MAX_CHARS = 4000
_WHITESPACE_PATTERN = re.compile(r"\s+")


class RagService:
    """检索结果只暴露切片正文，不返回文件路径等内部信息；无命中返回空列表。"""

    def __init__(
        self,
        settings: Settings,
        embedding_provider: EmbeddingProvider,
        vector_store: QdrantVectorStore,
    ) -> None:
        self._settings = settings
        self._embedding = embedding_provider
        self._vector_store = vector_store

    def search(
        self,
        query: str,
        top_k: int | None = None,
        category_ids: Sequence[int] | None = None,
        score_threshold: float | None = None,
    ) -> list[RetrievalHit]:
        """按相似度降序返回去重后的命中切片；阈值默认取配置。"""
        text = (query or "").strip()
        if not text:
            return []
        limit = self._settings.retrieval_top_k if top_k is None else top_k
        limit = max(1, min(limit, MAX_TOP_K))
        threshold = (
            self._settings.score_threshold
            if score_threshold is None
            else score_threshold
        )
        vector = self._embedding.embed_query(text)
        hits = self._vector_store.search(
            vector,
            top_k=limit,
            category_ids=list(category_ids) if category_ids else None,
            score_threshold=threshold,
        )
        results = self._dedupe(hits, threshold)
        logger.info("知识检索完成 hits=%s topK=%s", len(results), limit)
        return results

    def build_context(
        self, hits: Sequence[RetrievalHit]
    ) -> tuple[str, list[RagCitation]]:
        """构造带编号的上下文块与引用列表，上下文总量不超过约 4000 字。"""
        blocks: list[str] = []
        citations: list[RagCitation] = []
        used = 0
        for index, hit in enumerate(hits, start=1):
            content = _collapse(hit.content)
            header = f"[{index}]《{hit.document_title or '未命名文档'}》#切片{hit.chunk_index}"
            remaining = _CONTEXT_MAX_CHARS - used - len(header) - 1
            if remaining <= 0:
                break
            body = content
            if len(body) > remaining:
                body = body[: max(0, remaining - 1)].rstrip() + "…"
            block = f"{header}\n{body}"
            blocks.append(block)
            used += len(block) + 1
            citations.append(
                RagCitation(
                    document_id=hit.document_id,
                    document_title=hit.document_title,
                    chunk_index=hit.chunk_index,
                    score=hit.score,
                )
            )
        return "\n".join(blocks), citations

    @staticmethod
    def _dedupe(
        hits: Sequence[RetrievalHit], score_threshold: float
    ) -> list[RetrievalHit]:
        best: dict[tuple[int, int], RetrievalHit] = {}
        for hit in hits:
            if hit.score < score_threshold:
                continue
            key = (hit.document_id, hit.chunk_index)
            existing = best.get(key)
            if existing is None or hit.score > existing.score:
                best[key] = hit
        return sorted(best.values(), key=lambda item: item.score, reverse=True)


def build_snippet(content: str, max_length: int = SNIPPET_MAX_LENGTH) -> str:
    """截断为展示用片段：折叠空白，超长补省略号。"""
    collapsed = _collapse(content)
    if len(collapsed) <= max_length:
        return collapsed
    return collapsed[:max_length].rstrip() + "…"


def to_rag_chunk(hit: RetrievalHit) -> RagChunk:
    snippet = build_snippet(hit.content)
    return RagChunk(
        document_id=hit.document_id,
        document_title=hit.document_title,
        chunk_index=hit.chunk_index,
        score=hit.score,
        snippet=snippet,
        content=snippet,
    )


def _collapse(text: str) -> str:
    return _WHITESPACE_PATTERN.sub(" ", text or "").strip()


@lru_cache(maxsize=1)
def get_rag_service() -> RagService:
    return RagService(
        settings=get_settings(),
        embedding_provider=get_embedding_provider(),
        vector_store=get_vector_store(),
    )
