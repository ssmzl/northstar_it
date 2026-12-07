"""向量库测试：用 Fake client 校验集合自举、payload、过滤与异常映射。"""

import uuid
from types import SimpleNamespace

import pytest

from app.core.config import Settings
from app.core.errors import DependencyUnavailableError, InternalError
from app.schemas.documents import DocumentIndexMetadata, TextChunk
from app.services.vector_store import QdrantVectorStore


class FakeQdrantClient:
    def __init__(self, collection_exists: bool = False, count: int = 3) -> None:
        self.exists = collection_exists
        self.count_value = count
        self.created_collections: list[tuple[str, object]] = []
        self.payload_indexes: list[tuple[str, object]] = []
        self.upserted: list[list[object]] = []
        self.deleted: list[object] = []
        self.payload_updates: list[tuple[dict[str, object], object]] = []
        self.query_calls: list[dict[str, object]] = []
        self.points: list[object] = []
        self.fail_with: Exception | None = None

    def _guard(self) -> None:
        if self.fail_with is not None:
            raise self.fail_with

    def collection_exists(self, collection_name: str) -> bool:
        self._guard()
        return self.exists

    def create_collection(self, collection_name: str, vectors_config: object) -> bool:
        self._guard()
        self.created_collections.append((collection_name, vectors_config))
        self.exists = True
        return True

    def create_payload_index(
        self, collection_name: str, field_name: str, field_schema: object, wait: bool = True
    ) -> object:
        self._guard()
        self.payload_indexes.append((field_name, field_schema))
        return SimpleNamespace(status="completed")

    def upsert(self, collection_name: str, points: list[object], wait: bool = True) -> object:
        self._guard()
        self.upserted.append(points)
        return SimpleNamespace(status="completed")

    def delete(self, collection_name: str, points_selector: object, wait: bool = True) -> object:
        self._guard()
        self.deleted.append(points_selector)
        return SimpleNamespace(status="completed")

    def count(self, collection_name: str, count_filter: object, exact: bool = True) -> object:
        self._guard()
        return SimpleNamespace(count=self.count_value)

    def set_payload(
        self, collection_name: str, payload: dict[str, object], points: object, wait: bool = True
    ) -> object:
        self._guard()
        self.payload_updates.append((payload, points))
        return SimpleNamespace(status="completed")

    def query_points(self, **kwargs: object) -> object:
        self._guard()
        self.query_calls.append(kwargs)
        return SimpleNamespace(points=self.points)


def _settings() -> Settings:
    return Settings(embedding_dimension=8, qdrant_collection="northstar_test")


def _metadata(**overrides: object) -> DocumentIndexMetadata:
    payload = {
        "document_id": 42,
        "title": "VPN 接入指南",
        "doc_type": "MD",
        "category_id": 7,
        "version": 2,
        "enabled": True,
    }
    payload.update(overrides)
    return DocumentIndexMetadata.model_validate(payload)


def test_ensure_collection_creates_cosine_collection_and_indexes() -> None:
    client = FakeQdrantClient(collection_exists=False)
    store = QdrantVectorStore(_settings(), client=client)

    store.ensure_collection()
    store.ensure_collection()

    assert len(client.created_collections) == 1
    collection_name, vectors_config = client.created_collections[0]
    assert collection_name == "northstar_test"
    assert vectors_config.size == 8
    assert vectors_config.distance == "Cosine"
    assert [name for name, _ in client.payload_indexes] == [
        "documentId",
        "categoryId",
        "enabled",
    ]


def test_upsert_chunks_writes_payload_and_stable_point_ids() -> None:
    client = FakeQdrantClient(collection_exists=True)
    store = QdrantVectorStore(_settings(), client=client)
    chunks = [TextChunk(chunk_index=0, content="第一段"), TextChunk(chunk_index=1, content="第二段")]

    written = store.upsert_chunks(_metadata(), chunks, [[0.1] * 8, [0.2] * 8])

    assert written == 2
    points = client.upserted[0]
    first = points[0]
    assert first.id == str(uuid.uuid5(uuid.NAMESPACE_URL, "42:2:0"))
    assert points[1].id == str(uuid.uuid5(uuid.NAMESPACE_URL, "42:2:1"))
    assert first.payload["documentId"] == 42
    assert first.payload["documentTitle"] == "VPN 接入指南"
    assert first.payload["docType"] == "MD"
    assert first.payload["categoryId"] == 7
    assert first.payload["version"] == 2
    assert first.payload["chunkIndex"] == 0
    assert first.payload["content"] == "第一段"
    assert first.payload["enabled"] is True
    assert isinstance(first.payload["createdAt"], str)


