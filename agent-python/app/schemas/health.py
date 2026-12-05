"""健康检查模型与判定逻辑。"""

from typing import Literal

from app.core.config import Settings
from app.schemas.common import CamelModel


class HealthData(CamelModel):
    service: str
    version: str
    status: Literal["ok", "degraded"]
    llm_provider: str
    model_configured: bool


def evaluate_health(settings: Settings) -> HealthData:
    """模型 Key 缺失或供应商非 mock 时标记 degraded，而不是让接口报错。"""
    model_configured = settings.llm_provider == "mock" or bool(settings.llm_api_key)
    return HealthData(
        service=settings.service_name,
        version=settings.service_version,
        status="ok" if model_configured else "degraded",
        llm_provider=settings.llm_provider,
        model_configured=model_configured,
    )
