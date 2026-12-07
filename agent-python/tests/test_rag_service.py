"""RAG 检索测试：Fake Embedding/Qdrant 下验证排序、去重、阈值、过滤与上下文构造。"""

from collections.abc import Sequence

import pytest

from app.core.config import Settings
from app.schemas.documents import RetrievalHit
from app.schemas.rag import MAX_TOP_K
from app.services.rag import (
    RagService,
    build_snippet,
    to_rag_chunk,
)


class FakeEmbedding:
    def __init__(self) -> None:
        self.queries: list[str] = []

    def embed_query(self, text: str) -> list[float]:
        self.queries.append(text)
        return [0.1, 0.2, 0.3]


class FakeVectorStore:
    def __init__(self, hits: Sequence[RetrievalHit] | None = None) -> None:
        self.hits = list(hits or [])
        self.calls: list[dict[str, object]] = []

    def search(
        self,
        vector: Sequence[float],
        top_k: int,
        category_ids: Sequence[int] | None = None,
        score_threshold: float | None = None,
    ) -> list[RetrievalHit]:
        self.calls.append(
            {
                "vector": list(vector),
                "top_k": top_k,
                "category_ids": list(category_ids) if category_ids else None,
                "score_threshold": score_threshold,
            }
        )
        return self.hits


def _settings(**overrides: object) -> Settings:
    payload: dict[str, object] = {
        "retrieval_top_k": 4,
        "score_threshold": 0.35,
        "embedding_dimension": 8,
    }
    payload.update(overrides)
    return Settings(**payload)


def _hit(
    document_id: int = 1,
    chunk_index: int = 0,
    score: float = 0.5,
    content: str = "请先检查本机网络是否可用，再确认 VPN 客户端版本",
    title: str = "VPN 接入指南",
) -> RetrievalHit:
    return RetrievalHit(
        document_id=document_id,
        document_title=title,
        chunk_index=chunk_index,
        score=score,
        content=content,
    )


def _service(
    hits: Sequence[RetrievalHit] | None = None, **overrides: object
) -> tuple[RagService, FakeEmbedding, FakeVectorStore]:
    embedding = FakeEmbedding()
    store = FakeVectorStore(hits)
    return RagService(_settings(**overrides), embedding, store), embedding, store


def test_search_sorts_by_score_and_dedupes_same_chunk() -> None:
    service, _, _ = _service(
        [
            _hit(document_id=1, chunk_index=0, score=0.51),
            _hit(document_id=2, chunk_index=1, score=0.92),
            _hit(document_id=1, chunk_index=0, score=0.77),
        ]
    )

    hits = service.search("VPN 连不上")

    assert [(hit.document_id, hit.chunk_index) for hit in hits] == [(2, 1), (1, 0)]
    assert hits[1].score == pytest.approx(0.77)


def test_search_uses_settings_defaults_and_embeds_query() -> None:
    service, embedding, store = _service([_hit()])

    service.search("  如何更新 VPN 证书  ")

    assert embedding.queries == ["如何更新 VPN 证书"]
    assert store.calls[0]["top_k"] == 4
    assert store.calls[0]["score_threshold"] == pytest.approx(0.35)
    assert store.calls[0]["category_ids"] is None


def test_search_passes_category_filter_and_explicit_threshold() -> None:
    service, _, store = _service([_hit(score=0.8)])

    service.search("打印机离线", top_k=3, category_ids=[2, 3], score_threshold=0.6)

    assert store.calls[0]["top_k"] == 3
    assert store.calls[0]["category_ids"] == [2, 3]
    assert store.calls[0]["score_threshold"] == pytest.approx(0.6)


def test_search_clamps_top_k_to_upper_bound() -> None:
    service, _, store = _service([_hit()])

    service.search("VPN", top_k=999)

    assert store.calls[0]["top_k"] == MAX_TOP_K


def test_search_drops_hits_below_threshold() -> None:
    service, _, _ = _service([_hit(score=0.2), _hit(document_id=9, score=0.34)])

    assert service.search("VPN 无法连接") == []


def test_search_returns_empty_for_blank_query_without_calling_dependencies() -> None:
    service, embedding, store = _service([_hit()])

    assert service.search("   ") == []

    assert embedding.queries == []
    assert store.calls == []


def test_search_returns_empty_when_vector_store_has_no_hits() -> None:
    service, _, _ = _service([])

    assert service.search("离职流程") == []


def test_build_snippet_collapses_whitespace_and_truncates() -> None:
    content = "第一段说明\n\n" + "很长的处理步骤" * 60

    snippet = build_snippet(content)

    assert "\n" not in snippet
    assert snippet.endswith("…")
    assert len(snippet) <= 241


def test_to_rag_chunk_exposes_snippet_and_contract_content() -> None:
    chunk = to_rag_chunk(_hit(score=0.8123, content="请确认 VPN 客户端版本后重新登录"))

    assert chunk.document_id == 1
    assert chunk.document_title == "VPN 接入指南"
    assert chunk.chunk_index == 0
    assert chunk.snippet == "请确认 VPN 客户端版本后重新登录"
    assert chunk.content == chunk.snippet


def test_build_context_numbers_blocks_and_limits_total_size() -> None:
    long_text = "步骤说明。" * 400
    service, _, _ = _service()

    context, citations = service.build_context(
        [
            _hit(document_id=1, chunk_index=0, score=0.9, content=long_text),
            _hit(document_id=2, chunk_index=3, score=0.8, content=long_text, title="账号权限申请"),
            _hit(document_id=3, chunk_index=5, score=0.7, content=long_text, title="办公软件安装"),
        ]
    )

    assert context.startswith("[1]《VPN 接入指南》#切片0")
    assert "[2]《账号权限申请》#切片3" in context
    assert len(context) <= 4000
    assert len(citations) == 2
    assert citations[1].document_id == 2
    assert citations[1].chunk_index == 3


def test_build_context_returns_empty_when_no_hits() -> None:
    service, _, _ = _service()

    context, citations = service.build_context([])

    assert context == ""
    assert citations == []
