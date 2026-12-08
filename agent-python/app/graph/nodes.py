"""LangGraph 节点实现：意图识别、受控工具、知识检索、回答汇总与工单分诊。

每个节点都用 monotonic 计时并登记 step；节点内部异常只标记 FAILED 并走降级路径，
不向上抛异常，整体超时由 runner 统一处理。
"""

import asyncio
import json
import logging
import time
from collections.abc import Sequence
from functools import partial
from typing import Any

from langchain_core.language_models import BaseChatModel
from langchain_core.messages import AIMessage, BaseMessage, HumanMessage, SystemMessage

from app.core.config import Settings
from app.graph.state import ChatState, StepDict, TriageState
from app.prompts.chat import CHAT_SYSTEM_PROMPT, TOOL_PLANNER_PROMPT, wrap_untrusted
from app.schemas.chat import ChatCitation
from app.schemas.documents import RetrievalHit
from app.services.java_client import ToolResult
from app.services.llm import (
    MOCK_MODEL_NAME,
    classify_intent,
    compose_mock_answer,
    estimate_tokens,
    extract_tool_calls,
)
from app.services.rag import RagService
from app.services.triage import TriageResult, TriageService, rule_based_triage
from app.tools.registry import (
    MAX_TOOL_CALLS,
    TOOL_GET_TICKET_CONTEXT,
    TOOL_GET_TICKET_HISTORY,
    ToolBudget,
    ToolContext,
    ToolRegistry,
    call_tool,
)

logger = logging.getLogger(__name__)

NODE_INTENT = "intent"
NODE_TICKET_CONTEXT = "ticket_context"
NODE_RETRIEVE = "retrieve"
NODE_ANSWER = "answer"
NODE_CLASSIFY = "classify"
NODE_FINALIZE = "finalize"

TYPE_RULE = "RULE"
TYPE_TOOL = "TOOL"
TYPE_RETRIEVE = "RETRIEVE"
TYPE_LLM = "LLM"
TYPE_TEMPLATE = "TEMPLATE"
TYPE_SUMMARY = "SUMMARY"

STATUS_SUCCESS = "SUCCESS"
STATUS_FAILED = "FAILED"

REASON_NO_HIT = "no_knowledge_hit"
REASON_RETRIEVAL_FAILED = "retrieval_failed"
REASON_MODEL_UNAVAILABLE = "model_unavailable"
REASON_TICKET_PERMISSION = "ticket_permission_denied"
REASON_TICKET_TOOL_FAILED = "ticket_tool_failed"

TOOL_PLANNER_MAX_CALLS = 1
TICKET_HISTORY_LIMIT = 5
_DESCRIPTION_MAX_CHARS = 200
_TOOL_RESULT_MAX_CHARS = 800

SMALLTALK_REPLY = (
    "你好，我是 Northstar IT 智能助手。请描述遇到的具体问题（例如 VPN 连不上、申请代码仓库权限），"
    "我会先检索知识库给出自查步骤，并提示是否需要提交工单由 IT 服务工程师跟进。"
)
TICKET_PERMISSION_NOTICE = "数据权限不足，无法查看该工单的详情。"


def _step(
    node_name: str,
    node_type: str,
    status: str,
    started: float,
    token_usage: int = 0,
) -> StepDict:
    """登记节点执行明细；seq 由 runner 按执行顺序统一编号。"""
    return {
        "nodeName": node_name,
        "nodeType": node_type,
        "seq": 0,
        "status": status,
        "durationMs": int(round((time.perf_counter() - started) * 1000)),
        "tokenUsage": max(0, int(token_usage)),
    }


def _usage_of(message: Any) -> tuple[int, int]:
    metadata = getattr(message, "usage_metadata", None)
    if isinstance(metadata, dict):
        prompt = int(metadata.get("input_tokens") or 0)
        completion = int(metadata.get("output_tokens") or 0)
        if prompt or completion:
            return prompt, completion
    return 0, 0


def _message_text(message: Any) -> str:
    content = getattr(message, "content", "")
    if isinstance(content, str):
        return content
    if isinstance(content, list):
        parts: list[str] = []
        for item in content:
            if isinstance(item, str):
                parts.append(item)
            elif isinstance(item, dict) and isinstance(item.get("text"), str):
                parts.append(item["text"])
        return "".join(parts)
    return str(content or "")


