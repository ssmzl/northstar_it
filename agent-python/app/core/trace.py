"""请求链路标识：与 Java 侧保持同名请求头与响应头。"""

import re
import uuid
from contextvars import ContextVar
from collections.abc import Awaitable, Callable

from starlette.middleware.base import BaseHTTPMiddleware
from starlette.requests import Request
from starlette.responses import Response

TRACE_ID_HEADER = "X-Trace-Id"
_MAX_LENGTH = 64
_ALLOWED_PATTERN = re.compile(r"[A-Za-z0-9_.-]+")

_trace_id: ContextVar[str] = ContextVar("trace_id", default="")


def current_trace_id() -> str:
    return _trace_id.get()


def _resolve(value: str | None) -> str:
    """校验调用方传入的 traceId，缺失或非法时生成新值，避免日志注入。"""
    if not value:
        return uuid.uuid4().hex
    candidate = value.strip()
    if len(candidate) > _MAX_LENGTH or not _ALLOWED_PATTERN.fullmatch(candidate):
        return uuid.uuid4().hex
    return candidate


class TraceIdMiddleware(BaseHTTPMiddleware):
    async def dispatch(
        self,
        request: Request,
        call_next: Callable[[Request], Awaitable[Response]],
    ) -> Response:
        trace_id = _resolve(request.headers.get(TRACE_ID_HEADER))
        token = _trace_id.set(trace_id)
        try:
            response = await call_next(request)
        finally:
            _trace_id.reset(token)
        response.headers[TRACE_ID_HEADER] = trace_id
        return response
