"""索引接口测试：参数校验、确定性失败与依赖覆盖。"""

import json
from collections.abc import Iterator

import pytest
from fastapi.testclient import TestClient

from app.api.routes import documents as documents_route
from app.core.config import Settings
from app.main import app
from app.schemas.documents import DocumentIndexMetadata, IndexResult

client = TestClient(app)

_VALID_METADATA = {
    "documentId": 12,
    "title": "VPN 接入指南",
    "docType": "MD",
    "categoryId": 3,
    "version": 1,
    "enabled": True,
    "callbackUrl": "",
}


class FakeIndexService:
    def __init__(self) -> None:
        self.calls: list[tuple[bytes, str, DocumentIndexMetadata]] = []
        self.failure: str | None = None

    def index_document(
        self, content: bytes, doc_type: str, metadata: DocumentIndexMetadata
    ) -> IndexResult:
        self.calls.append((content, doc_type, metadata))
        if self.failure:
            return IndexResult(
                document_id=metadata.document_id,
                version=metadata.version,
                status="FAILED",
                parse_error=self.failure,
            )
        return IndexResult(
            document_id=metadata.document_id,
            version=metadata.version,
            status="PARSED",
            chunk_count=2,
        )


class FakeVectorStore:
    def __init__(self) -> None:
        self.enabled_calls: list[tuple[int, bool]] = []
        self.delete_calls: list[tuple[int, int | None]] = []
        self.affected = 4
        self.removed = 4

    def set_enabled(self, document_id: int, enabled: bool) -> int:
        self.enabled_calls.append((document_id, enabled))
        return self.affected

    def delete_document(self, document_id: int, version: int | None = None) -> int:
        self.delete_calls.append((document_id, version))
        return self.removed


@pytest.fixture(autouse=True)
def _override_dependencies() -> Iterator[tuple[FakeIndexService, FakeVectorStore]]:
    index_service = FakeIndexService()
    store = FakeVectorStore()
    app.dependency_overrides[documents_route.get_index_service] = lambda: index_service
    app.dependency_overrides[documents_route.get_vector_store] = lambda: store
    try:
        yield index_service, store
    finally:
        app.dependency_overrides.clear()


def _post_index(
    filename: str,
    content: bytes,
    metadata: dict[str, object] | None = None,
) -> object:
    return client.post(
        "/api/v1/documents/index",
        files={"file": (filename, content, "application/octet-stream")},
        data={"metadata": json.dumps(metadata if metadata is not None else _VALID_METADATA)},
    )


def test_index_returns_parsed_result(
    _override_dependencies: tuple[FakeIndexService, FakeVectorStore],
) -> None:
    index_service, _ = _override_dependencies

    response = _post_index("guide.md", "# VPN 接入指南".encode("utf-8"))

    assert response.status_code == 200
    body = response.json()
    assert body["code"] == 0
    assert body["data"] == {
        "documentId": 12,
        "version": 1,
        "status": "PARSED",
        "chunkCount": 2,
        "parseError": None,
    }
    assert body["traceId"]
    content, doc_type, metadata = index_service.calls[0]
    assert content == "# VPN 接入指南".encode("utf-8")
    assert doc_type == "MD"
    assert metadata.document_id == 12


def test_index_returns_failed_status_with_code_zero(
    _override_dependencies: tuple[FakeIndexService, FakeVectorStore],
) -> None:
    index_service, _ = _override_dependencies
    index_service.failure = "文档未解析出可索引文本"

    response = _post_index("guide.txt", b"   ", dict(_VALID_METADATA, docType="TXT"))

    assert response.status_code == 200
    body = response.json()
    assert body["code"] == 0
    assert body["data"]["status"] == "FAILED"
    assert body["data"]["chunkCount"] == 0
    assert body["data"]["parseError"] == "文档未解析出可索引文本"


def test_index_rejects_invalid_doc_type(
    _override_dependencies: tuple[FakeIndexService, FakeVectorStore],
) -> None:
    index_service, _ = _override_dependencies
    metadata = dict(_VALID_METADATA, docType="XLSX")

    response = _post_index("guide.xlsx", b"a,b", metadata)

    assert response.status_code == 400
    body = response.json()
    assert body["code"] == 40001
    assert "docType" in body["message"]
    assert index_service.calls == []


def test_index_rejects_extension_mismatch(
    _override_dependencies: tuple[FakeIndexService, FakeVectorStore],
) -> None:
    index_service, _ = _override_dependencies

    response = _post_index("guide.txt", b"plain text")

    assert response.status_code == 400
    assert response.json()["code"] == 40001
    assert "不一致" in response.json()["message"]
    assert index_service.calls == []


def test_index_rejects_unsupported_extension(
    _override_dependencies: tuple[FakeIndexService, FakeVectorStore],
) -> None:
    index_service, _ = _override_dependencies

    response = _post_index("payload.exe", b"MZ", dict(_VALID_METADATA, docType="PDF"))

    assert response.status_code == 400
    assert response.json()["code"] == 40001
    assert index_service.calls == []


def test_index_rejects_invalid_metadata_json(
    _override_dependencies: tuple[FakeIndexService, FakeVectorStore],
) -> None:
    index_service, _ = _override_dependencies

    response = client.post(
        "/api/v1/documents/index",
        files={"file": ("guide.md", b"# title", "text/markdown")},
        data={"metadata": "{not-json"},
    )

    assert response.status_code == 400
    assert response.json()["code"] == 40001
    assert index_service.calls == []


def test_index_rejects_empty_file(
    _override_dependencies: tuple[FakeIndexService, FakeVectorStore],
) -> None:
    index_service, _ = _override_dependencies

    response = _post_index("guide.md", b"")

    assert response.status_code == 400
    assert "为空" in response.json()["message"]
    assert index_service.calls == []


def test_index_rejects_oversized_file(
    monkeypatch: pytest.MonkeyPatch,
    _override_dependencies: tuple[FakeIndexService, FakeVectorStore],
) -> None:
    index_service, _ = _override_dependencies
    monkeypatch.setattr(
        documents_route, "get_settings", lambda: Settings(max_document_bytes=4)
    )

    response = _post_index("guide.md", b"0123456789")

    assert response.status_code == 400
    assert response.json()["code"] == 40001
    assert "上限" in response.json()["message"]
    assert index_service.calls == []


def test_metadata_endpoint_updates_enabled_flag(
    _override_dependencies: tuple[FakeIndexService, FakeVectorStore],
) -> None:
    _, store = _override_dependencies

    response = client.post("/api/v1/documents/42/metadata", json={"enabled": False})

    assert response.status_code == 200
    assert response.json()["data"] == {"documentId": 42, "enabled": False, "updated": 4}
    assert store.enabled_calls == [(42, False)]


def test_delete_endpoint_reports_deleted_flag(
    _override_dependencies: tuple[FakeIndexService, FakeVectorStore],
) -> None:
    _, store = _override_dependencies

    response = client.delete("/api/v1/documents/42", params={"version": 1})

    assert response.status_code == 200
    assert response.json()["data"] == {"documentId": 42, "version": 1, "deleted": True}
    assert store.delete_calls == [(42, 1)]


def test_delete_endpoint_returns_false_when_nothing_removed(
    _override_dependencies: tuple[FakeIndexService, FakeVectorStore],
) -> None:
    _, store = _override_dependencies
    store.removed = 0

    response = client.delete("/api/v1/documents/42")

    assert response.status_code == 200
    assert response.json()["data"]["deleted"] is False
    assert store.delete_calls == [(42, None)]
