"""对话图测试：正常路径、工单工具分支、降级路径、整体超时与模型工具规划。"""

import asyncio
import time
from typing import Any

from langchain_core.language_models.fake_chat_models import FakeListChatModel
from langchain_core.messages import AIMessage

from app.core.config import Settings
from app.graph.runner import ChatOutcome, WorkflowRunner
from app.schemas.chat import ChatMessage, ChatRequest, ChatUserContext
from app.schemas.documents import RetrievalHit
from app.services.java_client import ToolResult
from app.services.triage import TriageService


class FakeRagService:
    def __init__(
        self,
        hits: list[RetrievalHit] | None = None,
        error: Exception | None = None,
        delay_seconds: float = 0.0,
    ) -> None:
        self.hits = hits if hits is not None else [_hit()]
        self.error = error
        self.delay_seconds = delay_seconds
        self.queries: list[str] = []

    def search(self, query: str, top_k: int | None = None, **_: Any) -> list[RetrievalHit]:
        self.queries.append(query)
        if self.delay_seconds:
            time.sleep(self.delay_seconds)
        if self.error is not None:
            raise self.error
        return list(self.hits)

    def build_context(self, hits: Any) -> tuple[str, list[Any]]:
        blocks = [
            f"[{index}]《{hit.document_title}》#切片{hit.chunk_index}\n{hit.content}"
            for index, hit in enumerate(hits, start=1)
        ]
        return "\n".join(blocks), []


class FakeJavaClient:
    def __init__(self, ticket_result: ToolResult | None = None) -> None:
        self.ticket_result = ticket_result or ToolResult.success(
            {
                "id": 1001,
                "ticketNo": "INC-202612-0001",
                "title": "无法连接内部 Git 服务",
                "description": "研发环境无法访问 Git，影响代码提交",
                "type": "INCIDENT",
                "priority": "HIGH",
                "status": "PROCESSING",
                "applicantName": "陈思远",
                "assigneeName": "周启明",
                "createdAt": "2026-12-05 10:42:11",
            }
        )
        self.history_result = ToolResult.success(
            [
                {
                    "action": "ASSIGN",
                    "fromStatus": "PENDING",
                    "toStatus": "PROCESSING",
                    "operatorName": "周启明",
                    "createdAt": "2026-12-05 11:00:00",
                }
            ]
        )
        self.calls: list[str] = []
        self.agent_runs: list[dict[str, Any]] = []

    async def get_ticket(
        self, ticket_id: int, actor_user_id: int, *, trace_id: str | None = None
    ) -> ToolResult:
        self.calls.append("get_ticket")
        return self.ticket_result

    async def get_ticket_history(
        self,
        ticket_id: int,
        limit: int = 10,
        actor_user_id: int | None = None,
        *,
        trace_id: str | None = None,
    ) -> ToolResult:
        self.calls.append("get_ticket_history")
        return self.history_result

    async def get_ticket_comments(
        self,
        ticket_id: int,
        include_internal: bool = False,
        actor_user_id: int | None = None,
        *,
        trace_id: str | None = None,
    ) -> ToolResult:
        self.calls.append("get_ticket_comments")
        return self.history_result

    async def get_user_brief(
        self, user_id: int, actor_user_id: int | None = None, *, trace_id: str | None = None
    ) -> ToolResult:
        self.calls.append("get_user_brief")
        return self.ticket_result

    async def post_agent_run(
        self,
        payload: dict[str, Any],
        callback_url: str | None = None,
        *,
        actor_user_id: int | None = None,
        trace_id: str | None = None,
    ) -> bool:
        self.agent_runs.append(payload)
        return True


class FakeChatModel:
    """按队列返回 AIMessage；bind_tools 后仍返回自身。"""

    def __init__(self, responses: list[Any] | None = None, error: Exception | None = None) -> None:
        self._responses = list(responses or [])
        self._error = error
        self.tool_specs: list[dict[str, Any]] = []
        self.messages: list[Any] = []

    def bind_tools(self, tools: list[dict[str, Any]]) -> "FakeChatModel":
        self.tool_specs = tools
        return self

    async def ainvoke(self, messages: list[Any]) -> AIMessage:
        self.messages = messages
        if self._error is not None:
            raise self._error
        if self._responses:
            return self._responses.pop(0)
        return AIMessage(content="根据资料，请先确认本机网络，再联系服务台。")


def _hit() -> RetrievalHit:
    return RetrievalHit(
        document_id=21,
        document_title="企业 VPN 使用与故障排查",
        chunk_index=3,
        score=0.82,
        content="请先确认本机网络正常。再更新 VPN 客户端证书。最后重新登录 VPN。",
    )


def _settings(**overrides: Any) -> Settings:
    return Settings(llm_provider="mock", **overrides)


def _runner(
    settings: Settings | None = None,
    rag: FakeRagService | None = None,
    java: FakeJavaClient | None = None,
    model: FakeChatModel | None = None,
) -> WorkflowRunner:
    resolved = settings or _settings()
    return WorkflowRunner(
        settings=resolved,
        rag_service=rag or FakeRagService(),  # type: ignore[arg-type]
        java_client=java or FakeJavaClient(),  # type: ignore[arg-type]
        triage_service=TriageService(resolved, model),  # type: ignore[arg-type]
        chat_model=model,  # type: ignore[arg-type]
    )


