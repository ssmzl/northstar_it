"""索引编排测试：成功路径、解析失败返回 FAILED、依赖失败上抛。"""

import pytest

from app.core.config import Settings
from app.core.errors import DependencyUnavailableError
from app.schemas.documents import DocumentIndexMetadata, IndexResult
from app.services.embedding import MockEmbeddingProvider
from app.services.indexing import DocumentIndexService


class FakeVectorStore:
    def __init__(self) -> None:
        self.operations: list[tuple[str, object]] = []
        self.fail_upsert = False

    def delete_document(self, document_id: int, version: int | None = None) -> int:
        self.operations.append(("delete", (document_id, version)))
        return 0

    def upsert_chunks(self, document, chunks, vectors) -> int:
        if self.fail_upsert:
            raise DependencyUnavailableError("向量库操作失败：写入向量")
        self.operations.append(("upsert", (document, list(chunks), list(vectors))))
        return len(chunks)


class FakeCallback:
    def __init__(self) -> None:
        self.notified: list[IndexResult] = []
        self.actors: list[int | None] = []

    def notify(
        self, callback_url: str, result: IndexResult, actor_user_id: int | None = None
    ) -> bool:
        self.notified.append(result)
        self.actors.append(actor_user_id)
        return True


def _metadata() -> DocumentIndexMetadata:
    return DocumentIndexMetadata.model_validate(
        {
            "documentId": 12,
            "title": "VPN 接入指南",
            "docType": "TXT",
            "categoryId": 3,
            "version": 1,
            "enabled": True,
            "uploadedBy": 7,
            "callbackUrl": "http://java/internal/v1/parse-result",
        }
    )


def _service(store: FakeVectorStore, callback: FakeCallback) -> DocumentIndexService:
    return DocumentIndexService(
        settings=Settings(chunk_size=80, chunk_overlap=10, embedding_dimension=16),
        embedding_provider=MockEmbeddingProvider(dimension=16),
        vector_store=store,  # type: ignore[arg-type]
        callback=callback,  # type: ignore[arg-type]
    )


def test_index_document_parses_chunks_embeds_and_upserts() -> None:
    store = FakeVectorStore()
    callback = FakeCallback()

    result = _service(store, callback).index_document(
        "VPN 无法连接时请检查网络策略，必要时重启客户端。".encode("utf-8"),
        "TXT",
        _metadata(),
    )

    assert result.status == "PARSED"
    assert result.chunk_count >= 1
    assert result.parse_error is None
    assert [operation for operation, _ in store.operations] == ["delete", "upsert"]
    _, (document, chunks, vectors) = store.operations[1]
    assert len(chunks) == len(vectors) == result.chunk_count
    assert all(len(vector) == 16 for vector in vectors)
    assert callback.notified[0].status == "PARSED"


def test_index_document_returns_failed_for_blank_file() -> None:
    store = FakeVectorStore()
    callback = FakeCallback()

    result = _service(store, callback).index_document(b"   \n\n ", "TXT", _metadata())

    assert result.status == "FAILED"
    assert result.chunk_count == 0
    assert result.parse_error
    assert store.operations == []
    assert callback.notified[0].status == "FAILED"


def test_index_document_propagates_dependency_failure() -> None:
    store = FakeVectorStore()
    store.fail_upsert = True
    callback = FakeCallback()

    with pytest.raises(DependencyUnavailableError):
        _service(store, callback).index_document(
            "VPN 客户端证书过期".encode("utf-8"), "TXT", _metadata()
        )

    assert callback.notified == []
