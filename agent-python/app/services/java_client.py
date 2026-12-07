"""Java 内部 API 客户端：只读工单/用户信息与工作流运行回写。

所有失败都转换为结构化 ``ToolResult``，不把裸异常抛给图节点或路由层；
调用方据此决定降级，而不是返回 500。
"""

import asyncio
import logging
from collections.abc import Awaitable, Callable
from typing import Any

import httpx

from app.core.config import Settings
from app.core.trace import TRACE_ID_HEADER, current_trace_id
from app.schemas.common import CamelModel

logger = logging.getLogger(__name__)

INTERNAL_TOKEN_HEADER = "X-Internal-Token"
ACTOR_USER_ID_HEADER = "X-Actor-User-Id"

TICKETS_PATH = "/internal/v1/tickets"
USERS_PATH = "/internal/v1/users"
AGENT_RUNS_PATH = "/internal/v1/agent/runs"

MAX_ERROR_MESSAGE_LENGTH = 200
MAX_HISTORY_LIMIT = 20
# 工作流运行回写的退避间隔：1 次首发 + 3 次重试
CALLBACK_RETRY_DELAYS: tuple[float, ...] = (0.5, 1.0, 2.0)

# Java 业务码 → 工具可解释的失败原因
_BUSINESS_CODE_MAPPING: dict[int, tuple[str, str]] = {
    40101: ("unauthorized", "内部调用身份校验失败"),
    40102: ("unauthorized", "内部调用身份已过期"),
    40301: ("permission_denied", "无权限查看该数据"),
    40302: ("permission_denied", "超出数据权限范围，无法查看该数据"),
    40401: ("not_found", "未找到对应资源"),
}
_HTTP_STATUS_MAPPING: dict[int, tuple[str, str]] = {
    401: ("unauthorized", "内部调用身份校验失败"),
    403: ("permission_denied", "无权限查看该数据"),
    404: ("not_found", "未找到对应资源"),
}


class ToolResult(CamelModel):
    """工具/内部接口的结构化结果：ok=false 时 errorCode 说明可解释的失败原因。"""

    ok: bool
    data: Any = None
    error_code: str | None = None
    error_message: str | None = None

    @classmethod
    def success(cls, data: Any = None) -> "ToolResult":
        return cls(ok=True, data=data)

    @classmethod
    def failure(cls, error_code: str, error_message: str) -> "ToolResult":
        return cls(ok=False, error_code=error_code, error_message=error_message)