def _record(name: str, result: ToolResult) -> dict[str, Any]:
    """工具结果的内部记录：保留可解释的错误原因，避免把工具失败当成图异常。"""
    return {
        "name": name,
        "ok": result.ok,
        "data": result.data,
        "errorCode": result.error_code,
        "errorMessage": result.error_message,
    }


def _usage_tokens(prompt: int, completion: int) -> dict[str, int]:
    return {"prompt": max(0, prompt), "completion": max(0, completion)}


def _render_tool_results(records: Sequence[dict[str, Any]]) -> str:
    lines: list[str] = []
    for record in records:
        name = str(record.get("name") or "")
        if record.get("ok"):
            lines.append(f"[{name}] {_json_text(record.get('data'))}")
        else:
            lines.append(f"[{name}] 调用失败：{record.get('errorMessage') or '未知原因'}")
    return "\n".join(lines)


def _json_text(value: Any) -> str:
    try:
        text = json.dumps(value, ensure_ascii=False, default=str)
    except (TypeError, ValueError):
        text = str(value)
    if len(text) <= _TOOL_RESULT_MAX_CHARS:
        return text
    return text[:_TOOL_RESULT_MAX_CHARS] + "…"


def _collapse(text: Any) -> str:
    return " ".join(str(text or "").split())


def render_ticket_context(summary: Any, records: Sequence[dict[str, Any]]) -> str:
    """把工单摘要与最近历史压成可读文本，供 Mock 回答与模型提示复用。"""
    if not isinstance(summary, dict):
        return ""
    ticket_no = _collapse(summary.get("ticketNo"))
    title = _collapse(summary.get("title"))
    head = f"工单 {ticket_no}《{title}》".strip()
    parts = [head]

    meta: list[str] = []
    for key, label in (
        ("type", "类型"),
        ("priority", "优先级"),
        ("status", "状态"),
        ("applicantName", "提交人"),
        ("assigneeName", "处理人"),
        ("createdAt", "创建时间"),
    ):
        value = _collapse(summary.get(key))
        if value:
            meta.append(f"{label}={value}")
    if meta:
        parts.append("；".join(meta))

    description = _collapse(summary.get("description"))
    if description:
        parts.append(f"描述：{description[:_DESCRIPTION_MAX_CHARS]}")

    for record in records:
        if record.get("name") != TOOL_GET_TICKET_HISTORY or not record.get("ok"):
            continue
        entries = record.get("data")
        if not isinstance(entries, list):
            continue
        lines: list[str] = []
        for item in entries[:3]:
            if not isinstance(item, dict):
                continue
            line = " ".join(
                part
                for part in (
                    _collapse(item.get("createdAt")),
                    _collapse(item.get("action")),
                    f"{_collapse(item.get('fromStatus'))}→{_collapse(item.get('toStatus'))}".strip("→"),
                    _collapse(item.get("operatorName")),
                )
                if part
            )
            if line:
                lines.append(line)
        if lines:
            parts.append("最近处理记录：" + " | ".join(lines))
    return "\n".join(part for part in parts if part)


