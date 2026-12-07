"""LLM 适配层测试：Mock 回答、意图分类、token 估算、工具调用提取与配置错误。"""

from types import SimpleNamespace

import pytest

from app.core.config import Settings
from app.schemas.documents import RetrievalHit
from app.services.llm import (
    LLMConfigError,
    classify_intent,
    compose_mock_answer,
    create_chat_model,
    estimate_tokens,
    extract_tool_calls,
)


def _hit(
    document_title: str = "VPN 接入指南",
    content: str = "请先确认本机网络正常。再更新 VPN 客户端证书。最后重新登录 VPN。",
    document_id: int = 1,
    chunk_index: int = 2,
    score: float = 0.81,
) -> RetrievalHit:
    return RetrievalHit(
        document_id=document_id,
        document_title=document_title,
        chunk_index=chunk_index,
        score=score,
        content=content,
    )


def test_create_chat_model_returns_none_for_mock_provider() -> None:
    assert create_chat_model(Settings(llm_provider="mock")) is None


def test_create_chat_model_requires_api_key() -> None:
    settings = Settings(
        llm_provider="openai_compatible",
        llm_base_url="http://localhost:9/v1",
        llm_api_key="",
    )

    with pytest.raises(LLMConfigError):
        create_chat_model(settings)


def test_create_chat_model_rejects_unknown_provider() -> None:
    with pytest.raises(LLMConfigError):
        create_chat_model(Settings(llm_provider="no-such-provider"))


def test_create_chat_model_builds_openai_compatible_client() -> None:
    settings = Settings(
        llm_provider="openai_compatible",
        llm_base_url="http://localhost:9/v1",
        llm_api_key="test-key-not-real",
        llm_model="test-chat-model",
        llm_timeout_seconds=12.0,
        llm_max_retries=2,
        llm_temperature=0.1,
    )

    model = create_chat_model(settings)

    assert model is not None
    assert model.model_name == "test-chat-model"
    assert model.temperature == pytest.approx(0.1)
    assert model.max_retries == 2


def test_mock_answer_cites_document_and_gives_steps() -> None:
    answer = compose_mock_answer("VPN 连不上怎么办", [_hit()])

    assert "《VPN 接入指南》" in answer
    assert "1. 请先确认本机网络正常" in answer
    assert "2. 再更新 VPN 客户端证书" in answer
    assert "已执行" not in answer
    assert "已重置" not in answer
    assert "已授权" not in answer
    assert "未执行任何操作" in answer


def test_mock_answer_without_hits_returns_fallback() -> None:
    answer = compose_mock_answer("公司年会什么时候开", [])

    assert "未找到" in answer
    assert "提交工单" in answer
    assert "已执行" not in answer


def test_mock_answer_summarizes_ticket_context_first() -> None:
    answer = compose_mock_answer(
        "我的工单进展如何", [_hit()], ticket_context="  工单 INC-202612-0001 当前状态：处理中  "
    )

    first_line = answer.splitlines()[0]
    assert first_line == "当前工单状态：工单 INC-202612-0001 当前状态：处理中"
    assert "《VPN 接入指南》" in answer


def test_mock_answer_skips_forbidden_claims_from_content() -> None:
    answer = compose_mock_answer(
        "密码重置",
        [_hit(content="已重置管理员密码。请使用新密码重新登录系统。")],
    )

    assert "已重置" not in answer
    assert "请使用新密码重新登录系统" in answer


@pytest.mark.parametrize(
    ("question", "has_ticket", "expected"),
    [
        ("VPN 连不上，帮我看看", False, "TICKET_ASSIST"),
        ("我要提交一个权限申请", False, "TICKET_ASSIST"),
        ("打印机打不开", False, "TICKET_ASSIST"),
        ("工单进展如何", True, "TICKET_ASSIST"),
        ("你好", False, "SMALLTALK"),
        ("Hello!", False, "SMALLTALK"),
        ("谢谢，辛苦了", False, "SMALLTALK"),
        ("如何申请代码仓库权限", False, "KNOWLEDGE_QA"),
        ("出差报销流程是什么", False, "KNOWLEDGE_QA"),
    ],
)
def test_classify_intent_rules(question: str, has_ticket: bool, expected: str) -> None:
    assert classify_intent(question, has_ticket=has_ticket) == expected


def test_estimate_tokens_counts_cjk_and_ascii_separately() -> None:
    assert estimate_tokens("") == 0
    assert estimate_tokens("你好世界") == 3
    assert estimate_tokens("hello world") == 3
    assert estimate_tokens("VPN 无法连接") >= 3


def test_extract_tool_calls_keeps_whitelist_fields() -> None:
    message = SimpleNamespace(
        tool_calls=[
            {"name": "get_ticket_context", "args": {"ticketId": 12}, "id": "call-1"},
            {"name": "", "args": {}},
            {"args": {"x": 1}},
            {"name": "search_knowledge", "args": "not-a-dict"},
        ]
    )

    calls = extract_tool_calls(message)

    assert calls == [
        {"name": "get_ticket_context", "args": {"ticketId": 12}, "id": "call-1"},
        {"name": "search_knowledge", "args": {}, "id": "call-4"},
    ]


def test_extract_tool_calls_returns_empty_without_calls() -> None:
    assert extract_tool_calls(SimpleNamespace(tool_calls=[])) == []
    assert extract_tool_calls(SimpleNamespace()) == []
