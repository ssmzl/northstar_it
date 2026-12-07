"""Qdrant 向量库封装：集合自举、写入、删除、启停与检索。"""

import logging
import uuid
from collections.abc import Callable, Sequence
from datetime import datetime, timezone
from typing import TypeVar

import httpx
from qdrant_client import QdrantClient
from qdrant_client.models import (
    Distance,
    FieldCondition,
    Filter,
    FilterSelector,
    MatchAny,
    MatchValue,
    PayloadSchemaType,
    PointStruct,
    ScoredPoint,
    VectorParams,
)

from app.core.config import Settings
from app.core.errors import DependencyUnavailableError, InternalError
from app.schemas.documents import DocumentIndexMetadata, RetrievalHit, TextChunk

logger = logging.getLogger(__name__)

_T = TypeVar("_T")

POINT_NAMESPACE = uuid.NAMESPACE_URL
_PROBE_TIMEOUT_SECONDS = 1.0
_PAYLOAD_INDEXES: tuple[tuple[str, PayloadSchemaType], ...] = (
    ("documentId", PayloadSchemaType.INTEGER),
    ("categoryId", PayloadSchemaType.INTEGER),
    ("enabled", PayloadSchemaType.BOOL),
)


class QdrantVectorStore:
    """知识切片向量库；所有 qdrant 异常统一转成依赖不可用异常。"""

    def __init__(self, settings: Settings, client: QdrantClient | None = None) -> None:
        self._collection = settings.qdrant_collection
        self._dimension = settings.embedding_dimension
        self._client = client or QdrantClient(
            url=settings.qdrant_url,
            api_key=settings.qdrant_api_key or None,
            timeout=int(settings.qdrant_timeout_seconds),
            check_compatibility=False,
        )
        self._collection_ready = False

    @property
    def collection_name(self) -> str:
        return self._collection

    def ensure_collection(self) -> None:
        if self._collection_ready:
            return
        if not self._collection_exists():
            self._call(
                "创建集合",
                lambda: self._client.create_collection(
                    collection_name=self._collection,
                    vectors_config=VectorParams(size=self._dimension, distance=Distance.COSINE),
                ),
            )
        for field_name, schema in _PAYLOAD_INDEXES:
            try:
                self._call(
                    f"创建 {field_name} 索引",
                    lambda field_name=field_name, schema=schema: self._client.create_payload_index(
                        collection_name=self._collection,
                        field_name=field_name,
                        field_schema=schema,
                        wait=True,
                    ),
                )
            except DependencyUnavailableError:
                logger.warning("Qdrant payload 索引 %s 创建失败，检索将退化为全量过滤", field_name)
        self._collection_ready = True

    def upsert_chunks(
        self,
        document: DocumentIndexMetadata,
        chunks: Sequence[TextChunk],
        vectors: Sequence[Sequence[float]],
    ) -> int:
        if len(chunks) != len(vectors):
            raise InternalError("切片与向量数量不一致，无法写入向量库")
        if not chunks:
            return 0
        self.ensure_collection()
        created_at = datetime.now(timezone.utc).isoformat()
        points = [
            PointStruct(
                id=self.point_id(document.document_id, document.version, chunk.chunk_index),
                vector=list(vector),
                payload={
                    "documentId": document.document_id,
                    "documentTitle": document.title,
                    "docType": document.doc_type,
                    "categoryId": document.category_id,
                    "version": document.version,
                    "chunkIndex": chunk.chunk_index,
                    "content": chunk.content,
                    "enabled": document.enabled,
                    "createdAt": created_at,
                },
            )
            for chunk, vector in zip(chunks, vectors)
        ]
        self._call(
            "写入向量",
            lambda: self._client.upsert(
                collection_name=self._collection, points=points, wait=True
            ),
        )
        return len(points)

    def delete_document(self, document_id: int, version: int | None = None) -> int:
        """删除指定文档的向量；version 为空时删除该文档所有版本。"""
        if not self._collection_exists():
            return 0
        document_filter = self._document_filter(document_id, version)
        removed = self._count(document_filter)
        self._call(
            "删除向量",
            lambda: self._client.delete(
                collection_name=self._collection,
                points_selector=FilterSelector(filter=document_filter),
                wait=True,
            ),
        )
        return removed

    def set_enabled(self, document_id: int, enabled: bool) -> int:
        """同步启停状态到 payload，返回受影响的切片数量。"""
        if not self._collection_exists():
            return 0
        document_filter = self._document_filter(document_id, None)
        affected = self._count(document_filter)
        if affected == 0:
            return 0
        self._call(
            "更新启停状态",
            lambda: self._client.set_payload(
                collection_name=self._collection,
                payload={"enabled": enabled},
                points=FilterSelector(filter=document_filter),
                wait=True,
            ),
        )
        return affected

    def search(
        self,
        vector: Sequence[float],
        top_k: int,
        category_ids: Sequence[int] | None = None,
        score_threshold: float | None = None,
    ) -> list[RetrievalHit]:
        if top_k <= 0:
            return []
        if not self._collection_exists():
            return []
        query_filter = self._search_filter(category_ids)
        response = self._call(
            "检索向量",
            lambda: self._client.query_points(
                collection_name=self._collection,
                query=list(vector),
                query_filter=query_filter,
                limit=top_k,
                score_threshold=score_threshold,
                with_payload=True,
            ),
        )
        hits: list[RetrievalHit] = []
        for point in getattr(response, "points", []) or []:
            hit = self._to_hit(point)
            if hit is not None:
                hits.append(hit)
        return hits

    @staticmethod
    def point_id(document_id: int, version: int, chunk_index: int) -> str:
        return str(uuid.uuid5(POINT_NAMESPACE, f"{document_id}:{version}:{chunk_index}"))

    @staticmethod
    def _document_filter(document_id: int, version: int | None) -> Filter:
        must = [FieldCondition(key="documentId", match=MatchValue(value=document_id))]
        if version is not None:
            must.append(FieldCondition(key="version", match=MatchValue(value=version)))
        return Filter(must=must)

    @staticmethod
    def _search_filter(category_ids: Sequence[int] | None) -> Filter:
        must = [FieldCondition(key="enabled", match=MatchValue(value=True))]
        ids = [int(category_id) for category_id in category_ids] if category_ids else []
        should = [FieldCondition(key="categoryId", match=MatchAny(any=ids))] if ids else None
        return Filter(must=must, should=should)

    @staticmethod
    def _to_hit(point: ScoredPoint) -> RetrievalHit | None:
        payload = point.payload or {}
        document_id = payload.get("documentId")
        content = payload.get("content")
        if not isinstance(document_id, int) or not isinstance(content, str) or not content:
            return None
        chunk_index = payload.get("chunkIndex")
        return RetrievalHit(
            document_id=document_id,
            document_title=str(payload.get("documentTitle") or ""),
            chunk_index=int(chunk_index) if isinstance(chunk_index, int) else 0,
            score=float(point.score or 0.0),
            content=content,
        )

    def _collection_exists(self) -> bool:
        return bool(
            self._call("检查集合", lambda: self._client.collection_exists(self._collection))
        )

    def _count(self, document_filter: Filter) -> int:
        result = self._call(
            "统计向量",
            lambda: self._client.count(
                collection_name=self._collection, count_filter=document_filter, exact=True
            ),
        )
        return int(getattr(result, "count", 0))

    def _call(self, action: str, operation: Callable[[], _T]) -> _T:
        try:
            return operation()
        except DependencyUnavailableError:
            raise
        except Exception as exc:
            logger.warning("Qdrant %s失败：%s: %s", action, type(exc).__name__, str(exc)[:200])
            raise DependencyUnavailableError(f"向量库操作失败：{action}") from exc


def probe_qdrant(settings: Settings) -> bool:
    """健康检查用 REST 探活（1 秒超时），任何异常都视为不可达。"""
    base_url = (settings.qdrant_url or "").strip().rstrip("/")
    if not base_url:
        return False
    headers = {"api-key": settings.qdrant_api_key} if settings.qdrant_api_key else None
    try:
        response = httpx.get(
            f"{base_url}/collections", headers=headers, timeout=_PROBE_TIMEOUT_SECONDS
        )
        return response.status_code < 400
    except Exception as exc:
        logger.info("Qdrant 探活失败：%s", type(exc).__name__)
        return False