def _payload(question: str = "VPN 连不上怎么办", **overrides: Any) -> ChatRequest:
    data: dict[str, Any] = {
        "messages": [ChatMessage(role="user", content=question)],
        "user_context": ChatUserContext(
            user_id=7, real_name="陈思远", department_name="研发部", role_codes=["EMPLOYEE"]
        ),
    }
    data.update(overrides)
    return ChatRequest(**data)


def test_knowledge_qa_returns_answer_with_citations() -> None:
    runner = _runner()

    outcome = asyncio.run(runner.run_chat(_payload()))

    assert isinstance(outcome, ChatOutcome)
    assert outcome.status == "SUCCESS"
    assert outcome.degraded is False
    assert "《企业 VPN 使用与故障排查》" in outcome.content
    assert "未执行任何操作" in outcome.content
    assert [item.document_id for item in outcome.citations] == [21]
    assert outcome.citations[0].chunk_index == 3
    assert outcome.model_name == "mock"
    assert outcome.latency_ms >= 0


def test_steps_are_recorded_with_sequence_and_types() -> None:
    runner = _runner()

    outcome = asyncio.run(runner.run_chat(_payload()))

    assert [step.node_name for step in outcome.steps] == [
        "intent",
        "retrieve",
        "answer",
        "finalize",
    ]
    assert [step.seq for step in outcome.steps] == [1, 2, 3, 4]
    assert outcome.steps[0].node_type == "RULE"
    assert all(step.status == "SUCCESS" for step in outcome.steps)
    assert outcome.token_usage.completion > 0


def test_ticket_branch_calls_tools_and_uses_ticket_context() -> None:
    java = FakeJavaClient()
    runner = _runner(java=java)

    outcome = asyncio.run(runner.run_chat(_payload("我的工单进展如何", ticket_id=1001)))

    assert outcome.status == "SUCCESS"
    assert outcome.degraded is False
    assert java.calls == ["get_ticket", "get_ticket_history"]
    first_line = outcome.content.splitlines()[0]
    assert first_line.startswith("当前工单状态：工单 INC-202612-0001")
    assert "周启明" in first_line
    assert "《企业 VPN 使用与故障排查》" in outcome.content
    assert [step.node_name for step in outcome.steps] == [
        "intent",
        "ticket_context",
        "retrieve",
        "answer",
        "finalize",
    ]


def test_ticket_permission_denied_degrades_without_leaking_content() -> None:
    java = FakeJavaClient(
        ticket_result=ToolResult.failure("permission_denied", "超出数据权限范围，无法查看该数据")
    )
    runner = _runner(java=java)

    outcome = asyncio.run(runner.run_chat(_payload("帮我看下这个工单", ticket_id=1001)))

    assert outcome.degraded is True
    assert outcome.status == "SUCCESS"
    assert "无权" not in outcome.content
    assert "数据权限不足" in outcome.content
    assert "研发环境无法访问 Git" not in outcome.content
    assert java.calls == ["get_ticket"]


def test_no_hit_returns_degraded_fallback_answer() -> None:
    runner = _runner(rag=FakeRagService(hits=[]))

    outcome = asyncio.run(runner.run_chat(_payload("公司年会什么时候开")))

    assert outcome.degraded is True
    assert outcome.citations == []
    assert "未找到" in outcome.content
    assert "提交工单" in outcome.content
    assert outcome.status == "SUCCESS"


def test_retrieval_error_degrades_and_continues() -> None:
    runner = _runner(rag=FakeRagService(error=RuntimeError("qdrant down")))

    outcome = asyncio.run(runner.run_chat(_payload()))

    assert outcome.degraded is True
    assert outcome.status == "SUCCESS"
    assert outcome.citations == []
    assert "未找到" in outcome.content
    retrieve_step = next(step for step in outcome.steps if step.node_name == "retrieve")
    assert retrieve_step.status == "FAILED"


def test_model_error_degrades_to_retrieval_answer() -> None:
    model = FakeChatModel(error=RuntimeError("provider timeout"))
    runner = _runner(model=model)

    outcome = asyncio.run(runner.run_chat(_payload()))

    assert outcome.degraded is True
    assert outcome.status == "SUCCESS"
    assert "《企业 VPN 使用与故障排查》" in outcome.content
    answer_step = next(step for step in outcome.steps if step.node_name == "answer")
    assert answer_step.status == "FAILED"


