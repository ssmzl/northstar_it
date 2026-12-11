"""工作流统一执行入口：整体超时、降级、步骤编号与 token 汇总。

对上层只暴露可序列化结果，不返回堆栈；图或模型失败一律降级为可读回答。
"""

import asyncio
import logging
import time
from collections.abc import AsyncIterator
from datetime import datetime
from functools import lru_cache
from typing import Any

from pydantic import Field, ValidationError

from app.core.config import Settings, get_settings
from app.graph.it_chat import build_chat_graph
from app.graph.it_triage import build_triage_graph
from app.graph.nodes import (
    NODE_ANSWER,
    STATUS_SUCCESS,
    ChatGraphNodes,
    TriageGraphNodes,
    _message_text,
)
from app.graph.state import ChatState, TriageState, initial_token_usage
from app.schemas.agent import (
    STATUS_FAILED,
    STATUS_TIMEOUT,
    AgentRunRequest,
    WorkflowCode,
)
from app.schemas.chat import (
    ChatCitation,
    ChatMessage,
    ChatRequest,
    ChatResponse,
    ChatStep,
    ChatUserContext,
    TokenUsage,
)
from app.schemas.common import CamelModel
from app.schemas.triage import TriageRequest, TriageResponse
from app.services.java_client import JavaClient
from app.services.llm import LLMConfigError, MOCK_MODEL_NAME, create_chat_model
from app.services.rag import RagService, get_rag_service
from app.services.triage import TriageResult, TriageService, rule_based_triage
from app.tools.ticket_tools import build_tool_registry

logger = logging.getLogger(__name__)

TRIAGE_TIMEOUT_SECONDS = 60.0
TIME_FORMAT = "%Y-%m-%d %H:%M:%S"

STREAM_EVENT_MESSAGE = "message"
STREAM_EVENT_CITATION = "citation"
STREAM_EVENT_DONE = "done"
STREAM_DELTA_SIZE = 16

CHAT_TIMEOUT_MESSAGE = (
    "抱歉，本次回答处理时间过长已中断。请缩小问题范围后重试，"
    "或提交工单由 IT 服务工程师跟进。"
)
CHAT_FAILED_MESSAGE = (
    "抱歉，AI 服务暂时无法完成本次回答。请稍后重试，或提交工单由 IT 服务工程师处理。"
)
TRIAGE_FAILED_REASON = "分诊服务暂时不可用，已给出基于规则的建议"


class ChatOutcome(ChatResponse):
    """对话结果 + 执行状态（SUCCESS/TIMEOUT/FAILED）。"""

    status: str = STATUS_SUCCESS
    degraded_reason: str | None = None


class TriageOutcome(TriageResponse):
    """分诊结果 + 引用、节点明细与执行状态；references/steps 仅用于工作流回写。"""

    status: str = STATUS_SUCCESS
    degraded_reason: str | None = None
    references: list[ChatCitation] = Field(default_factory=list)
    steps: list[ChatStep] = Field(default_factory=list)


class AgentOutcome(CamelModel):
    run_no: str
    workflow_code: str
    status: str
    output: dict[str, Any] = Field(default_factory=dict)
    steps: list[ChatStep] = Field(default_factory=list)
    error_message: str | None = None
    duration_ms: int = 0
    started_at: datetime
    finished_at: datetime


