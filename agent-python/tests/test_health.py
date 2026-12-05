"""健康检查接口测试。"""

from fastapi.testclient import TestClient

from app.core.config import Settings
from app.main import app
from app.schemas.health import evaluate_health

client = TestClient(app)


def test_health_returns_ok_with_mock_provider() -> None:
    response = client.get("/health")

    assert response.status_code == 200
    body = response.json()
    assert body["code"] == 0
    assert body["data"]["status"] == "ok"
    assert body["data"]["llmProvider"] == "mock"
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

    data = evaluate_health(settings)

    assert data.status == "degraded"
    assert data.model_configured is False
