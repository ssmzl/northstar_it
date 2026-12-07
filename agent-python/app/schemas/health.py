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
    embedding_provider: str
    embedding_model_configured: bool
    qdrant_reachable: bool


def evaluate_health(settings: Settings, qdrant_reachable: bool) -> HealthData:
    """模型 Key 缺失或向量库不可达时标记 degraded，而不是让接口报错。"""
    model_configured = settings.llm_model_configured
    embedding_model_configured = settings.embedding_model_configured
    healthy = model_configured and embedding_model_configured and qdrant_reachable
    return HealthData(
        service=settings.service_name,
        version=settings.service_version,
        status="ok" if healthy else "degraded",
        llm_provider=settings.llm_provider,
        model_configured=model_configured,
        embedding_provider=settings.embedding_provider,
        embedding_model_configured=embedding_model_configured,
        qdrant_reachable=qdrant_reachable,
    )
