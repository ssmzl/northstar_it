"""内部 API 客户端测试：业务码映射、请求头、超时与失败分类、运行回写重试。"""

import asyncio
from typing import Any

import httpx
import pytest

from app.core.config import Settings
from app.services import java_client as java_client_module
from app.services.java_client import JavaClient


class FakeResponse:
    def __init__(self, status_code: int = 200, body: Any = None) -> None:
        self.status_code = status_code
        self._body = body

    def json(self) -> Any:
        if isinstance(self._body, Exception):
            raise self._body
        return self._body


class FakeHttpClient:
    def __init__(
        self,
        responses: list[FakeResponse] | None = None,
        error: Exception | None = None,
    ) -> None:
        self.calls: list[dict[str, Any]] = []
        self._responses = list(responses or [])
        self._error = error

    async def get(self, url: str, params: Any = None, headers: Any = None) -> FakeResponse:
        self.calls.append({"method": "GET", "url": url, "params": params, "headers": headers})
        if self._error is not None:
            raise self._error
        return self._responses.pop(0)

    async def post(self, url: str, json: Any = None, headers: Any = None) -> FakeResponse:
        self.calls.append({"method": "POST", "url": url, "json": json, "headers": headers})
        if self._error is not None:
            raise self._error
        return self._responses.pop(0)


def _settings() -> Settings:
    return Settings(
        java_internal_base_url="http://java:8080",
        internal_token="internal-secret",
        java_timeout_seconds=3.0,
    )


def _client(http: FakeHttpClient, sleeps: list[float] | None = None) -> JavaClient:
    async def fake_sleep(delay: float) -> None:
        if sleeps is not None:
            sleeps.append(delay)

    return JavaClient(_settings(), client=http, sleep=fake_sleep)


def test_get_ticket_returns_data_and_sends_headers() -> None:
    http = FakeHttpClient([FakeResponse(200, {"code": 0, "data": {"ticketNo": "INC-1"}})])
    client = _client(http)

    result = asyncio.run(client.get_ticket(1001, 7))

    assert result.ok is True
    assert result.data == {"ticketNo": "INC-1"}
    assert result.error_code is None
    call = http.calls[0]
    assert call["url"] == "http://java:8080/internal/v1/tickets/1001"
    assert call["headers"]["X-Internal-Token"] == "internal-secret"
    assert call["headers"]["X-Actor-User-Id"] == "7"
    assert "X-Trace-Id" in call["headers"]


@pytest.mark.parametrize(
    ("code", "expected"),
    [
        (40302, "permission_denied"),
        (40301, "permission_denied"),
        (40101, "unauthorized"),
        (40401, "not_found"),
        (42201, "error"),
    ],
)
def test_business_codes_map_to_structured_failures(code: int, expected: str) -> None:
    http = FakeHttpClient([FakeResponse(200, {"code": code, "message": "失败原因"})])
    client = _client(http)

    result = asyncio.run(client.get_ticket(1001, 7))

    assert result.ok is False
    assert result.error_code == expected
    assert result.error_message is not None


def test_permission_denied_keeps_readable_message() -> None:
    http = FakeHttpClient([FakeResponse(200, {"code": 40302, "message": "超出数据权限范围"})])
    client = _client(http)

    result = asyncio.run(client.get_ticket(1001, 7))

    assert result.error_code == "permission_denied"
    assert "数据权限" in (result.error_message or "")


def test_server_error_status_maps_to_unavailable() -> None:
    http = FakeHttpClient([FakeResponse(500, {"code": 50000})])
    client = _client(http)

    result = asyncio.run(client.get_ticket(1001, 7))

    assert result.error_code == "unavailable"


def test_timeout_maps_to_timeout() -> None:
    http = FakeHttpClient(error=httpx.ReadTimeout("timeout"))
    client = _client(http)

    result = asyncio.run(client.get_ticket(1001, 7))

    assert result.ok is False
    assert result.error_code == "timeout"


