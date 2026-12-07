"""Agent 工作流触发接口：立即返回 202，执行与回写在后台任务完成。"""

import logging

from fastapi import APIRouter, BackgroundTasks, Depends

from app.core.trace import current_trace_id
from app.graph.runner import WorkflowRunner, get_workflow_runner
from app.schemas.agent import AgentRunRequest, AgentRunResponse
from app.schemas.common import ApiResponse

logger = logging.getLogger(__name__)

router = APIRouter(prefix="/api/v1", tags=["agent"])


@router.post(
    "/agent/runs",
    status_code=202,
    response_model=ApiResponse[AgentRunResponse],
    summary="触发 Agent 工作流运行",
)
async def start_agent_run(
    body: AgentRunRequest,
    background_tasks: BackgroundTasks,
    runner: WorkflowRunner = Depends(get_workflow_runner),
) -> ApiResponse[AgentRunResponse]:
    background_tasks.add_task(runner.execute_agent_run, body)
    return ApiResponse[AgentRunResponse](
        data=AgentRunResponse(run_no=body.run_no),
        trace_id=current_trace_id(),
    )