class WorkflowRunner:
    """持有编译后的图与依赖；图本身无请求状态，可跨请求复用。"""

    def __init__(
        self,
        *,
        settings: Settings,
        rag_service: RagService,
        java_client: JavaClient,
        triage_service: TriageService,
        chat_model: Any | None = None,
    ) -> None:
        self._settings = settings
        self._rag = rag_service
        self._java = java_client
        self._triage = triage_service
        self._model = chat_model
        registry = build_tool_registry(java_client, rag_service)
        self._chat_nodes = ChatGraphNodes(
            settings=settings, rag_service=rag_service, registry=registry, model=chat_model
        )
        self._triage_nodes = TriageGraphNodes(
            rag_service=rag_service, triage_service=triage_service
        )
        self._chat_graph = build_chat_graph(self._chat_nodes)
        self._triage_graph = build_triage_graph(self._triage_nodes)

    @classmethod
    def from_settings(cls, settings: Settings) -> "WorkflowRunner":
        model = _create_model_or_none(settings)
        return cls(
            settings=settings,
            rag_service=get_rag_service(),
            java_client=JavaClient(settings),
            triage_service=TriageService(settings, model),
            chat_model=model,
        )

    @property
    def model_name(self) -> str:
        return MOCK_MODEL_NAME if self._model is None else self._settings.llm_model

    async def run_chat(
        self, payload: ChatRequest, *, timeout_seconds: float | None = None
    ) -> ChatOutcome:
        started = time.perf_counter()
        timeout = _positive(timeout_seconds, self._settings.workflow_timeout_seconds)
        try:
            final_state = await asyncio.wait_for(
                self._chat_graph.ainvoke(_build_chat_state(payload, self.model_name)),
                timeout=timeout,
            )
        except TimeoutError:
            logger.warning("对话工作流整体超时 timeoutSeconds=%s", timeout)
            return _chat_failure(started, CHAT_TIMEOUT_MESSAGE, STATUS_TIMEOUT)
        except Exception as exc:
            logger.warning("对话工作流执行失败 error=%s", type(exc).__name__)
            return _chat_failure(started, CHAT_FAILED_MESSAGE, STATUS_FAILED)

        return ChatOutcome(
            content=str(final_state.get("answer") or CHAT_FAILED_MESSAGE),
            citations=list(final_state.get("citations") or []),
            model_name=str(final_state.get("model_name") or self.model_name),
            latency_ms=_latency_ms(started),
            degraded=bool(final_state.get("degraded")),
            token_usage=_token_usage(final_state.get("token_usage")),
            steps=_normalize_steps(final_state.get("steps") or []),
            status=str(final_state.get("status") or STATUS_SUCCESS),
            degraded_reason=final_state.get("degraded_reason"),
        )

    async def stream_chat(
        self, payload: ChatRequest, *, timeout_seconds: float | None = None
    ) -> AsyncIterator[tuple[str, dict[str, Any]]]:
        """逐 token 输出回答增量，结束后补发引用与终态事件。

        事件顺序与同步接口一致：message* → citation* → done；
        模板/降级回答没有模型 token 流，按固定长度切分最终回答后补发。
        """
        started = time.perf_counter()
        timeout = _positive(timeout_seconds, self._settings.workflow_timeout_seconds)
        initial = _build_chat_state(payload, self.model_name)
        streamed: list[str] = []
        final_state: dict[str, Any] | None = None
        try:
            async with asyncio.timeout(timeout):
                async for mode, chunk in self._chat_graph.astream(
                    initial, stream_mode=["messages", "values"]
                ):
                    if mode == "messages":
                        message, metadata = chunk
                        # 只转发回答节点的模型 token，工具规划等节点的输出不进对话
                        if (
                            not isinstance(metadata, dict)
                            or metadata.get("langgraph_node") != NODE_ANSWER
                        ):
                            continue
                        delta = _message_text(message)
                        if delta:
                            streamed.append(delta)
                            yield STREAM_EVENT_MESSAGE, {"delta": delta}
                    elif isinstance(chunk, dict):
                        final_state = chunk
        except TimeoutError:
            logger.warning("对话流式工作流整体超时 timeoutSeconds=%s", timeout)
            raise

        if final_state is None:
            raise RuntimeError("对话工作流未返回最终状态")

        answer = str(final_state.get("answer") or "")
        if not streamed:
            for delta in _split_deltas(answer):
                yield STREAM_EVENT_MESSAGE, {"delta": delta}

        citations = [
            item.model_dump(by_alias=True) for item in (final_state.get("citations") or [])
        ]
        for citation in citations:
            yield STREAM_EVENT_CITATION, citation

        yield STREAM_EVENT_DONE, {
            "assistantMessageId": None,
            "runNo": payload.run_no,
            "degraded": bool(final_state.get("degraded")),
            "modelName": str(final_state.get("model_name") or self.model_name),
            # 完整回答供上层以终态覆盖已接收的增量（模型中途失败时会替换为降级答案）
            "content": answer,
            "tokenUsage": _token_usage(final_state.get("token_usage")).model_dump(),
            "citations": citations,
        }

    async def run_triage(
        self, payload: TriageRequest, *, timeout_seconds: float | None = None
    ) -> TriageOutcome:
        started = time.perf_counter()
        timeout = min(
            _positive(timeout_seconds, self._settings.workflow_timeout_seconds),
            TRIAGE_TIMEOUT_SECONDS,
        )
        initial: TriageState = {
            "title": payload.title,
            "description": payload.description,
            "ticket_type": payload.type,
            "ticket_id": payload.ticket_id,
            "query": "",
            "contexts": "",
            "citations": [],
            "result": None,
            "model_name": self._triage.model_name,
            "degraded": False,
            "degraded_reason": None,
            "steps": [],
            "token_usage": initial_token_usage(),
            "status": STATUS_SUCCESS,
        }
        try:
            final_state = await asyncio.wait_for(
                self._triage_graph.ainvoke(initial), timeout=timeout
            )
        except TimeoutError:
            logger.warning("分诊工作流整体超时 timeoutSeconds=%s", timeout)
            return _triage_failure(payload, started, STATUS_TIMEOUT)
        except Exception as exc:
            logger.warning("分诊工作流执行失败 error=%s", type(exc).__name__)
            return _triage_failure(payload, started, STATUS_FAILED)

        result = final_state.get("result")
        if not isinstance(result, dict):
            return _triage_failure(payload, started, STATUS_FAILED)
        return TriageOutcome(
            suggested_type=result["suggestedType"],
            suggested_priority=result["suggestedPriority"],
            issue_category=result["issueCategory"],
            confidence=float(result["confidence"]),
            reason=result["reason"],
            model_name=str(final_state.get("model_name") or self._triage.model_name),
            latency_ms=_latency_ms(started),
            degraded=bool(final_state.get("degraded")),
            status=str(final_state.get("status") or STATUS_SUCCESS),
            degraded_reason=final_state.get("degraded_reason"),
            references=list(final_state.get("citations") or []),
            steps=_normalize_steps(final_state.get("steps") or []),
        )

    async def run_agent(
        self,
        workflow_code: WorkflowCode,
        workflow_input: dict[str, Any],
        user_context: ChatUserContext,
        run_no: str,
        *,
        timeout_seconds: float | None = None,
    ) -> AgentOutcome:
        started_at = datetime.now()
        started = time.perf_counter()
        if workflow_code == "it_chat":
            outcome = await self._run_agent_chat(
                workflow_input, user_context, run_no, timeout_seconds
            )
        elif workflow_code == "it_triage":
            outcome = await self._run_agent_triage(workflow_input, timeout_seconds)
        else:  # pragma: no cover - 路由层已用枚举校验
            outcome = _agent_failure("不支持的工作流编码")
        return AgentOutcome(
            run_no=run_no,
            workflow_code=workflow_code,
            status=outcome.status,
            output=outcome.output,
            steps=outcome.steps,
            error_message=outcome.error_message,
            duration_ms=_latency_ms(started),
            started_at=started_at,
            finished_at=datetime.now(),
        )

    async def _run_agent_chat(
        self,
        workflow_input: dict[str, Any],
        user_context: ChatUserContext,
        run_no: str,
        timeout_seconds: float | None,
    ) -> "_AgentResult":
        question = str(
            workflow_input.get("question") or workflow_input.get("content") or ""
        ).strip()
        if not question:
            return _agent_failure("工作流输入缺少 question")
        ticket_id = _optional_positive_int(workflow_input.get("ticketId"))
        mode = str(workflow_input.get("mode") or "AUTO").upper()
        if mode not in ("AUTO", "KNOWLEDGE_QA", "TICKET_ASSIST"):
            mode = "AUTO"
        payload = ChatRequest(
            conversation_id=_optional_positive_int(workflow_input.get("conversationId")),
            messages=[ChatMessage(role="user", content=question[:2000])],
            user_context=user_context,
            ticket_id=ticket_id,
            mode=mode,  # type: ignore[arg-type]
            run_no=run_no,
        )
        outcome = await self.run_chat(payload, timeout_seconds=timeout_seconds)
        error_message = None
        if outcome.status != STATUS_SUCCESS:
            error_message = outcome.degraded_reason or "对话工作流未正常完成"
        return _AgentResult(
            status=outcome.status,
            output={
                "answer": outcome.content,
                "citations": [item.model_dump(by_alias=True) for item in outcome.citations],
                "degraded": outcome.degraded,
            },
            steps=outcome.steps,
            error_message=error_message,
        )

    async def _run_agent_triage(
        self, workflow_input: dict[str, Any], timeout_seconds: float | None
    ) -> "_AgentResult":
        try:
            payload = TriageRequest(
                ticket_id=_optional_positive_int(workflow_input.get("ticketId")),
                title=str(workflow_input.get("title") or "").strip(),
                description=str(workflow_input.get("description") or "").strip(),
                type=_optional_triage_type(workflow_input.get("type")),
                trace_id=str(workflow_input.get("traceId") or ""),
            )
        except ValidationError:
            return _agent_failure("工作流输入缺少合法的 title/description")
        outcome = await self.run_triage(payload, timeout_seconds=timeout_seconds)
        error_message = None
        if outcome.status != STATUS_SUCCESS:
            error_message = outcome.degraded_reason or "分诊工作流未正常完成"
        return _AgentResult(
            status=outcome.status,
            output={
                "suggestedType": outcome.suggested_type,
                "suggestedPriority": outcome.suggested_priority,
                "issueCategory": outcome.issue_category,
                "confidence": outcome.confidence,
                "reason": outcome.reason,
                "modelName": outcome.model_name,
                "degraded": outcome.degraded,
                "references": [
                    item.model_dump(by_alias=True) for item in outcome.references
                ],
            },
            steps=outcome.steps,
            error_message=error_message,
        )

    async def execute_agent_run(self, payload: AgentRunRequest) -> None:
        """后台任务：执行工作流并按 Java 契约回写运行与节点记录。"""
        try:
            outcome = await self.run_agent(
                payload.workflow_code,
                payload.input,
                payload.user_context,
                payload.run_no,
                timeout_seconds=payload.timeout_seconds,
            )
        except Exception as exc:  # 后台任务不能抛出，避免影响进程
            logger.warning("工作流后台执行异常 error=%s", type(exc).__name__)
            outcome = None

        callback = build_callback_payload(payload, outcome)
        await self._java.post_agent_run(
            callback,
            payload.callback_url,
            actor_user_id=payload.user_context.user_id,
            trace_id=payload.trace_id,
        )