class ChatGraphNodes:
    """对话图节点；依赖通过构造函数注入，便于用 Fake 实现做离线测试。"""

    def __init__(
        self,
        *,
        settings: Settings,
        rag_service: RagService,
        registry: ToolRegistry,
        model: BaseChatModel | None,
    ) -> None:
        self._settings = settings
        self._rag = rag_service
        self._registry = registry
        self._model = model

    @property
    def model_name(self) -> str:
        return MOCK_MODEL_NAME if self._model is None else self._settings.llm_model

    async def intent(self, state: ChatState) -> dict[str, Any]:
        started = time.perf_counter()
        question = _collapse(state.get("question"))
        has_ticket = bool(state.get("ticket_id"))
        intent = classify_intent(question, has_ticket=has_ticket)
        mode = (state.get("mode") or "AUTO").upper()
        if mode == "KNOWLEDGE_QA" and intent != "SMALLTALK":
            intent = "KNOWLEDGE_QA"
        elif mode == "TICKET_ASSIST":
            intent = "TICKET_ASSIST"
        return {
            "intent": intent,
            "has_ticket": has_ticket,
            "model_name": self.model_name,
            "steps": [_step(NODE_INTENT, TYPE_RULE, STATUS_SUCCESS, started)],
        }

    async def ticket_context(self, state: ChatState) -> dict[str, Any]:
        started = time.perf_counter()
        ticket_id = int(state.get("ticket_id") or 0)
        actor_user_id = int(state.get("actor_user_id") or 0)
        if ticket_id <= 0 or actor_user_id <= 0:
            return {
                "ticket_context": None,
                "degraded": True,
                "degraded_reason": REASON_TICKET_TOOL_FAILED,
                "steps": [_step(NODE_TICKET_CONTEXT, TYPE_TOOL, STATUS_FAILED, started)],
            }

        context = ToolContext(
            actor_user_id=actor_user_id, budget=ToolBudget(MAX_TOOL_CALLS)
        )
        records, usage = await self._collect_ticket_tools(
            ticket_id, _collapse(state.get("question")), context
        )
        summary = next(
            (
                record["data"]
                for record in records
                if record["name"] == TOOL_GET_TICKET_CONTEXT and record["ok"]
            ),
            None,
        )
        permission_denied = any(
            record.get("errorCode") == "permission_denied" for record in records
        )

        update: dict[str, Any] = {"tool_results": records}
        if permission_denied:
            update.update(
                {
                    "ticket_context": TICKET_PERMISSION_NOTICE,
                    "degraded": True,
                    "degraded_reason": REASON_TICKET_PERMISSION,
                }
            )
            status = STATUS_FAILED
        elif summary is None:
            update.update(
                {
                    "ticket_context": None,
                    "degraded": True,
                    "degraded_reason": REASON_TICKET_TOOL_FAILED,
                }
            )
            status = STATUS_FAILED
        else:
            update["ticket_context"] = render_ticket_context(summary, records)
            status = STATUS_SUCCESS
        prompt, completion = usage
        update["steps"] = [
            _step(
                NODE_TICKET_CONTEXT,
                TYPE_TOOL,
                status,
                started,
                token_usage=prompt + completion,
            )
        ]
        update["token_usage"] = _usage_tokens(prompt, completion)
        return update

    async def _collect_ticket_tools(
        self, ticket_id: int, question: str, context: ToolContext
    ) -> tuple[list[dict[str, Any]], tuple[int, int]]:
        records: list[dict[str, Any]] = []
        summary = await call_tool(
            self._registry, TOOL_GET_TICKET_CONTEXT, {"ticketId": ticket_id}, context
        )
        records.append(_record(TOOL_GET_TICKET_CONTEXT, summary))
        if not summary.ok:
            return records, (0, 0)

        if self._model is None:
            # Mock 模式跳过模型选择，直接执行服务端决定的第二个工具
            history = await call_tool(
                self._registry,
                TOOL_GET_TICKET_HISTORY,
                {"ticketId": ticket_id, "limit": TICKET_HISTORY_LIMIT},
                context,
            )
            records.append(_record(TOOL_GET_TICKET_HISTORY, history))
            return records, (0, 0)

        planned, usage = await self._plan_tool_call(question, ticket_id, context)
        records.extend(planned)
        return records, usage

    async def _plan_tool_call(
        self, question: str, ticket_id: int, context: ToolContext
    ) -> tuple[list[dict[str, Any]], tuple[int, int]]:
        """真实模型可用时用 bind_tools 让模型选择最多 1 个白名单工具。"""
        model = self._model
        if model is None:  # pragma: no cover - 调用方已保证
            return [], (0, 0)
        try:
            planner = model.bind_tools(self._registry.specs())
            message = await planner.ainvoke(
                [
                    SystemMessage(content=TOOL_PLANNER_PROMPT),
                    HumanMessage(
                        content=f"用户问题：{question}\n当前工单主键：{ticket_id}"
                    ),
                ]
            )
        except Exception as exc:
            logger.warning("工具规划失败，跳过模型选择 error=%s", type(exc).__name__)
            return [], (0, 0)

        prompt, completion = _usage_of(message)
        records: list[dict[str, Any]] = []
        for call in extract_tool_calls(message)[:TOOL_PLANNER_MAX_CALLS]:
            if call["name"] == TOOL_GET_TICKET_CONTEXT:
                continue  # 已执行过摘要，不重复调用
            result = await call_tool(self._registry, call["name"], call["args"], context)
            records.append(_record(call["name"], result))
        return records, (prompt, completion)

    async def retrieve(self, state: ChatState) -> dict[str, Any]:
        started = time.perf_counter()
        question = _collapse(state.get("question"))
        try:
            hits = await asyncio.to_thread(self._rag.search, question)
            contexts, _ = await asyncio.to_thread(self._rag.build_context, hits)
        except Exception as exc:
            logger.warning("知识检索失败，进入降级路径 error=%s", type(exc).__name__)
            return {
                "hits": [],
                "contexts": "",
                "citations": [],
                "degraded": True,
                "degraded_reason": REASON_RETRIEVAL_FAILED,
                "steps": [_step(NODE_RETRIEVE, TYPE_RETRIEVE, STATUS_FAILED, started)],
            }

        citations = [_citation(hit) for hit in hits]
        update: dict[str, Any] = {
            "hits": list(hits),
            "contexts": contexts,
            "citations": citations,
            "steps": [_step(NODE_RETRIEVE, TYPE_RETRIEVE, STATUS_SUCCESS, started)],
        }
        if not hits:
            update["degraded"] = True
            update["degraded_reason"] = REASON_NO_HIT
        return update

    async def answer(self, state: ChatState) -> dict[str, Any]:
        started = time.perf_counter()
        question = _collapse(state.get("question"))
        hits: list[RetrievalHit] = list(state.get("hits") or [])
        ticket_context = state.get("ticket_context")

        if state.get("intent") == "SMALLTALK":
            completion = estimate_tokens(SMALLTALK_REPLY)
            return {
                "answer": SMALLTALK_REPLY,
                "steps": [
                    _step(NODE_ANSWER, TYPE_TEMPLATE, STATUS_SUCCESS, started, completion)
                ],
                "token_usage": _usage_tokens(0, completion),
            }

        if self._model is None:
            return self._mock_answer(question, hits, ticket_context, started)

        try:
            messages = self._build_answer_messages(state)
            response = await self._model.ainvoke(messages)
            text = _message_text(response).strip()
            if not text:
                raise ValueError("模型返回空内容")
        except Exception as exc:
            logger.warning("模型回答失败，改用检索结果降级 error=%s", type(exc).__name__)
            update = self._mock_answer(question, hits, ticket_context, started, failed=True)
            update["degraded"] = True
            update["degraded_reason"] = REASON_MODEL_UNAVAILABLE
            return update

        prompt, completion = _usage_of(response)
        if not prompt and not completion:  # 供应商未返回用量时按字符估算
            prompt = estimate_tokens(CHAT_SYSTEM_PROMPT + question)
            completion = estimate_tokens(text)
        return {
            "answer": text,
            "steps": [
                _step(NODE_ANSWER, TYPE_LLM, STATUS_SUCCESS, started, prompt + completion)
            ],
            "token_usage": _usage_tokens(prompt, completion),
        }

    def _mock_answer(
        self,
        question: str,
        hits: Sequence[RetrievalHit],
        ticket_context: str | None,
        started: float,
        *,
        failed: bool = False,
    ) -> dict[str, Any]:
        answer = compose_mock_answer(question, hits, ticket_context)
        completion = estimate_tokens(answer)
        update: dict[str, Any] = {
            "answer": answer,
            "steps": [
                _step(
                    NODE_ANSWER,
                    TYPE_TEMPLATE,
                    STATUS_FAILED if failed else STATUS_SUCCESS,
                    started,
                    completion,
                )
            ],
            "token_usage": _usage_tokens(0, completion),
        }
        if failed:
            # 模型调用失败后答案由模板生成，不能把配置里的真实模型记为答案作者
            update["model_name"] = MOCK_MODEL_NAME
        return update

    def _build_answer_messages(self, state: ChatState) -> list[BaseMessage]:
        question = _collapse(state.get("question"))
        materials: list[str] = []
        contexts = state.get("contexts") or ""
        if contexts:
            materials.append(wrap_untrusted("知识资料", contexts))
        tool_text = _render_tool_results(state.get("tool_results") or [])
        if tool_text:
            materials.append(wrap_untrusted("工具结果", tool_text))
        user_context_text = _collapse(state.get("user_context_text"))
        if user_context_text:
            materials.append(f"提问人：{user_context_text}")

        content = question
        if materials:
            content = question + "\n\n" + "\n\n".join(materials)

        messages: list[BaseMessage] = [SystemMessage(content=CHAT_SYSTEM_PROMPT)]
        for item in state.get("messages") or []:
            role = str(item.get("role") or "")
            text = str(item.get("content") or "")
            if not text:
                continue
            messages.append(
                HumanMessage(content=text) if role == "user" else AIMessage(content=text)
            )
        messages.append(HumanMessage(content=content))
        return messages

    async def finalize(self, state: ChatState) -> dict[str, Any]:
        started = time.perf_counter()
        return {
            "status": state.get("status") or STATUS_SUCCESS,
            "citations": list(state.get("citations") or []),
            "answer": state.get("answer") or "",
            "steps": [_step(NODE_FINALIZE, TYPE_SUMMARY, STATUS_SUCCESS, started)],
        }


