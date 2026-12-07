"""受控只读工具注册表：白名单、参数校验与单次请求调用预算。

工具只读：不提供任何写操作，也不允许模型自行决定权限范围。
"""

import logging
from collections.abc import Awaitable, Callable, Iterable, Mapping
from dataclasses import dataclass
from typing import Any

from pydantic import Field, ValidationError

from app.schemas.common import CamelModel
from app.services.java_client import ToolResult

logger = logging.getLogger(__name__)

MAX_TOOL_CALLS = 3
MAX_HISTORY_LIMIT = 20
MAX_SEARCH_TOP_K = 10
MAX_SEARCH_QUERY_LENGTH = 500

TOOL_GET_TICKET_CONTEXT = "get_ticket_context"
TOOL_GET_TICKET_HISTORY = "get_ticket_history"
TOOL_GET_TICKET_COMMENTS = "get_ticket_comments"
TOOL_GET_USER_BRIEF = "get_user_brief"
TOOL_SEARCH_KNOWLEDGE = "search_knowledge"

ERROR_TOOL_NOT_ALLOWED = "tool_not_allowed"
ERROR_INVALID_ARGUMENTS = "invalid_arguments"
ERROR_BUDGET_EXCEEDED = "budget_exceeded"
ERROR_TOOL_FAILED = "tool_error"


class GetTicketContextArgs(CamelModel):
    ticket_id: int = Field(ge=1, description="工单主键")


class GetTicketHistoryArgs(CamelModel):
    ticket_id: int = Field(ge=1, description="工单主键")
    limit: int = Field(default=10, ge=1, le=MAX_HISTORY_LIMIT, description="返回条数")


class GetTicketCommentsArgs(CamelModel):
    ticket_id: int = Field(ge=1, description="工单主键")
    include_internal: bool = Field(default=False, description="是否包含内部评论")


class GetUserBriefArgs(CamelModel):
    user_id: int = Field(ge=1, description="用户主键")


class SearchKnowledgeArgs(CamelModel):
    query: str = Field(min_length=1, max_length=MAX_SEARCH_QUERY_LENGTH)
    top_k: int = Field(default=5, ge=1, le=MAX_SEARCH_TOP_K)


class ToolBudget:
    """单次对话的工具调用预算，由调用方（图节点）创建并传入。"""

    def __init__(self, limit: int = MAX_TOOL_CALLS) -> None:
        self._limit = max(0, int(limit))
        self._used = 0

    @property
    def limit(self) -> int:
        return self._limit

    @property
    def used(self) -> int:
        return self._used

    @property
    def remaining(self) -> int:
        return max(0, self._limit - self._used)

    def consume(self) -> bool:
        if self.remaining <= 0:
            return False
        self._used += 1
        return True


@dataclass(frozen=True)
class ToolContext:
    """工具执行上下文：操作人由请求方注入，工具自身不解析权限。"""

    actor_user_id: int
    budget: ToolBudget


ToolExecutor = Callable[[Any, ToolContext], Awaitable[ToolResult]]


@dataclass(frozen=True)
class ToolDefinition:
    name: str
    description: str
    args_model: type[CamelModel]
    execute: ToolExecutor


class ToolRegistry:
    """名称 → (参数模型, 执行函数) 的白名单注册表。"""

    def __init__(self, definitions: Iterable[ToolDefinition]) -> None:
        self._definitions: dict[str, ToolDefinition] = {
            definition.name: definition for definition in definitions
        }

    def get(self, name: str) -> ToolDefinition | None:
        return self._definitions.get(name)

    def names(self) -> list[str]:
        return list(self._definitions)

    def specs(self, exclude: Iterable[str] = ()) -> list[dict[str, Any]]:
        """转换为模型可读的工具声明，工具名与白名单严格一致。"""
        skipped = set(exclude)
        return [
            {
                "name": definition.name,
                "description": definition.description,
                "parameters": definition.args_model.model_json_schema(),
            }
            for name, definition in self._definitions.items()
            if name not in skipped
        ]


async def call_tool(
    registry: ToolRegistry,
    name: str,
    args: Mapping[str, Any] | None,
    context: ToolContext,
) -> ToolResult:
    """执行白名单工具：未注册/参数非法/超预算/执行异常都返回结构化失败。"""
    definition = registry.get((name or "").strip())
    if definition is None:
        logger.warning("拒绝未注册工具 name=%s", name)
        return ToolResult.failure(ERROR_TOOL_NOT_ALLOWED, "该工具不在允许的白名单内")
    if context.budget.remaining <= 0:
        logger.info("工具调用超出预算 name=%s limit=%s", definition.name, context.budget.limit)
        return ToolResult.failure(ERROR_BUDGET_EXCEEDED, "本次对话的工具调用次数已达上限")
    try:
        parsed = definition.args_model.model_validate(dict(args or {}))
    except (ValidationError, TypeError, ValueError):
        logger.warning("工具参数校验失败 name=%s", definition.name)
        return ToolResult.failure(ERROR_INVALID_ARGUMENTS, "工具参数不合法")
    context.budget.consume()
    try:
        return await definition.execute(parsed, context)
    except Exception as exc:  # 工具失败不得中断对话
        logger.warning("工具执行失败 name=%s error=%s", definition.name, type(exc).__name__)
        return ToolResult.failure(ERROR_TOOL_FAILED, "工具执行失败")
