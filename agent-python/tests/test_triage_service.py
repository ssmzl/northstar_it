"""工单分诊测试：Mock 规则覆盖类型/优先级/分类，模型非法输出与异常回退规则。"""

from typing import Any

import pytest

from app.core.config import Settings
from app.schemas.common import CamelModel
from app.services.triage import (
    TriageService,
    rule_based_triage,
    validate_model_output,
)


class FakeStructuredModel:
    """替换 ChatOpenAI：with_structured_output 返回自身，invoke 返回预设内容或抛错。"""

    def __init__(self, raw: object = None, error: Exception | None = None) -> None:
        self.raw = raw
        self.error = error
        self.messages: list[Any] = []

    def with_structured_output(
        self, schema: type[CamelModel], **_: object
    ) -> "FakeStructuredModel":
        self.schema = schema
        return self

    def invoke(self, messages: list[Any]) -> object:
        self.messages = messages
        if self.error is not None:
            raise self.error
        return self.raw


def _mock_settings() -> Settings:
    return Settings(llm_provider="mock")


def _model_settings() -> Settings:
    return Settings(llm_provider="openai_compatible", llm_model="triage-test-model")


def test_rule_triage_detects_incident_with_network_category() -> None:
    result = rule_based_triage("VPN 连不上", "总部网络一直超时，无法访问内网系统")

    assert result.suggested_type == "INCIDENT"
    assert result.suggested_priority == "MEDIUM"
    assert result.issue_category == "网络与 VPN"
    assert 0.0 <= result.confidence <= 1.0
    assert "vpn" in result.reason


def test_rule_triage_detects_access_request() -> None:
    result = rule_based_triage("申请代码仓库权限", "需要开通 git 仓库的只读权限")

    assert result.suggested_type == "ACCESS_REQUEST"
    assert result.issue_category == "账号与权限"


def test_rule_triage_detects_service_request() -> None:
    result = rule_based_triage("重置登录密码", "忘记密码，需要重置")

    assert result.suggested_type == "SERVICE_REQUEST"
    assert result.issue_category == "账号与权限"


def test_rule_triage_marks_urgent_for_production_outage() -> None:
    result = rule_based_triage("生产环境不可用", "全员无法访问订单系统")

    assert result.suggested_priority == "URGENT"
    assert result.suggested_type == "INCIDENT"


def test_rule_triage_marks_high_for_multiple_users() -> None:
    result = rule_based_triage("共享打印机故障", "团队多人无法打印，阻塞报销流程")

    assert result.suggested_priority == "HIGH"


def test_rule_triage_falls_back_to_other_category() -> None:
    result = rule_based_triage("咨询一下", "没有更多信息")

    assert result.suggested_type == "INCIDENT"
    assert result.issue_category == "其他"
    assert result.confidence < 0.5


def test_rule_triage_uses_selected_type_when_no_keyword_matches() -> None:
    result = rule_based_triage("帮忙看一下", "描述不充分", "SERVICE_REQUEST")

    assert result.suggested_type == "SERVICE_REQUEST"


def test_rule_triage_limits_reason_length() -> None:
    long_title = "vpn 网络 连不上 超时 故障 " * 20

    result = rule_based_triage(long_title, "")

    assert len(result.reason) <= 200


def test_mock_service_returns_rule_result_without_model() -> None:
    service = TriageService(_mock_settings(), model=None)

    outcome = service.triage(title="VPN 连不上", description="网络超时")

    assert outcome.model_name == "mock"
    assert outcome.degraded is False
    assert outcome.result.suggested_type == "INCIDENT"
    assert outcome.latency_ms >= 0


def test_service_uses_valid_model_output() -> None:
    raw = {
        "suggestedType": "ACCESS_REQUEST",
        "suggestedPriority": "HIGH",
        "issueCategory": "账号与权限",
        "confidence": 0.88,
        "reason": "涉及多个成员的开通申请",
    }
    model = FakeStructuredModel(raw=raw)
    service = TriageService(_model_settings(), model=model)

    outcome = service.triage(title="开通 VPN 账号", description="新员工入职需要账号")

    assert outcome.degraded is False
    assert outcome.model_name == "triage-test-model"
    assert outcome.result.suggested_type == "ACCESS_REQUEST"
    assert outcome.result.suggested_priority == "HIGH"
    assert outcome.result.confidence == pytest.approx(0.88)
    assert model.schema.__name__ == "TriageResult"
    assert len(model.messages) == 2


def test_service_falls_back_when_model_output_has_invalid_enum() -> None:
    raw = {
        "suggestedType": "UNKNOWN_TYPE",
        "suggestedPriority": "HIGH",
        "issueCategory": "账号与权限",
        "confidence": 0.9,
        "reason": "非法类型",
    }
    service = TriageService(_model_settings(), model=FakeStructuredModel(raw=raw))

    outcome = service.triage(title="VPN 连不上", description="网络超时")

    expected = rule_based_triage("VPN 连不上", "网络超时")
    assert outcome.degraded is True
    # 降级结果由规则兜底产生，模型名标记为 mock，避免冒用真实模型
    assert outcome.model_name == "mock"
    assert outcome.result.suggested_type == expected.suggested_type
    assert outcome.result.suggested_priority == expected.suggested_priority


def test_service_falls_back_when_model_output_is_not_json() -> None:
    service = TriageService(
        _model_settings(), model=FakeStructuredModel(raw="not-a-json-object")
    )

    outcome = service.triage(title="重置密码", description="忘记密码")

    assert outcome.degraded is True
    assert outcome.result.suggested_type == "SERVICE_REQUEST"


def test_service_falls_back_when_model_times_out() -> None:
    service = TriageService(
        _model_settings(), model=FakeStructuredModel(error=TimeoutError("timeout"))
    )

    outcome = service.triage(title="VPN 连不上", description="网络超时")

    assert outcome.degraded is True
    assert outcome.result.suggested_type == "INCIDENT"


def test_validate_model_output_rejects_over_long_fields() -> None:
    raw = {
        "suggestedType": "INCIDENT",
        "suggestedPriority": "LOW",
        "issueCategory": "分类" * 30,
        "confidence": 0.5,
        "reason": "原因",
    }

    assert validate_model_output(raw) is None


def test_validate_model_output_accepts_boundary_values() -> None:
    raw = {
        "suggestedType": "SERVICE_REQUEST",
        "suggestedPriority": "URGENT",
        "issueCategory": "办公软件",
        "confidence": 1.0,
        "reason": "影响面较大",
    }

    result = validate_model_output(raw)

    assert result is not None
    assert result.suggested_priority == "URGENT"