class _AgentResult(CamelModel):
    status: str
    output: dict[str, Any] = Field(default_factory=dict)
    steps: list[ChatStep] = Field(default_factory=list)
    error_message: str | None = None


def build_callback_payload(
    payload: AgentRunRequest, outcome: AgentOutcome | None
) -> dict[str, Any]:
    """组装 Java AgentRunCallbackRequest：字段与 docs/api-contracts.md 第 12 节一致。"""
    if outcome is None:
        status = STATUS_FAILED
        output: dict[str, Any] = {}
        steps: list[ChatStep] = []
        error_message: str | None = "工作流执行异常"
        started_at = datetime.now()
        finished_at = started_at
        duration_ms = 0
    else:
        status = outcome.status
        output = outcome.output
        steps = outcome.steps
        error_message = outcome.error_message
        started_at = outcome.started_at
        finished_at = outcome.finished_at
        duration_ms = outcome.duration_ms
    return {
        "runNo": payload.run_no,
        "workflowCode": payload.workflow_code,
        "workflowVersion": 1,
        "status": status,
        "traceId": payload.trace_id,
        "input": payload.input,
        "output": output,
        "startedAt": started_at.strftime(TIME_FORMAT),
        "finishedAt": finished_at.strftime(TIME_FORMAT),
        "durationMs": duration_ms,
        "errorMessage": error_message,
        "steps": [step.model_dump(by_alias=True) for step in steps],
    }


