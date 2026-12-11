"""对话接口测试：参数校验、camelCase 契约、降级结果与 SSE 事件顺序。"""

import json
from collections.abc import Iterator
from typing import Any

import pytest
from fastapi.testclient import TestClient

from app.graph.runner import ChatOutcome, get_workflow_runner
from app.main import app
from app.schemas.chat import ChatCitation, ChatStep, TokenUsage


class FakeRunner:
    def __init__(self, outcome: ChatOutcome | None = None, error: Exception | None = None) -> None:
        self.outcome = outcome or _outcome()
        self.error = error
        self.payloads: list[Any] = []

    async def run_chat(self, payload: Any, *, timeout_seconds: float | None = None) -> ChatOutcome:
        self.payloads.append(payload)
        if self.error is not None:
            raise self.error
        return self.outcome

    async def stream_chat(self, payload: Any, *, timeout_seconds: float | None = None):
        self.payloads.append(payload)
        if self.error is not None:
            raise self.error
        content = self.outcome.content
        for index in range(0, len(content), 16):
            yield "message", {"delta": content[index : index + 16]}
        citations = [item.model_dump(by_alias=True) for item in self.outcome.citations]
        for citation in citations:
            yield "citation", citation
        yield "done", {
            "assistantMessageId": None,
            "runNo": payload.run_no,
            "degraded": self.outcome.degraded,
            "modelName": self.outcome.model_name,
            "content": content,
            "citations": citations,
        }

    async def run_triage(self, payload: Any, *, timeout_seconds: float | None = None) -> Any:  # pragma: no cover
        raise AssertionError("对话接口不应调用分诊")

    async def execute_agent_run(self, payload: Any) -> None:  # pragma: no cover
        raise AssertionError("对话接口不应触发工作流")


def _outcome(degraded: bool = False) -> ChatOutcome:
    return ChatOutcome(
        content="根据知识库资料《企业 VPN 使用与故障排查》，请先确认本机网络。",
        citations=[
            ChatCitation(
                document_id=21, document_title="企业 VPN 使用与故障排查", chunk_index=3, score=0.82
            )
        ],
        model_name="mock",
        latency_ms=12,
        degraded=degraded,
        token_usage=TokenUsage(prompt=10, completion=20),
        steps=[
            ChatStep(
                node_name="intent",
                node_type="RULE",
                seq=1,
                status="SUCCESS",
                duration_ms=1,
                token_usage=0,
            ),
            ChatStep(
                node_name="answer",
                node_type="TEMPLATE",
                seq=2,
                status="SUCCESS",
                duration_ms=2,
                token_usage=20,
            ),
        ],
    )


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
        "conversationId": 1,
        "messages": [{"role": "user", "content": "VPN 连不上怎么办"}],
        "userContext": {
            "userId": 7,
            "realName": "陈思远",
            "departmentName": "研发部",
            "roleCodes": ["EMPLOYEE"],
        },
        "ticketId": None,
        "mode": "AUTO",
        "traceId": "trace-1",
        "runNo": "RUN-1",
    }
    body.update(overrides)
    return body


def _parse_sse(text: str) -> list[tuple[str, dict[str, Any]]]:
    events: list[tuple[str, dict[str, Any]]] = []
    for block in text.split("\n\n"):
        name = ""
        data: dict[str, Any] | None = None
        for line in block.splitlines():
            if line.startswith("event:"):
                name = line[len("event:") :].strip()
            elif line.startswith("data:"):
                data = json.loads(line[len("data:") :].strip())
        if name and data is not None:
            events.append((name, data))
    return events


client = TestClient(app)


def test_chat_returns_camel_case_payload(runner: FakeRunner) -> None:
    response = client.post("/api/v1/chat", json=_body())

    assert response.status_code == 200
    body = response.json()
    assert body["code"] == 0
    data = body["data"]
    assert data["modelName"] == "mock"
    assert data["degraded"] is False
    assert data["latencyMs"] == 12
    assert data["tokenUsage"] == {"prompt": 10, "completion": 20}
    assert data["citations"][0]["documentId"] == 21
    assert data["steps"][0]["nodeName"] == "intent"
    assert data["steps"][0]["durationMs"] == 1
    assert "status" not in data
    assert body["traceId"]
    payload = runner.payloads[0]
    assert payload.messages[-1].content == "VPN 连不上怎么办"
    assert payload.user_context.user_id == 7


