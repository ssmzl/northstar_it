"""业务异常与统一异常处理：对外只返回 code/message/data/traceId，不泄露堆栈。"""

import logging

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException as StarletteHTTPException

from app.core.trace import current_trace_id

logger = logging.getLogger(__name__)

BAD_REQUEST = 40001
NOT_FOUND = 40401
DEPENDENCY_UNAVAILABLE = 50302
INTERNAL_ERROR = 50000


class AppError(Exception):
    """业务异常基类：code 为业务码，http_status 决定 HTTP 状态码。"""

    code = INTERNAL_ERROR
    http_status = 500

    def __init__(self, message: str) -> None:
        super().__init__(message)
        self.message = message


class BadRequestError(AppError):
    code = BAD_REQUEST
    http_status = 400


class NotFoundError(AppError):
    code = NOT_FOUND
    http_status = 404


class DependencyUnavailableError(AppError):
    code = DEPENDENCY_UNAVAILABLE
    http_status = 503


class InternalError(AppError):
    code = INTERNAL_ERROR
    http_status = 500


def error_response(http_status: int, code: int, message: str) -> JSONResponse:
    return JSONResponse(
        status_code=http_status,
        content={"code": code, "message": message, "data": None, "traceId": current_trace_id()},
    )


async def _handle_app_error(_: Request, exc: Exception) -> JSONResponse:
    assert isinstance(exc, AppError)
    logger.warning("业务异常 code=%s message=%s", exc.code, exc.message)
    return error_response(exc.http_status, exc.code, exc.message)


async def _handle_validation_error(_: Request, exc: Exception) -> JSONResponse:
    assert isinstance(exc, RequestValidationError)
    details = []
    for item in exc.errors()[:3]:
        location = ".".join(str(part) for part in item.get("loc", ()) if part != "body")
        details.append(f"{location or 'request'}: {item.get('msg', '参数不合法')}")
    message = "参数校验失败：" + "；".join(details) if details else "参数校验失败"
    logger.warning("参数校验失败 %s", message)
    return error_response(400, BAD_REQUEST, message)


async def _handle_http_exception(_: Request, exc: Exception) -> JSONResponse:
    assert isinstance(exc, StarletteHTTPException)
    if exc.status_code == 404:
        return error_response(404, NOT_FOUND, "请求的资源不存在")
    if exc.status_code >= 500:
        logger.warning("HTTP 异常 status=%s", exc.status_code)
        return error_response(exc.status_code, INTERNAL_ERROR, "服务内部错误")
    return error_response(exc.status_code, BAD_REQUEST, "请求不合法")


async def _handle_unexpected_error(_: Request, exc: Exception) -> JSONResponse:
    logger.exception("未处理异常：%s", type(exc).__name__)
    return error_response(500, INTERNAL_ERROR, "服务内部错误")


def register_exception_handlers(app: FastAPI) -> None:
    app.add_exception_handler(AppError, _handle_app_error)
    app.add_exception_handler(RequestValidationError, _handle_validation_error)
    app.add_exception_handler(StarletteHTTPException, _handle_http_exception)
    app.add_exception_handler(Exception, _handle_unexpected_error)