def _build_chat_state(payload: ChatRequest, model_name: str) -> ChatState:
    messages = payload.messages
    question = messages[-1].content.strip()
    history = [{"role": item.role, "content": item.content} for item in messages[:-1]]
    return {
        "question": question,
        "messages": history,
        "intent": "",
        "has_ticket": payload.ticket_id is not None,
        "ticket_id": payload.ticket_id,
        "mode": payload.mode,
        "actor_user_id": payload.user_context.user_id,
        "user_context_text": _user_context_text(payload.user_context),
        "contexts": "",
        "citations": [],
        "hits": [],
        "ticket_context": None,
        "tool_results": [],
        "answer": "",
        "model_name": model_name,
        "degraded": False,
        "degraded_reason": None,
        "steps": [],
        "token_usage": initial_token_usage(),
        "status": STATUS_SUCCESS,
    }


def _user_context_text(context: ChatUserContext) -> str:
    parts = [part for part in (context.real_name, context.department_name) if part]
    if context.role_codes:
        parts.append("角色 " + "/".join(context.role_codes[:5]))
    return "，".join(parts)


def _chat_failure(started: float, content: str, status: str) -> ChatOutcome:
    return ChatOutcome(
        content=content,
        citations=[],
        model_name=MOCK_MODEL_NAME,
        latency_ms=_latency_ms(started),
        degraded=True,
        token_usage=TokenUsage(),
        steps=[],
        status=status,
        degraded_reason="timeout" if status == STATUS_TIMEOUT else "failed",
    )