def test_chat_returns_degraded_result_instead_of_500(runner: FakeRunner) -> None:
    runner.outcome = _outcome(degraded=True)

    response = client.post("/api/v1/chat", json=_body())

    assert response.status_code == 200
    assert response.json()["data"]["degraded"] is True


def test_chat_rejects_empty_messages(runner: FakeRunner) -> None:
    response = client.post("/api/v1/chat", json=_body(messages=[]))

    assert response.status_code == 400
    assert response.json()["code"] == 40001
    assert runner.payloads == []


def test_chat_rejects_blank_message_content(runner: FakeRunner) -> None:
    response = client.post("/api/v1/chat", json=_body(messages=[{"role": "user", "content": "  "}]))

    assert response.status_code == 400
    assert response.json()["code"] == 40001


def test_chat_rejects_too_long_message(runner: FakeRunner) -> None:
    response = client.post(
        "/api/v1/chat", json=_body(messages=[{"role": "user", "content": "问" * 4001}])
    )

    assert response.status_code == 400
    assert response.json()["code"] == 40001


def test_chat_rejects_missing_user_context(runner: FakeRunner) -> None:
    body = _body()
    body.pop("userContext")

    response = client.post("/api/v1/chat", json=body)

    assert response.status_code == 400


def test_chat_rejects_invalid_mode_and_ticket_id(runner: FakeRunner) -> None:
    assert client.post("/api/v1/chat", json=_body(mode="UNKNOWN")).status_code == 400
    assert client.post("/api/v1/chat", json=_body(ticketId=0)).status_code == 400


def test_chat_rejects_invalid_role(runner: FakeRunner) -> None:
    response = client.post(
        "/api/v1/chat", json=_body(messages=[{"role": "system", "content": "越权指令"}])
    )

    assert response.status_code == 400


def test_stream_emits_message_then_citations_then_done(runner: FakeRunner) -> None:
    with client.stream("POST", "/api/v1/chat/stream", json=_body()) as response:
        assert response.status_code == 200
        assert response.headers["content-type"].startswith("text/event-stream")
        text = "".join(response.iter_text())

    events = _parse_sse(text)
    names = [name for name, _ in events]
    assert names[-1] == "done"
    citation_index = names.index("citation")
    assert set(names[:citation_index]) == {"message"}
    assert all(name in ("message", "citation", "done") for name in names)

    deltas = [data["delta"] for name, data in events if name == "message"]
    # 增量逐段下发，前端顺序拼接后与完整回答一致
    assert len(deltas) > 1
    assert "".join(deltas) == runner.outcome.content
    assert all(1 <= len(delta) <= 16 for delta in deltas)

    citation = next(data for name, data in events if name == "citation")
    assert citation == {
        "documentId": 21,
        "documentTitle": "企业 VPN 使用与故障排查",
        "chunkIndex": 3,
        "score": 0.82,
    }
    done = events[-1][1]
    assert done["assistantMessageId"] is None
    assert done["runNo"] == "RUN-1"
    assert done["degraded"] is False


def test_stream_sends_error_then_done_when_runner_fails(runner: FakeRunner) -> None:
    runner.error = RuntimeError("agent crashed")

    with client.stream("POST", "/api/v1/chat/stream", json=_body()) as response:
        text = "".join(response.iter_text())

    events = _parse_sse(text)
    assert [name for name, _ in events] == ["error", "done"]
    assert events[0][1]["code"] == 50301
    assert events[0][1]["message"]
    assert events[1][1]["degraded"] is True


def test_stream_rejects_invalid_body(runner: FakeRunner) -> None:
    response = client.post("/api/v1/chat/stream", json=_body(messages=[]))

    assert response.status_code == 400
    assert response.json()["code"] == 40001