def test_connect_error_maps_to_unavailable() -> None:
    http = FakeHttpClient(error=httpx.ConnectError("refused"))
    client = _client(http)

    result = asyncio.run(client.get_ticket(1001, 7))

    assert result.error_code == "unavailable"


def test_invalid_json_maps_to_bad_response() -> None:
    http = FakeHttpClient([FakeResponse(200, ValueError("not json"))])
    client = _client(http)

    result = asyncio.run(client.get_ticket(1001, 7))

    assert result.error_code == "bad_response"


def test_history_limit_is_bounded() -> None:
    http = FakeHttpClient([FakeResponse(200, {"code": 0, "data": []})])
    client = _client(http)

    asyncio.run(client.get_ticket_history(1001, 999, 7))

    assert http.calls[0]["params"] == {"limit": 20}


def test_comments_pass_include_internal_flag() -> None:
    http = FakeHttpClient([FakeResponse(200, {"code": 0, "data": []})])
    client = _client(http)

    asyncio.run(client.get_ticket_comments(1001, True, 7))

    assert http.calls[0]["params"] == {"includeInternal": "true"}
    assert http.calls[0]["url"].endswith("/internal/v1/tickets/1001/comments")


def test_user_brief_uses_internal_path() -> None:
    http = FakeHttpClient([FakeResponse(200, {"code": 0, "data": {"userId": 7}})])
    client = _client(http)

    asyncio.run(client.get_user_brief(7, 7))

    assert http.calls[0]["url"] == "http://java:8080/internal/v1/users/7/brief"


def test_post_agent_run_success_posts_payload_and_headers() -> None:
    http = FakeHttpClient([FakeResponse(200, {"code": 0})])
    client = _client(http)

    ok = asyncio.run(
        client.post_agent_run(
            {"runNo": "RUN-1", "status": "SUCCESS"},
            "http://java:8080/internal/v1/agent/runs",
            actor_user_id=7,
            trace_id="trace-1",
        )
    )

    assert ok is True
    call = http.calls[0]
    assert call["url"] == "http://java:8080/internal/v1/agent/runs"
    assert call["json"] == {"runNo": "RUN-1", "status": "SUCCESS"}
    assert call["headers"]["X-Internal-Token"] == "internal-secret"
    assert call["headers"]["X-Actor-User-Id"] == "7"
    assert call["headers"]["X-Trace-Id"] == "trace-1"


def test_post_agent_run_retries_three_times_with_backoff() -> None:
    http = FakeHttpClient([FakeResponse(500, {}) for _ in range(4)])
    sleeps: list[float] = []
    client = _client(http, sleeps)

    ok = asyncio.run(client.post_agent_run({"runNo": "RUN-2"}, "http://java/callback"))

    assert ok is False
    assert len(http.calls) == 4
    assert sleeps == [0.5, 1.0, 2.0]


def test_post_agent_run_stops_retrying_after_success() -> None:
    http = FakeHttpClient([FakeResponse(500, {}), FakeResponse(200, {"code": 0})])
    sleeps: list[float] = []
    client = _client(http, sleeps)

    assert asyncio.run(client.post_agent_run({"runNo": "RUN-3"})) is True
    assert len(http.calls) == 2
    assert sleeps == [0.5]


def test_post_agent_run_falls_back_to_internal_path() -> None:
    http = FakeHttpClient([FakeResponse(200, {"code": 0})])
    client = _client(http)

    asyncio.run(client.post_agent_run({"runNo": "RUN-4"}, ""))

    assert http.calls[0]["url"] == "http://java:8080/internal/v1/agent/runs"


def test_post_agent_run_swallows_transport_errors() -> None:
    http = FakeHttpClient(error=httpx.ConnectError("refused"))
    client = _client(http, [])

    assert asyncio.run(client.post_agent_run({"runNo": "RUN-5"}, "http://java/cb")) is False


def test_sanitize_message_truncates_long_text() -> None:
    text = java_client_module._sanitize_message("错误" * 400)

    assert len(text) <= java_client_module.MAX_ERROR_MESSAGE_LENGTH + 1
