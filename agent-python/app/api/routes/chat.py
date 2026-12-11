"""AI 对话接口：同步问答与 SSE 流式问答。

模型或检索失败不返回 500，而是返回可读的降级结果（degraded=true）。
"""

import json
import logging
from collections.abc import AsyncIterator

from fastapi import APIRouter, Depends
from fastapi.responses import StreamingResponse

from app.core.trace import current_trace_id
from app.graph.runner import WorkflowRunner, get_workflow_runner
from app.schemas.chat import ChatRequest, ChatResponse
from app.schemas.common import ApiResponse

logger = logging.getLogger(__name__)

router = APIRouter(prefix="/api/v1", tags=["chat"])

ERROR_CODE_AI_UNAVAILABLE = 50301
ERROR_MESSAGE_AI_UNAVAILABLE = "AI 服务暂时不可用，请稍后重试"


def render_sse(event: str, data: dict[str, object]) -> str:
    return f"event: {event}\ndata: {json.dumps(data, ensure_ascii=False)}\n\n"


@router.post("/chat", response_model=ApiResponse[ChatResponse], summary="AI 对话问答")
async def chat(
    body: ChatRequest,
    runner: WorkflowRunner = Depends(get_workflow_runner),
) -> ApiResponse[ChatResponse]:
    outcome = await runner.run_chat(body)
    return ApiResponse[ChatResponse](
        data=ChatResponse.model_validate(outcome.model_dump(by_alias=True)),
        trace_id=current_trace_id(),
    )


@router.post("/chat/stream", summary="AI 对话流式问答（SSE）")
async def chat_stream(
    body: ChatRequest,
    runner: WorkflowRunner = Depends(get_workflow_runner),
) -> StreamingResponse:
    return StreamingResponse(
        _stream_events(body, runner),
        media_type="text/event-stream",
        headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"},
    )


async def _stream_events(body: ChatRequest, runner: WorkflowRunner) -> AsyncIterator[str]:
    """事件顺序固定为 message* → citation* → done；异常先 error 再 done。"""
    done_sent = False
    try:
        # 模型 token 到达即转发，不再等整个工作流结束后一次性切分
        async for event, data in runner.stream_chat(body):
            yield render_sse(event, data)
            if event == "done":
                done_sent = True
                break
    except Exception as exc:  # 兜底：任何异常都必须先发 error 再发 done
        logger.warning("流式对话执行失败 error=%s", type(exc).__name__)
        yield render_sse(
            "error",
            {"code": ERROR_CODE_AI_UNAVAILABLE, "message": ERROR_MESSAGE_AI_UNAVAILABLE},
        )

    if not done_sent:
        yield render_sse(
            "done",
            {"assistantMessageId": None, "runNo": body.run_no, "degraded": True},
        )
