"""健康检查接口。"""

from fastapi import APIRouter

from app.core.config import get_settings
from app.core.trace import current_trace_id
from app.schemas.common import ApiResponse
from app.schemas.health import HealthData, evaluate_health
from app.services.vector_store import probe_qdrant

router = APIRouter(tags=["health"])


@router.get("/health", response_model=ApiResponse[HealthData], summary="查询 Agent 服务健康状态")
def health() -> ApiResponse[HealthData]:
    settings = get_settings()
    data = evaluate_health(settings, qdrant_reachable=probe_qdrant(settings))
    return ApiResponse[HealthData](data=data, trace_id=current_trace_id())
