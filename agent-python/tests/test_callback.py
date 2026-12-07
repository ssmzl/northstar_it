"""回调测试：成功、重试退避、失败不抛异常、无回调地址时跳过。"""

import httpx
import pytest

from app.core.config import Settings
from app.schemas.documents import IndexResult
from app.services import callback as callback_module
from app.services.callback import ParseResultCallback


class _Response:
    def __init__(self, status_code: int) -> None:
        self.status_code = status_code


def _result(status: str = "PARSED") -> IndexResult:
    return IndexResult(document_id=12, version=1, status=status, chunk_count=3)


def _settings(retries: int = 3) -> Settings:
    return Settings(index_callback_retries=retries, internal_token="internal-secret")


def test_notify_success_posts_token_and_trace_header(monkeypatch: pytest.MonkeyPatch) -> None:
    calls: list[dict[str, object]] = []

    def fake_post(url: str, **kwargs: object) -> _Response:
        calls.append({"url": url, **kwargs})
        return _Response(200)

    monkeypatch.setattr(callback_module.httpx, "post", fake_post)
    sleeps: list[float] = []
    callback = ParseResultCallback(_settings(), sleep=sleeps.append)

    assert callback.notify("http://java/internal/v1/parse-result", _result(), 7) is True

    assert len(calls) == 1
    assert calls[0]["url"] == "http://java/internal/v1/parse-result"
    assert calls[0]["json"] == {
        "documentId": 12,
        "version": 1,
        "status": "PARSED",
        "chunkCount": 3,
        "parseError": None,
    }
    headers = calls[0]["headers"]
    assert headers["X-Internal-Token"] == "internal-secret"
    assert headers["X-Actor-User-Id"] == "7"
    assert "X-Trace-Id" in headers
    assert sleeps == []


def test_notify_retries_with_backoff_and_returns_false(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    calls: list[int] = []

    def fake_post(url: str, **kwargs: object) -> _Response:
        calls.append(1)
        return _Response(500)

    monkeypatch.setattr(callback_module.httpx, "post", fake_post)
    sleeps: list[float] = []
    callback = ParseResultCallback(_settings(retries=3), sleep=sleeps.append)

    assert callback.notify("http://java/internal", _result("FAILED")) is False

    assert len(calls) == 4
    assert sleeps == [0.5, 1.0, 2.0]


def test_notify_swallows_transport_errors(monkeypatch: pytest.MonkeyPatch) -> None:
    def fake_post(url: str, **kwargs: object) -> _Response:
        raise httpx.ConnectError("connection refused")

    monkeypatch.setattr(callback_module.httpx, "post", fake_post)
    callback = ParseResultCallback(_settings(retries=1), sleep=lambda _: None)

    assert callback.notify("http://java/internal", _result()) is False


def test_notify_skips_when_callback_url_missing(monkeypatch: pytest.MonkeyPatch) -> None:
    def fake_post(url: str, **kwargs: object) -> _Response:  # pragma: no cover
        raise AssertionError("不应发起 HTTP 请求")

    monkeypatch.setattr(callback_module.httpx, "post", fake_post)
    callback = ParseResultCallback(_settings(), sleep=lambda _: None)

    assert callback.notify("", _result()) is False
