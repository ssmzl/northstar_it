"""FastAPI 应用入口。"""

from fastapi import FastAPI

from app.api.router import api_router
from app.core.config import get_settings
from app.core.errors import register_exception_handlers
from app.core.logging import setup_logging
from app.core.trace import TraceIdMiddleware


def create_app() -> FastAPI:
    settings = get_settings()
    setup_logging(settings.log_level)

    application = FastAPI(
        title="Northstar Agent API",
        description="文档解析、RAG 检索与 Agent 工作流服务",
        version=settings.service_version,
    )
    application.add_middleware(TraceIdMiddleware)
    register_exception_handlers(application)
    application.include_router(api_router)
    return application


app = create_app()