def _triage_failure(
    payload: TriageRequest, started: float, status: str
) -> TriageOutcome:
    fallback: TriageResult = rule_based_triage(
        payload.title, payload.description, payload.type
    )
    return TriageOutcome(
        suggested_type=fallback.suggested_type,
        suggested_priority=fallback.suggested_priority,
        issue_category=fallback.issue_category,
        confidence=fallback.confidence,
        reason=fallback.reason,
        model_name=MOCK_MODEL_NAME,
        latency_ms=_latency_ms(started),
        degraded=True,
        status=status,
        degraded_reason=TRIAGE_FAILED_REASON,
        references=[],
    )


def _agent_failure(message: str) -> "_AgentResult":
    return _AgentResult(
        status=STATUS_FAILED, output={"errorMessage": message}, steps=[], error_message=message
    )


def _normalize_steps(raw: list[dict[str, Any]]) -> list[ChatStep]:
    steps: list[ChatStep] = []
    for index, item in enumerate(raw, start=1):
        data = dict(item)
        data["seq"] = index
        steps.append(ChatStep.model_validate(data))
    return steps


def _token_usage(raw: Any) -> TokenUsage:
    if not isinstance(raw, dict):
        return TokenUsage()
    return TokenUsage(
        prompt=int(raw.get("prompt") or 0), completion=int(raw.get("completion") or 0)
    )


def _latency_ms(started: float) -> int:
    return int(round((time.perf_counter() - started) * 1000))


def _split_deltas(text: str, size: int = STREAM_DELTA_SIZE) -> list[str]:
    """无模型 token 流时按固定长度切分最终回答，保持前端一致的增量协议。"""
    content = text or ""
    if not content:
        return []
    return [content[index : index + size] for index in range(0, len(content), size)]


def _positive(value: float | None, default: float) -> float:
    if value is None:
        return default
    candidate = float(value)
    return candidate if candidate > 0 else default


def _optional_positive_int(value: Any) -> int | None:
    try:
        parsed = int(value)
    except (TypeError, ValueError):
        return None
    return parsed if parsed > 0 else None


def _optional_triage_type(value: Any) -> Any:
    candidate = str(value or "").strip().upper()
    return candidate if candidate in ("INCIDENT", "ACCESS_REQUEST", "SERVICE_REQUEST") else None


def _create_model_or_none(settings: Settings):
    """模型配置缺失或供应商不支持时降级为 Mock，不影响接口可用性。"""
    try:
        return create_chat_model(settings)
    except LLMConfigError as exc:
        logger.warning("模型配置不可用，降级为 Mock 实现 reason=%s", exc.message)
        return None


@lru_cache(maxsize=1)
def get_workflow_runner() -> WorkflowRunner:
    return WorkflowRunner.from_settings(get_settings())


__all__ = [
    "AgentOutcome",
    "ChatOutcome",
    "TriageOutcome",
    "WorkflowRunner",
    "build_callback_payload",
    "get_workflow_runner",
]
