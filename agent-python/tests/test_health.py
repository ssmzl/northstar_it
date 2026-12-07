"""健康检查接口测试。"""

import pytest
from fastapi.testclient import TestClient

from app.api.routes import health as health_route
from app.core.config import Settings
from app.main import app
from app.schemas.health import evaluate_health

client = TestClient(app)


@pytest.fixture(autouse=True)
def _stub_qdrant_probe(monkeypatch: pytest.MonkeyPatch) -> None:
    """健康检查测试不访问真实 Qdrant。"""
    monkeypatch.setattr(health_route, "probe_qdrant", lambda settings: True)


def test_health_returns_ok_with_mock_provider() -> None:
    response = client.get("/health")

    assert response.status_code == 200
    body = response.json()
    assert body["code"] == 0
    data = body["data"]
    assert data["status"] == "ok"
    assert data["llmProvider"] == "mock"
    assert data["embeddingProvider"] == "mock"
    assert data["embeddingModelConfigured"] is True
    assert data["qdrantReachable"] is True
    assert body["traceId"]


def test_health_echoes_trace_header() -> None:
    response = client.get("/health", headers={"X-Trace-Id": "trace-abc"})

    assert response.headers["X-Trace-Id"] == "trace-abc"
    assert response.json()["traceId"] == "trace-abc"


def test_health_replaces_invalid_trace_header() -> None:
    response = client.get("/health", headers={"X-Trace-Id": "bad value!"})

    trace_id = response.headers["X-Trace-Id"]
    assert trace_id != "bad value!"
    assert len(trace_id) == 32


def test_evaluate_health_degrades_when_api_key_missing() -> None:
    settings = Settings(llm_provider="deepseek", llm_api_key="")

    data = evaluate_health(settings, qdrant_reachable=True)

    assert data.status == "degraded"
    assert data.model_configured is False


def test_health_degrades_when_qdrant_unreachable(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(health_route, "probe_qdrant", lambda settings: False)

    response = client.get("/health")

    assert response.status_code == 200
    data = response.json()["data"]
    assert data["status"] == "degraded"
    assert data["qdrantReachable"] is False


def test_health_degrades_when_embedding_key_missing() -> None:
    settings = Settings(embedding_provider="openai_compatible", embedding_api_key="")

    data = evaluate_health(settings, qdrant_reachable=True)

    assert data.status == "degraded"
    assert data.embedding_model_configured is False
