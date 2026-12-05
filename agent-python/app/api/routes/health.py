"""健康检查接口。"""

from fastapi import APIRouter

from app.core.config import get_settings
from app.core.trace import current_trace_id
from app.schemas.common import ApiResponse
from app.schemas.health import HealthData, evaluate_health

router = APIRouter(tags=["health"])


@router.get("/health", response_model=ApiResponse[HealthData], summary="查询 Agent 服务健康状态")
def health() -> ApiResponse[HealthData]:
    data = evaluate_health(get_settings())
    return ApiResponse[HealthData](data=data, trace_id=current_trace_id())
