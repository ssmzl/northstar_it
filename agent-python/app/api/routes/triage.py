"""工单 AI 分诊接口：只返回建议，不修改任何工单字段。"""

import logging

from fastapi import APIRouter, Depends

from app.core.trace import current_trace_id
from app.graph.runner import WorkflowRunner, get_workflow_runner
from app.schemas.common import ApiResponse
from app.schemas.triage import TriageRequest, TriageResponse

logger = logging.getLogger(__name__)

router = APIRouter(prefix="/api/v1", tags=["triage"])


@router.post("/triage", response_model=ApiResponse[TriageResponse], summary="工单分诊建议")
async def triage(
    body: TriageRequest,
    runner: WorkflowRunner = Depends(get_workflow_runner),
) -> ApiResponse[TriageResponse]:
    outcome = await runner.run_triage(body)
    return ApiResponse[TriageResponse](
        data=TriageResponse.model_validate(outcome.model_dump(by_alias=True)),
        trace_id=current_trace_id(),
    )
