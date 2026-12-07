"""解析结果回调：向 Java 内部 API 回写索引结果，失败只记录日志。"""

import logging
import time
from collections.abc import Callable

import httpx

from app.core.config import Settings
from app.core.trace import TRACE_ID_HEADER, current_trace_id
from app.schemas.documents import IndexResult

logger = logging.getLogger(__name__)

_INTERNAL_TOKEN_HEADER = "X-Internal-Token"
_ACTOR_USER_ID_HEADER = "X-Actor-User-Id"


class ParseResultCallback:
    """按 0.5s/1s/2s 退避重试；回写失败不影响索引结果返回。"""

    def __init__(
        self, settings: Settings, sleep: Callable[[float], None] = time.sleep
    ) -> None:
        self._retries = max(0, settings.index_callback_retries)
        self._timeout_seconds = settings.java_timeout_seconds
        self._token = settings.internal_token
        self._sleep = sleep

    def notify(
        self, callback_url: str, result: IndexResult, actor_user_id: int | None = None
    ) -> bool:
        url = (callback_url or "").strip()
        if not url:
            logger.info("未配置 callbackUrl，跳过解析结果回写 documentId=%s", result.document_id)
            return False

        payload = result.model_dump(by_alias=True)
        headers = {
            "Content-Type": "application/json",
            TRACE_ID_HEADER: current_trace_id(),
        }
        if self._token:
            headers[_INTERNAL_TOKEN_HEADER] = self._token
        if actor_user_id:
            headers[_ACTOR_USER_ID_HEADER] = str(actor_user_id)

        for attempt in range(self._retries + 1):
            try:
                response = httpx.post(
                    url, json=payload, headers=headers, timeout=self._timeout_seconds
                )
                if response.status_code < 400:
                    logger.info(
                        "解析结果回写成功 documentId=%s status=%s",
                        result.document_id,
                        result.status,
                    )
                    return True
                logger.warning(
                    "解析结果回写失败 documentId=%s status=%s httpStatus=%s attempt=%s",
                    result.document_id,
                    result.status,
                    response.status_code,
                    attempt + 1,
                )
            except Exception as exc:
                logger.warning(
                    "解析结果回写异常 documentId=%s error=%s attempt=%s",
                    result.document_id,
                    type(exc).__name__,
                    attempt + 1,
                )
            if attempt < self._retries:
                self._sleep(0.5 * (2**attempt))
        return False