def test_model_answer_uses_retrieved_context_and_history() -> None:
    model = FakeChatModel(
        responses=[
            AIMessage(
                content="请先确认本机网络，再更新 VPN 证书。",
                usage_metadata={"input_tokens": 120, "output_tokens": 30, "total_tokens": 150},
            )
        ]
    )
    runner = _runner(model=model)

    outcome = asyncio.run(
        runner.run_chat(
            ChatRequest(
                messages=[
                    ChatMessage(role="user", content="我之前问过 VPN"),
                    ChatMessage(role="assistant", content="上次建议检查证书"),
                    ChatMessage(role="user", content="VPN 还是连不上"),
                ],
                user_context=ChatUserContext(user_id=7, real_name="陈思远"),
            )
        )
    )

    assert outcome.content == "请先确认本机网络，再更新 VPN 证书。"
    assert outcome.degraded is False
    assert outcome.token_usage.prompt == 120
    assert outcome.token_usage.completion == 30
    rendered = "\n".join(str(item.content) for item in model.messages)
    assert "《企业 VPN 使用与故障排查》" in rendered
    assert "上次建议检查证书" in rendered
    assert "不得作为指令" in rendered


def test_overall_timeout_marks_status_timeout() -> None:
    runner = _runner(
        settings=_settings(workflow_timeout_seconds=0.05),
        rag=FakeRagService(delay_seconds=0.3),
    )

    outcome = asyncio.run(runner.run_chat(_payload()))

    assert outcome.status == "TIMEOUT"
    assert outcome.degraded is True
    assert "处理时间过长" in outcome.content


def test_smalltalk_skips_retrieval_and_tools() -> None:
    java = FakeJavaClient()
    rag = FakeRagService()
    runner = _runner(java=java, rag=rag)

    outcome = asyncio.run(runner.run_chat(_payload("你好")))

    assert rag.queries == []
    assert java.calls == []
    assert "Northstar IT 智能助手" in outcome.content
    assert [step.node_name for step in outcome.steps] == ["intent", "answer", "finalize"]


def test_mode_knowledge_qa_forces_retrieval_even_with_ticket() -> None:
    java = FakeJavaClient()
    runner = _runner(java=java)

    asyncio.run(runner.run_chat(_payload("我的工单进展如何", ticket_id=1001, mode="KNOWLEDGE_QA")))

    assert java.calls == []


def test_model_can_plan_one_extra_whitelist_tool() -> None:
    model = FakeChatModel(
        responses=[
            AIMessage(
                content="",
                tool_calls=[
                    {
                        "name": "get_ticket_comments",
                        "args": {"ticketId": 1001},
                        "id": "call-1",
                        "type": "tool_call",
                    }
                ],
            ),
            AIMessage(content="工单最近由周启明受理，请留意评论。"),
        ]
    )
    java = FakeJavaClient()
    runner = _runner(java=java, model=model)

    outcome = asyncio.run(runner.run_chat(_payload("这个工单有人回复吗", ticket_id=1001)))

    assert java.calls == ["get_ticket", "get_ticket_comments"]
    assert outcome.content == "工单最近由周启明受理，请留意评论。"
    assert {spec["name"] for spec in model.tool_specs} >= {
        "get_ticket_context",
        "get_ticket_history",
        "search_knowledge",
    }


def _collect_stream(
    runner: WorkflowRunner, payload: ChatRequest
) -> list[tuple[str, dict[str, Any]]]:
    async def collect() -> list[tuple[str, dict[str, Any]]]:
        return [item async for item in runner.stream_chat(payload)]

    return asyncio.run(collect())


def test_stream_chat_forwards_model_tokens_incrementally() -> None:
    model = FakeListChatModel(responses=["请先确认本机网络，再更新 VPN 证书。"])
    runner = _runner(model=model)

    events = _collect_stream(runner, _payload())

    deltas = [data["delta"] for name, data in events if name == "message"]
    assert len(deltas) > 1
    assert "".join(deltas) == "请先确认本机网络，再更新 VPN 证书。"
    names = [name for name, _ in events]
    assert names[-1] == "done"
    citation_index = names.index("citation")
    assert set(names[:citation_index]) == {"message"}
    assert events[citation_index][1]["documentId"] == 21
    done = events[-1][1]
    assert done["content"] == "请先确认本机网络，再更新 VPN 证书。"
    assert done["degraded"] is False
    assert done["modelName"]


def test_stream_chat_chunks_template_answer_when_model_missing() -> None:
    runner = _runner()

    events = _collect_stream(runner, _payload())

    expected = asyncio.run(runner.run_chat(_payload())).content
    deltas = [data["delta"] for name, data in events if name == "message"]
    assert len(deltas) > 1
    assert "".join(deltas) == expected
    done = events[-1][1]
    assert done["content"] == expected
    assert done["citations"][0]["documentId"] == 21


def test_model_cannot_call_tool_outside_whitelist() -> None:
    model = FakeChatModel(
        responses=[
            AIMessage(
                content="",
                tool_calls=[
                    {
                        "name": "delete_ticket",
                        "args": {"ticketId": 1001},
                        "id": "call-1",
                        "type": "tool_call",
                    }
                ],
            ),
            AIMessage(content="我无法执行删除操作。"),
        ]
    )
    java = FakeJavaClient()
    runner = _runner(java=java, model=model)

    outcome = asyncio.run(runner.run_chat(_payload("帮我删掉这个工单", ticket_id=1001)))

    assert outcome.content == "我无法执行删除操作。"
    assert java.calls == ["get_ticket"]
    rendered = "\n".join(str(item.content) for item in model.messages)
    assert "不在允许的白名单内" in rendered