def test_upsert_rejects_mismatched_vector_count() -> None:
    store = QdrantVectorStore(_settings(), client=FakeQdrantClient(collection_exists=True))

    with pytest.raises(InternalError):
        store.upsert_chunks(_metadata(), [TextChunk(chunk_index=0, content="内容")], [])


def test_delete_document_filters_by_document_and_optional_version() -> None:
    client = FakeQdrantClient(collection_exists=True, count=4)
    store = QdrantVectorStore(_settings(), client=client)

    assert store.delete_document(42) == 4
    delete_all = client.deleted[0].filter.must
    assert len(delete_all) == 1
    assert delete_all[0].key == "documentId"
    assert delete_all[0].match.value == 42

    assert store.delete_document(42, version=2) == 4
    delete_version = client.deleted[1].filter.must
    assert len(delete_version) == 2
    assert delete_version[1].key == "version"
    assert delete_version[1].match.value == 2


def test_delete_document_returns_zero_when_collection_missing() -> None:
    client = FakeQdrantClient(collection_exists=False)
    store = QdrantVectorStore(_settings(), client=client)

    assert store.delete_document(42) == 0
    assert client.deleted == []


def test_set_enabled_updates_payload_only_when_points_exist() -> None:
    client = FakeQdrantClient(collection_exists=True, count=5)
    store = QdrantVectorStore(_settings(), client=client)

    assert store.set_enabled(42, False) == 5
    payload, selector = client.payload_updates[0]
    assert payload == {"enabled": False}
    assert selector.filter.must[0].match.value == 42

    empty_client = FakeQdrantClient(collection_exists=True, count=0)
    empty_store = QdrantVectorStore(_settings(), client=empty_client)
    assert empty_store.set_enabled(42, False) == 0
    assert empty_client.payload_updates == []


def test_search_filters_enabled_and_category() -> None:
    client = FakeQdrantClient(collection_exists=True)
    client.points = [
        SimpleNamespace(
            score=0.82,
            payload={
                "documentId": 42,
                "documentTitle": "VPN 接入指南",
                "chunkIndex": 3,
                "content": "请更新 VPN 客户端证书",
                "enabled": True,
            },
        ),
        SimpleNamespace(score=0.5, payload={"documentId": 43, "content": ""}),
    ]
    store = QdrantVectorStore(_settings(), client=client)

    hits = store.search([0.1] * 8, top_k=5, category_ids=[7, 9], score_threshold=0.3)

    assert len(hits) == 1
    assert hits[0].document_id == 42
    assert hits[0].document_title == "VPN 接入指南"
    assert hits[0].chunk_index == 3
    assert hits[0].score == pytest.approx(0.82)
    assert hits[0].content == "请更新 VPN 客户端证书"

    call = client.query_calls[0]
    assert call["limit"] == 5
    assert call["score_threshold"] == 0.3
    filter_spec = call["query_filter"]
    assert [condition.key for condition in filter_spec.must] == ["enabled"]
    assert filter_spec.must[0].match.value is True
    assert filter_spec.should[0].key == "categoryId"
    assert filter_spec.should[0].match.any == [7, 9]


def test_search_without_category_has_no_should_clause() -> None:
    client = FakeQdrantClient(collection_exists=True)
    store = QdrantVectorStore(_settings(), client=client)

    store.search([0.1] * 8, top_k=3)

    filter_spec = client.query_calls[0]["query_filter"]
    assert filter_spec.should is None


def test_client_errors_become_dependency_errors() -> None:
    client = FakeQdrantClient(collection_exists=True)
    client.fail_with = RuntimeError("connection refused")
    store = QdrantVectorStore(_settings(), client=client)

    with pytest.raises(DependencyUnavailableError):
        store.search([0.1] * 8, top_k=3)
