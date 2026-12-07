"""受控工具测试：白名单、参数校验、权限拒绝、超时与调用预算。"""

import asyncio
from typing import Any

from app.schemas.documents import RetrievalHit
from app.services.java_client import JavaClient, ToolResult
from app.tools.registry import (
    TOOL_GET_TICKET_COMMENTS,
    TOOL_GET_TICKET_CONTEXT,
    TOOL_GET_TICKET_HISTORY,
    TOOL_GET_USER_BRIEF,
    TOOL_SEARCH_KNOWLEDGE,
    ToolBudget,
    ToolContext,
    call_tool,
)
from app.tools.ticket_tools import build_tool_registry

from app.core.config import Settings


class FakeJavaClient:
    def __init__(self) -> None:
        self.calls: list[dict[str, Any]] = []
        self.result: ToolResult = ToolResult.success({"ticketNo": "INC-1"})

    async def get_ticket(
        self, ticket_id: int, actor_user_id: int, *, trace_id: str | None = None
    ) -> ToolResult:
        self.calls.append({"tool": TOOL_GET_TICKET_CONTEXT, "ticket_id": ticket_id, "actor": actor_user_id})
        return self.result

    async def get_ticket_history(
        self,
        ticket_id: int,
        limit: int = 10,
        actor_user_id: int | None = None,
        *,
        trace_id: str | None = None,
    ) -> ToolResult:
        self.calls.append({"tool": TOOL_GET_TICKET_HISTORY, "ticket_id": ticket_id, "limit": limit})
        return self.result

    async def get_ticket_comments(
        self,
        ticket_id: int,
        include_internal: bool = False,
        actor_user_id: int | None = None,
        *,
        trace_id: str | None = None,
    ) -> ToolResult:
        self.calls.append(
            {"tool": TOOL_GET_TICKET_COMMENTS, "ticket_id": ticket_id, "internal": include_internal}
        )
        return self.result

    async def get_user_brief(
        self, user_id: int, actor_user_id: int | None = None, *, trace_id: str | None = None
    ) -> ToolResult:
        self.calls.append({"tool": TOOL_GET_USER_BRIEF, "user_id": user_id})
        return self.result


class FakeRagService:
    def __init__(self) -> None:
        self.queries: list[tuple[str, int]] = []

    def search(self, query: str, top_k: int | None = None, **_: Any) -> list[RetrievalHit]:
        self.queries.append((query, top_k or 0))
        return [
            RetrievalHit(
                document_id=21,
                document_title="企业 VPN 使用与故障排查",
                chunk_index=3,
                score=0.82,
                content="请先确认本机网络正常，再更新 VPN 客户端证书。",
            )
        ]

    def build_context(self, hits: Any) -> tuple[str, list[Any]]:  # pragma: no cover - 工具不调用
        return "", []


def _registry(java: FakeJavaClient, rag: FakeRagService):
    return build_tool_registry(java, rag)  # type: ignore[arg-type]


def _context(limit: int = 3) -> ToolContext:
    return ToolContext(actor_user_id=7, budget=ToolBudget(limit))


def test_registry_exposes_only_read_only_whitelist() -> None:
    registry = _registry(FakeJavaClient(), FakeRagService())

    assert set(registry.names()) == {
        TOOL_GET_TICKET_CONTEXT,
        TOOL_GET_TICKET_HISTORY,
        TOOL_GET_TICKET_COMMENTS,
        TOOL_GET_USER_BRIEF,
        TOOL_SEARCH_KNOWLEDGE,
    }


def test_tool_specs_use_camel_case_parameters() -> None:
    registry = _registry(FakeJavaClient(), FakeRagService())

    specs = {item["name"]: item for item in registry.specs()}

    context_schema = specs[TOOL_GET_TICKET_CONTEXT]["parameters"]
    assert "ticketId" in context_schema["properties"]
    search_schema = specs[TOOL_SEARCH_KNOWLEDGE]["parameters"]
    assert {"query", "topK"} <= set(search_schema["properties"])


