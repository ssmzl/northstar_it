"""分诊图测试：规则建议、知识引用、检索失败降级、整体超时与模型输出校验。"""

import asyncio
import time
from typing import Any

from app.core.config import Settings
from app.graph.runner import WorkflowRunner
from app.schemas.documents import RetrievalHit
from app.schemas.triage import TriageRequest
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
        return "\n".join(hit.content for hit in hits), []


class FakeStructuredModel:
    def __init__(self, raw: Any = None, error: Exception | None = None) -> None:
        self.raw = raw
        self.error = error

    def with_structured_output(self, schema: type, **_: Any) -> "FakeStructuredModel":
        self.schema = schema
        return self

    def invoke(self, messages: list[Any]) -> Any:
        if self.error is not None:
            raise self.error
        return self.raw


def _hit() -> RetrievalHit:
    return RetrievalHit(
        document_id=5,
        document_title="VPN 故障排查手册",
        chunk_index=2,
        score=0.71,
        content="先确认本机网络，再更新客户端证书。",
    )


def _runner(
    settings: Settings | None = None,
    rag: FakeRagService | None = None,
    triage: TriageService | None = None,
) -> WorkflowRunner:
    resolved = settings or Settings(llm_provider="mock")
    return WorkflowRunner(
        settings=resolved,
        rag_service=rag or FakeRagService(),  # type: ignore[arg-type]
        java_client=None,  # type: ignore[arg-type]
        triage_service=triage or TriageService(resolved, None),
        chat_model=None,
    )


def _payload() -> TriageRequest:
    return TriageRequest(
        ticket_id=1001, title="VPN 连不上", description="总部网络一直超时，无法访问内网系统"
    )


def test_triage_returns_rule_suggestion_with_references() -> None:
    rag = FakeRagService()
    runner = _runner(rag=rag)

    outcome = asyncio.run(runner.run_triage(_payload()))

    assert outcome.status == "SUCCESS"
    assert outcome.suggested_type == "INCIDENT"
    assert outcome.suggested_priority == "MEDIUM"
    assert outcome.issue_category == "网络与 VPN"
    assert 0.0 <= outcome.confidence <= 1.0
    assert outcome.model_name == "mock"
    assert [item.document_id for item in outcome.references] == [5]
    assert [step.node_name for step in outcome.steps] == [
        "intent",
        "retrieve",
        "classify",
        "finalize",
    ]
    assert rag.queries and "VPN 连不上" in rag.queries[0]


def test_triage_retrieval_error_degrades_but_keeps_suggestion() -> None:
    runner = _runner(rag=FakeRagService(error=RuntimeError("qdrant down")))

    outcome = asyncio.run(runner.run_triage(_payload()))

    assert outcome.status == "SUCCESS"
    assert outcome.degraded is True
    assert outcome.references == []
    assert outcome.suggested_type == "INCIDENT"
    retrieve_step = next(step for step in outcome.steps if step.node_name == "retrieve")
    assert retrieve_step.status == "FAILED"


def test_triage_timeout_falls_back_to_rule_result() -> None:
    runner = _runner(
        settings=Settings(llm_provider="mock", workflow_timeout_seconds=0.05),
        rag=FakeRagService(delay_seconds=0.3),
    )

    outcome = asyncio.run(runner.run_triage(_payload()))

    assert outcome.status == "TIMEOUT"
    assert outcome.degraded is True
    assert outcome.suggested_type == "INCIDENT"
    assert outcome.degraded_reason


def test_triage_uses_valid_model_output() -> None:
    model = FakeStructuredModel(
        raw={
            "suggestedType": "ACCESS_REQUEST",
            "suggestedPriority": "HIGH",
            "issueCategory": "账号与权限",
            "confidence": 0.88,
            "reason": "涉及多个成员的开通申请",
        }
    )
    settings = Settings(llm_provider="openai_compatible", llm_model="triage-test-model")
    runner = _runner(settings=settings, triage=TriageService(settings, model))  # type: ignore[arg-type]

    outcome = asyncio.run(runner.run_triage(_payload()))

    assert outcome.degraded is False
    assert outcome.model_name == "triage-test-model"
    assert outcome.suggested_type == "ACCESS_REQUEST"
    assert outcome.confidence == 0.88


def test_triage_falls_back_when_model_returns_invalid_enum() -> None:
    model = FakeStructuredModel(
        raw={
            "suggestedType": "UNKNOWN",
            "suggestedPriority": "HIGH",
            "issueCategory": "账号与权限",
            "confidence": 0.9,
            "reason": "非法类型",
        }
    )
    settings = Settings(llm_provider="openai_compatible", llm_model="triage-test-model")
    runner = _runner(settings=settings, triage=TriageService(settings, model))  # type: ignore[arg-type]

    outcome = asyncio.run(runner.run_triage(_payload()))

    assert outcome.degraded is True
    assert outcome.suggested_type == "INCIDENT"
