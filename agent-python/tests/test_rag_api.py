"""检索接口测试：参数校验、契约字段与依赖失败错误码。"""

from collections.abc import Iterator

import pytest
from fastapi.testclient import TestClient

from app.api.routes import rag as rag_route
from app.core.errors import DependencyUnavailableError
from app.main import app
from app.schemas.documents import RetrievalHit


class FakeRagService:
    def __init__(self) -> None:
        self.calls: list[dict[str, object]] = []
        self.hits: list[RetrievalHit] = [
            RetrievalHit(
                document_id=21,
                document_title="企业 VPN 使用与故障排查",
                chunk_index=3,
                score=0.82,
                content="请先确认本机网络正常，再更新 VPN 客户端证书。",
            )
        ]
        self.error: Exception | None = None

    def search(
        self,
        query: str,
        top_k: int | None = None,
        category_ids: list[int] | None = None,
        score_threshold: float | None = None,
    ) -> list[RetrievalHit]:
        self.calls.append(
            {
                "query": query,
                "top_k": top_k,
                "category_ids": category_ids,
                "score_threshold": score_threshold,
            }
        )
        if self.error is not None:
            raise self.error
        return self.hits


@pytest.fixture()
def fake_service() -> Iterator[FakeRagService]:
    service = FakeRagService()
    app.dependency_overrides[rag_route.get_rag_service] = lambda: service
    try:
        yield service
    finally:
        app.dependency_overrides.clear()


client = TestClient(app)


def test_search_returns_chunks_with_camel_case_fields(fake_service: FakeRagService) -> None:
    response = client.post(
        "/api/v1/rag/search",
        json={"query": " VPN 连不上 ", "topK": 3, "categoryIds": [2], "scoreThreshold": 0.4},
    )

    assert response.status_code == 200
    body = response.json()
    assert body["code"] == 0
    chunk = body["data"]["chunks"][0]
    assert chunk["documentId"] == 21
    assert chunk["documentTitle"] == "企业 VPN 使用与故障排查"
    assert chunk["chunkIndex"] == 3
    assert chunk["score"] == pytest.approx(0.82)
    assert chunk["snippet"] == "请先确认本机网络正常，再更新 VPN 客户端证书。"
    assert chunk["content"] == chunk["snippet"]
    assert body["traceId"]
    assert fake_service.calls[0] == {
        "query": "VPN 连不上",
        "top_k": 3,
        "category_ids": [2],
        "score_threshold": 0.4,
    }


def test_search_uses_defaults_when_optional_fields_omitted(
    fake_service: FakeRagService,
) -> None:
    response = client.post("/api/v1/rag/search", json={"query": "打印机离线"})

    assert response.status_code == 200
    call = fake_service.calls[0]
    assert call["top_k"] == 5
    assert call["category_ids"] is None
    assert call["score_threshold"] is None


def test_search_returns_empty_chunks_when_nothing_matched(
    fake_service: FakeRagService,
) -> None:
    fake_service.hits = []

    response = client.post("/api/v1/rag/search", json={"query": "公司年会安排"})

    assert response.status_code == 200
    assert response.json()["data"] == {"chunks": []}


def test_search_rejects_blank_query(fake_service: FakeRagService) -> None:
    response = client.post("/api/v1/rag/search", json={"query": "   "})

    assert response.status_code == 400
    assert response.json()["code"] == 40001
    assert fake_service.calls == []


def test_search_rejects_missing_query(fake_service: FakeRagService) -> None:
    response = client.post("/api/v1/rag/search", json={"topK": 5})

    assert response.status_code == 400
    assert response.json()["code"] == 40001


def test_search_rejects_too_long_query(fake_service: FakeRagService) -> None:
    response = client.post("/api/v1/rag/search", json={"query": "问" * 501})

    assert response.status_code == 400
    assert response.json()["code"] == 40001


@pytest.mark.parametrize("top_k", [0, 21])
def test_search_rejects_out_of_range_top_k(
    fake_service: FakeRagService, top_k: int
) -> None:
    response = client.post("/api/v1/rag/search", json={"query": "VPN", "topK": top_k})

    assert response.status_code == 400
    assert response.json()["code"] == 40001


@pytest.mark.parametrize("threshold", [-0.1, 1.5])
def test_search_rejects_out_of_range_threshold(
    fake_service: FakeRagService, threshold: float
) -> None:
    response = client.post(
        "/api/v1/rag/search",
        json={"query": "VPN", "scoreThreshold": threshold},
    )

    assert response.status_code == 400
    assert response.json()["code"] == 40001


def test_search_returns_50302_when_dependency_unavailable(
    fake_service: FakeRagService,
) -> None:
    fake_service.error = DependencyUnavailableError("向量库操作失败：检索向量")

    response = client.post("/api/v1/rag/search", json={"query": "VPN"})

    assert response.status_code == 503
    body = response.json()
    assert body["code"] == 50302
    assert body["data"] is None
    assert "Traceback" not in body["message"]
