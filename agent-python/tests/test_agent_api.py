"""工作流触发接口测试：202 受理、编码校验、回调地址校验与回写 payload。"""

import asyncio
from collections.abc import Iterator
from typing import Any

import pytest
from fastapi.testclient import TestClient

from app.core.config import Settings
from app.graph.runner import get_workflow_runner
from app.main import app
from app.services.triage import TriageService


class FakeRunner:
    def __init__(self) -> None:
        self.executed: list[Any] = []

    async def execute_agent_run(self, payload: Any) -> None:
        self.executed.append(payload)

    async def run_chat(self, payload: Any, *, timeout_seconds: float | None = None) -> Any:  # pragma: no cover
        raise AssertionError("触发接口不应同步执行")

    async def run_triage(self, payload: Any, *, timeout_seconds: float | None = None) -> Any:  # pragma: no cover
        raise AssertionError("触发接口不应同步执行")


class FakeRagService:
    def search(self, query: str, top_k: int | None = None, **_: Any) -> list[Any]:
        return []

    def build_context(self, hits: Any) -> tuple[str, list[Any]]:
        return "", []


class FakeJavaClient:
    def __init__(self) -> None:
        self.payloads: list[dict[str, Any]] = []
        self.calls: list[dict[str, Any]] = []

    async def post_agent_run(
        self,
        payload: dict[str, Any],
        callback_url: str | None = None,
        *,
        actor_user_id: int | None = None,
        trace_id: str | None = None,
    ) -> bool:
        self.payloads.append(payload)
        self.calls.append(
            {"callback_url": callback_url, "actor_user_id": actor_user_id, "trace_id": trace_id}
        )
        return True


@pytest.fixture()
def runner() -> Iterator[FakeRunner]:
    fake = FakeRunner()
    app.dependency_overrides[get_workflow_runner] = lambda: fake
    try:
        yield fake
    finally:
        app.dependency_overrides.clear()


def _body(**overrides: Any) -> dict[str, Any]:
    body: dict[str, Any] = {
        "workflowCode": "it_chat",
        "input": {"question": "VPN 连不上怎么办"},
        "userContext": {"userId": 7, "realName": "陈思远"},
        "traceId": "trace-1",
        "runNo": "RUN-20261207-000001",
        "callbackUrl": "http://java:8080/internal/v1/agent/runs",
        "timeoutSeconds": 30,
    }
    body.update(overrides)
    return body


client = TestClient(app)


def test_start_run_returns_202_and_schedules_background(runner: FakeRunner) -> None:
    response = client.post("/api/v1/agent/runs", json=_body())

    assert response.status_code == 202
    body = response.json()
    assert body["code"] == 0
    assert body["data"] == {"runNo": "RUN-20261207-000001", "status": "PENDING"}
    assert len(runner.executed) == 1
    assert runner.executed[0].workflow_code == "it_chat"
    assert runner.executed[0].input == {"question": "VPN 连不上怎么办"}


@pytest.mark.parametrize(
    "overrides",
    [
        {"workflowCode": "unknown_flow"},
        {"runNo": ""},
        {"runNo": "R" * 41},
        {"callbackUrl": "ftp://java/callback"},
        {"callbackUrl": "http://user:pass@java/callback"},
        {"callbackUrl": "not-a-url"},
        {"timeoutSeconds": 0},
        {"timeoutSeconds": 601},
        {"input": "not-an-object"},
    ],
)
def test_start_run_rejects_invalid_payload(
    runner: FakeRunner, overrides: dict[str, Any]
) -> None:
    response = client.post("/api/v1/agent/runs", json=_body(**overrides))

    assert response.status_code == 400
    assert response.json()["code"] == 40001
    assert runner.executed == []


def test_start_run_requires_user_context(runner: FakeRunner) -> None:
    body = _body()
    body.pop("userContext")

    response = client.post("/api/v1/agent/runs", json=body)

    assert response.status_code == 400


def _real_runner(java: FakeJavaClient) -> Any:
    from app.graph.runner import WorkflowRunner

    settings = Settings(llm_provider="mock")
    return WorkflowRunner(
        settings=settings,
        rag_service=FakeRagService(),  # type: ignore[arg-type]
        java_client=java,  # type: ignore[arg-type]
        triage_service=TriageService(settings, None),
        chat_model=None,
    )


def test_callback_payload_matches_java_contract() -> None:
    from app.schemas.agent import AgentRunRequest

    java = FakeJavaClient()
    runner = _real_runner(java)
    payload = AgentRunRequest.model_validate(_body(workflowCode="it_triage", input={"title": "VPN 连不上", "description": "网络超时"}))

    asyncio.run(runner.execute_agent_run(payload))

    assert len(java.payloads) == 1
    callback = java.payloads[0]
    assert set(callback) == {
        "runNo",
        "workflowCode",
        "workflowVersion",
        "status",
        "traceId",
        "input",
        "output",
        "startedAt",
        "finishedAt",
        "durationMs",
        "errorMessage",
        "steps",
    }
    assert callback["runNo"] == "RUN-20261207-000001"
    assert callback["workflowCode"] == "it_triage"
    assert callback["workflowVersion"] == 1
    assert callback["status"] == "SUCCESS"
    assert callback["traceId"] == "trace-1"
    assert callback["output"]["suggestedType"] == "INCIDENT"
    assert callback["durationMs"] >= 0
    assert callback["errorMessage"] is None
    assert len(callback["startedAt"]) == len("2026-12-05 10:42:11")
    assert callback["steps"][0]["nodeName"] == "intent"
    assert callback["steps"][0]["seq"] == 1
    assert callback["steps"][0]["nodeType"] == "RULE"
    assert java.calls[0] == {
        "callback_url": "http://java:8080/internal/v1/agent/runs",
        "actor_user_id": 7,
        "trace_id": "trace-1",
    }


def test_callback_reports_failure_when_input_is_missing() -> None:
    from app.schemas.agent import AgentRunRequest

    java = FakeJavaClient()
    runner = _real_runner(java)
    payload = AgentRunRequest.model_validate(_body(input={}))

    asyncio.run(runner.execute_agent_run(payload))

    callback = java.payloads[0]
    assert callback["status"] == "FAILED"
    assert callback["errorMessage"]
    assert "question" in callback["errorMessage"]
    assert callback["steps"] == []
