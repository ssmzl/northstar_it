"""LangGraph 状态定义：对话（ChatState）与分诊（TriageState）。

steps 与 token_usage 使用 reducer 累积，节点只需返回本次新增部分；
节点内部失败标记 FAILED 但不中断图，整体超时才由 runner 置 TIMEOUT。
"""

import operator
from typing import Annotated, Any, TypedDict

from app.schemas.chat import ChatCitation
from app.schemas.documents import RetrievalHit

StepDict = dict[str, Any]
TokenUsageDict = dict[str, int]


def merge_token_usage(left: TokenUsageDict, right: TokenUsageDict) -> TokenUsageDict:
    """累加 token 用量：{prompt, completion}。"""
    return {
        "prompt": int(left.get("prompt", 0)) + int(right.get("prompt", 0)),
        "completion": int(left.get("completion", 0)) + int(right.get("completion", 0)),
    }


class ChatState(TypedDict, total=False):
    question: str
    intent: str
    has_ticket: bool
    ticket_id: int | None
    mode: str
    actor_user_id: int
    user_context_text: str
    messages: list[dict[str, str]]
    contexts: str
    citations: list[ChatCitation]
    hits: list[RetrievalHit]
    ticket_context: str | None
    tool_results: list[dict[str, Any]]
    answer: str
    model_name: str
    degraded: bool
    degraded_reason: str | None
    steps: Annotated[list[StepDict], operator.add]
    token_usage: Annotated[TokenUsageDict, merge_token_usage]
    status: str


class TriageState(TypedDict, total=False):
    title: str
    description: str
    ticket_type: str | None
    ticket_id: int | None
    query: str
    contexts: str
    citations: list[ChatCitation]
    result: dict[str, Any] | None
    model_name: str
    degraded: bool
    degraded_reason: str | None
    steps: Annotated[list[StepDict], operator.add]
    token_usage: Annotated[TokenUsageDict, merge_token_usage]
    status: str


def initial_token_usage() -> TokenUsageDict:
    return {"prompt": 0, "completion": 0}


__all__ = [
    "ChatState",
    "TriageState",
    "StepDict",
    "TokenUsageDict",
    "initial_token_usage",
    "merge_token_usage",
]