class TriageGraphNodes:
    """分诊图节点：工单标题/描述视为不可信资料，只产出建议。"""

    def __init__(
        self,
        *,
        rag_service: RagService,
        triage_service: TriageService,
    ) -> None:
        self._rag = rag_service
        self._triage = triage_service

    @property
    def model_name(self) -> str:
        return self._triage.model_name

    async def triage_intent(self, state: TriageState) -> dict[str, Any]:
        started = time.perf_counter()
        title = _collapse(state.get("title"))
        description = _collapse(state.get("description"))
        query = f"{title} {description}".strip()
        return {
            "query": query[:500],
            "model_name": self.model_name,
            "steps": [_step(NODE_INTENT, TYPE_RULE, STATUS_SUCCESS, started)],
        }

    async def retrieve(self, state: TriageState) -> dict[str, Any]:
        started = time.perf_counter()
        query = _collapse(state.get("query"))
        try:
            hits = await asyncio.to_thread(self._rag.search, query)
            contexts, _ = await asyncio.to_thread(self._rag.build_context, hits)
        except Exception as exc:
            logger.warning("分诊检索失败，跳过知识引用 error=%s", type(exc).__name__)
            return {
                "contexts": "",
                "citations": [],
                "degraded": True,
                "degraded_reason": REASON_RETRIEVAL_FAILED,
                "steps": [_step(NODE_RETRIEVE, TYPE_RETRIEVE, STATUS_FAILED, started)],
            }
        return {
            "contexts": contexts,
            "citations": [_citation(hit) for hit in hits],
            "steps": [_step(NODE_RETRIEVE, TYPE_RETRIEVE, STATUS_SUCCESS, started)],
        }

    async def classify(self, state: TriageState) -> dict[str, Any]:
        started = time.perf_counter()
        title = _collapse(state.get("title"))
        description = _collapse(state.get("description"))
        ticket_type = state.get("ticket_type")
        try:
            outcome = await asyncio.to_thread(
                partial(
                    self._triage.triage,
                    title=title,
                    description=description,
                    ticket_type=ticket_type,
                )
            )
        except Exception as exc:  # 模型配置异常等，回退规则
            logger.warning("分诊执行失败，回退规则 error=%s", type(exc).__name__)
            result: TriageResult = rule_based_triage(title, description, ticket_type)
            return self._classify_update(result, MOCK_MODEL_NAME, True, started)

        return self._classify_update(
            outcome.result, outcome.model_name, outcome.degraded, started
        )

    def _classify_update(
        self,
        result: TriageResult,
        model_name: str,
        degraded: bool,
        started: float,
    ) -> dict[str, Any]:
        payload = result.model_dump(by_alias=True)
        prompt = estimate_tokens(f"{result.issue_category}{result.reason}")
        completion = estimate_tokens(result.reason)
        update: dict[str, Any] = {
            "result": payload,
            "model_name": model_name,
            "steps": [
                _step(
                    NODE_CLASSIFY,
                    TYPE_LLM,
                    STATUS_FAILED if degraded else STATUS_SUCCESS,
                    started,
                    prompt + completion,
                )
            ],
            "token_usage": _usage_tokens(prompt, completion),
        }
        if degraded:
            update["degraded"] = True
            update["degraded_reason"] = REASON_MODEL_UNAVAILABLE
        return update

    async def finalize(self, state: TriageState) -> dict[str, Any]:
        started = time.perf_counter()
        return {
            "status": state.get("status") or STATUS_SUCCESS,
            "citations": list(state.get("citations") or []),
            "steps": [_step(NODE_FINALIZE, TYPE_SUMMARY, STATUS_SUCCESS, started)],
        }


def _citation(hit: RetrievalHit) -> ChatCitation:
    return ChatCitation(
        document_id=hit.document_id,
        document_title=hit.document_title,
        chunk_index=hit.chunk_index,
        score=hit.score,
    )