def test_specs_can_exclude_executed_tool() -> None:
    registry = _registry(FakeJavaClient(), FakeRagService())

    names = [item["name"] for item in registry.specs(exclude=[TOOL_GET_TICKET_CONTEXT])]

    assert TOOL_GET_TICKET_CONTEXT not in names


def test_unknown_tool_is_rejected_without_calling_java() -> None:
    java = FakeJavaClient()

    result = asyncio.run(call_tool(_registry(java, FakeRagService()), "delete_ticket", {"ticketId": 1}, _context()))

    assert result.ok is False
    assert result.error_code == "tool_not_allowed"
    assert java.calls == []


def test_invalid_arguments_are_rejected() -> None:
    java = FakeJavaClient()
    registry = _registry(java, FakeRagService())

    missing = asyncio.run(call_tool(registry, TOOL_GET_TICKET_CONTEXT, {}, _context()))
    too_many = asyncio.run(
        call_tool(registry, TOOL_GET_TICKET_HISTORY, {"ticketId": 1, "limit": 21}, _context())
    )

    assert missing.error_code == "invalid_arguments"
    assert too_many.error_code == "invalid_arguments"
    assert java.calls == []


def test_permission_denied_is_returned_as_structured_failure() -> None:
    java = FakeJavaClient()
    java.result = ToolResult.failure("permission_denied", "超出数据权限范围，无法查看该数据")

    result = asyncio.run(
        call_tool(_registry(java, FakeRagService()), TOOL_GET_TICKET_CONTEXT, {"ticketId": 1001}, _context())
    )

    assert result.ok is False
    assert result.error_code == "permission_denied"
    assert result.data is None


def test_timeout_is_returned_as_structured_failure() -> None:
    java = FakeJavaClient()
    java.result = ToolResult.failure("timeout", "内部接口调用超时")

    result = asyncio.run(
        call_tool(_registry(java, FakeRagService()), TOOL_GET_TICKET_HISTORY, {"ticketId": 1001}, _context())
    )

    assert result.error_code == "timeout"


def test_budget_limits_calls_to_three() -> None:
    java = FakeJavaClient()
    registry = _registry(java, FakeRagService())
    context = _context(limit=3)

    results = [
        asyncio.run(
            call_tool(registry, TOOL_GET_TICKET_CONTEXT, {"ticketId": 1001}, context)
        )
        for _ in range(4)
    ]

    assert [item.ok for item in results] == [True, True, True, False]
    assert results[-1].error_code == "budget_exceeded"
    assert len(java.calls) == 3
    assert context.budget.remaining == 0


def test_search_knowledge_uses_rag_service() -> None:
    rag = FakeRagService()

    result = asyncio.run(
        call_tool(
            _registry(FakeJavaClient(), rag),
            TOOL_SEARCH_KNOWLEDGE,
            {"query": "VPN 连不上", "topK": 3},
            _context(),
        )
    )

    assert result.ok is True
    assert rag.queries == [("VPN 连不上", 3)]
    assert result.data[0]["documentId"] == 21
    assert result.data[0]["snippet"].startswith("请先确认本机网络正常")


def test_get_user_brief_passes_actor() -> None:
    java = FakeJavaClient()

    asyncio.run(call_tool(_registry(java, FakeRagService()), TOOL_GET_USER_BRIEF, {"userId": 12}, _context()))

    assert java.calls[0] == {"tool": TOOL_GET_USER_BRIEF, "user_id": 12}


def test_registry_is_built_from_real_java_client_type() -> None:
    """确保工厂签名与 JavaClient 兼容（不发起真实请求）。"""
    registry = build_tool_registry(JavaClient(Settings()), FakeRagService())  # type: ignore[arg-type]

    assert TOOL_GET_TICKET_CONTEXT in registry.names()