class JavaClient:
    """内部 API 只读客户端；注入的 client 只需实现异步 get/post，便于测试替身。"""

    def __init__(
        self,
        settings: Settings,
        client: Any | None = None,
        sleep: Callable[[float], Awaitable[None]] = asyncio.sleep,
    ) -> None:
        self._base_url = (settings.java_internal_base_url or "").strip().rstrip("/")
        self._token = (settings.internal_token or "").strip()
        self._timeout_seconds = max(0.5, settings.java_timeout_seconds)
        self._client = client
        self._sleep = sleep

    @property
    def _http(self) -> Any:
        if self._client is None:
            self._client = httpx.AsyncClient(timeout=self._timeout_seconds)
        return self._client

    async def aclose(self) -> None:
        if isinstance(self._client, httpx.AsyncClient):
            await self._client.aclose()
            self._client = None

    async def get_ticket(
        self, ticket_id: int, actor_user_id: int, *, trace_id: str | None = None
    ) -> ToolResult:
        return await self._get(f"{TICKETS_PATH}/{ticket_id}", None, actor_user_id, trace_id)

    async def get_ticket_history(
        self,
        ticket_id: int,
        limit: int = 10,
        actor_user_id: int | None = None,
        *,
        trace_id: str | None = None,
    ) -> ToolResult:
        bounded = max(1, min(int(limit), MAX_HISTORY_LIMIT))
        return await self._get(
            f"{TICKETS_PATH}/{ticket_id}/history",
            {"limit": bounded},
            actor_user_id,
            trace_id,
        )

    async def get_ticket_comments(
        self,
        ticket_id: int,
        include_internal: bool = False,
        actor_user_id: int | None = None,
        *,
        trace_id: str | None = None,
    ) -> ToolResult:
        return await self._get(
            f"{TICKETS_PATH}/{ticket_id}/comments",
            {"includeInternal": "true" if include_internal else "false"},
            actor_user_id,
            trace_id,
        )

    async def get_user_brief(
        self, user_id: int, actor_user_id: int | None = None, *, trace_id: str | None = None
    ) -> ToolResult:
        return await self._get(
            f"{USERS_PATH}/{user_id}/brief", None, actor_user_id, trace_id
        )

    async def post_agent_run(
        self,
        payload: dict[str, Any],
        callback_url: str | None = None,
        *,
        actor_user_id: int | None = None,
        trace_id: str | None = None,
    ) -> bool:
        """回写工作流运行结果；失败重试 3 次（0.5/1/2 秒），最终失败只记录日志。"""
        url = (callback_url or "").strip() or f"{self._base_url}{AGENT_RUNS_PATH}"
        headers = self._headers(actor_user_id, trace_id)
        headers["Content-Type"] = "application/json"
        run_no = payload.get("runNo")
        for attempt in range(len(CALLBACK_RETRY_DELAYS) + 1):
            try:
                response = await self._http.post(url, json=payload, headers=headers)
                if int(getattr(response, "status_code", 0)) < 400:
                    logger.info("工作流运行回写成功 runNo=%s", run_no)
                    return True
                logger.warning(
                    "工作流运行回写失败 runNo=%s httpStatus=%s attempt=%s",
                    run_no,
                    getattr(response, "status_code", 0),
                    attempt + 1,
                )
            except httpx.TimeoutException:
                logger.warning("工作流运行回写超时 runNo=%s attempt=%s", run_no, attempt + 1)
            except httpx.HTTPError as exc:
                logger.warning(
                    "工作流运行回写异常 runNo=%s error=%s attempt=%s",
                    run_no,
                    type(exc).__name__,
                    attempt + 1,
                )
            if attempt < len(CALLBACK_RETRY_DELAYS):
                await self._sleep(CALLBACK_RETRY_DELAYS[attempt])
        logger.warning("工作流运行回写最终失败 runNo=%s", run_no)
        return False

    async def _get(
        self,
        path: str,
        params: dict[str, Any] | None,
        actor_user_id: int | None,
        trace_id: str | None,
    ) -> ToolResult:
        url = f"{self._base_url}{path}"
        headers = self._headers(actor_user_id, trace_id)
        try:
            response = await self._http.get(url, params=params, headers=headers)
        except httpx.TimeoutException:
            logger.warning("内部接口调用超时 path=%s", path)
            return ToolResult.failure("timeout", "内部接口调用超时")
        except httpx.HTTPError as exc:
            logger.warning("内部接口连接失败 path=%s error=%s", path, type(exc).__name__)
            return ToolResult.failure("unavailable", "内部接口暂不可用")
        return self._parse(response)

    def _headers(self, actor_user_id: int | None, trace_id: str | None) -> dict[str, str]:
        headers = {TRACE_ID_HEADER: trace_id or current_trace_id() or ""}
        if self._token:
            headers[INTERNAL_TOKEN_HEADER] = self._token
        if actor_user_id is not None:
            headers[ACTOR_USER_ID_HEADER] = str(actor_user_id)
        return headers

    @staticmethod
    def _parse(response: Any) -> ToolResult:
        status = int(getattr(response, "status_code", 0))
        if status >= 500:
            return ToolResult.failure("unavailable", "内部接口返回服务端错误")
        try:
            body = response.json()
        except ValueError:
            return ToolResult.failure("bad_response", "内部接口响应无法解析")
        if not isinstance(body, dict):
            return ToolResult.failure("bad_response", "内部接口响应结构不合法")

        code = body.get("code")
        if code == 0:
            return ToolResult.success(body.get("data"))

        message = _sanitize_message(body.get("message"))
        if isinstance(code, int):
            error_code, default_message = _BUSINESS_CODE_MAPPING.get(
                code, ("error", "内部接口返回业务错误")
            )
            return ToolResult.failure(error_code, message or default_message)
        mapped = _HTTP_STATUS_MAPPING.get(status)
        if mapped is not None:
            return ToolResult.failure(mapped[0], message or mapped[1])
        return ToolResult.failure("bad_response", "内部接口响应结构不合法")


def _sanitize_message(raw: Any) -> str:
    text = " ".join(str(raw or "").split())
    if len(text) <= MAX_ERROR_MESSAGE_LENGTH:
        return text
    return text[:MAX_ERROR_MESSAGE_LENGTH] + "…"
