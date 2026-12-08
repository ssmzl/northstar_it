"""工单分诊服务：规则兜底 + 模型结构化输出，非法输出或调用失败回退规则并标记降级。"""

import logging
import time
from typing import Literal

from langchain_core.language_models import BaseChatModel
from langchain_core.messages import HumanMessage, SystemMessage
from pydantic import Field, ValidationError, field_validator

from app.core.config import Settings
from app.prompts.triage import (
    ISSUE_CATEGORY_MAX_LENGTH,
    REASON_MAX_LENGTH,
    TICKET_PRIORITIES,
    TICKET_TYPES,
    TRIAGE_SYSTEM_PROMPT,
    build_triage_prompt,
)
from app.schemas.common import CamelModel
from app.services.llm import MOCK_MODEL_NAME, create_chat_model

logger = logging.getLogger(__name__)

TicketType = Literal["INCIDENT", "ACCESS_REQUEST", "SERVICE_REQUEST"]
TicketPriority = Literal["LOW", "MEDIUM", "HIGH", "URGENT"]

_TYPE_KEYWORDS: tuple[tuple[TicketType, tuple[str, ...]], ...] = (
    (
        "INCIDENT",
        (
            "vpn",
            "网络",
            "连不上",
            "断网",
            "超时",
            "故障",
            "打不开",
            "报错",
            "崩溃",
            "宕机",
            "不可用",
            "无法登录",
            "无响应",
        ),
    ),
    (
        "ACCESS_REQUEST",
        (
            "权限",
            "开通",
            "申请账号",
            "账号申请",
            "账号",
            "授权",
            "白名单",
            "访问申请",
            "加入",
        ),
    ),
    (
        "SERVICE_REQUEST",
        ("密码", "重置", "软件安装", "安装", "许可证", "license", "邮箱", "配置"),
    ),
)

_URGENT_KEYWORDS = (
    "生产不可用",
    "生产环境不可用",
    "线上故障",
    "全部不可用",
    "全员",
    "全公司",
    "宕机",
    "紧急",
)
_HIGH_KEYWORDS = ("多人", "团队", "部门", "阻塞", "无法工作", "影响面", "大范围", "批量")

_CATEGORY_KEYWORDS: tuple[tuple[str, tuple[str, ...]], ...] = (
    ("网络与 VPN", ("vpn", "网络", "连不上", "断网", "网速", "dns", "代理", "wifi", "无线")),
    ("账号与权限", ("权限", "账号", "账户", "登录", "密码", "重置", "授权", "开通", "白名单")),
    ("研发工具", ("git", "代码", "仓库", "maven", "npm", "jenkins", "接口", "数据库", "服务器")),
    ("办公软件", ("excel", "word", "邮件", "邮箱", "outlook", "wps", "打印机", "会议", "office")),
)
_DEFAULT_CATEGORY = "其他"

_RULE_CONFIDENCE = 0.6
_DEFAULT_CONFIDENCE = 0.35


class TriageResult(CamelModel):
    suggested_type: TicketType
    suggested_priority: TicketPriority
    issue_category: str = Field(min_length=1, max_length=ISSUE_CATEGORY_MAX_LENGTH)
    confidence: float = Field(ge=0, le=1)
    reason: str = Field(min_length=1, max_length=REASON_MAX_LENGTH)

    @field_validator("issue_category", "reason")
    @classmethod
    def _normalize_text(cls, value: str) -> str:
        collapsed = " ".join(value.split())
        if not collapsed:
            raise ValueError("字段不能为空")
        return collapsed


class TriageOutcome(CamelModel):
    """分诊结果与可观测信息；degraded 表示模型不可用或输出非法已回退规则。"""

    result: TriageResult
    model_name: str
    latency_ms: int
    degraded: bool


class TriageService:
    """模型只产生建议；所有枚举值都必须通过白名单校验，非法值回退规则。"""

    def __init__(self, settings: Settings, model: BaseChatModel | None = None) -> None:
        self._settings = settings
        self._model = model
        self._model_name = MOCK_MODEL_NAME if model is None else settings.llm_model

    @classmethod
    def from_settings(cls, settings: Settings) -> "TriageService":
        return cls(settings, create_chat_model(settings))

    @property
    def model_name(self) -> str:
        return self._model_name

    def triage(
        self, *, title: str, description: str, ticket_type: str | None = None
    ) -> TriageOutcome:
        started = time.perf_counter()
        fallback = rule_based_triage(title, description, ticket_type)
        if self._model is None:
            return self._outcome(fallback, started, degraded=False)

        try:
            structured = self._model.with_structured_output(TriageResult)
            raw = structured.invoke(
                [
                    SystemMessage(content=TRIAGE_SYSTEM_PROMPT),
                    HumanMessage(
                        content=build_triage_prompt(
                            title=title,
                            description=description,
                            ticket_type=ticket_type,
                        )
                    ),
                ]
            )
        except Exception as exc:
            logger.warning("模型分诊调用失败，回退规则 error=%s", type(exc).__name__)
            return self._outcome(fallback, started, degraded=True)

        result = validate_model_output(raw)
        if result is None:
            logger.warning("模型分诊输出未通过枚举校验，回退规则")
            return self._outcome(fallback, started, degraded=True)
        return self._outcome(result, started, degraded=False)

    def _outcome(
        self, result: TriageResult, started: float, *, degraded: bool
    ) -> TriageOutcome:
        latency_ms = int(round((time.perf_counter() - started) * 1000))
        # 降级结果来自规则兜底，不能标成配置里的真实模型
        model_name = MOCK_MODEL_NAME if degraded else self._model_name
        return TriageOutcome(
            result=result,
            model_name=model_name,
            latency_ms=latency_ms,
            degraded=degraded,
        )


def validate_model_output(raw: object) -> TriageResult | None:
    """校验模型输出：结构、长度与枚举白名单，任一不合法返回 None。"""
    try:
        result = TriageResult.model_validate(raw)
    except (ValidationError, TypeError, ValueError):
        return None
    if result.suggested_type not in TICKET_TYPES:
        return None
    if result.suggested_priority not in TICKET_PRIORITIES:
        return None
    return result


def rule_based_triage(
    title: str, description: str, ticket_type: str | None = None
) -> TriageResult:
    """关键词规则：用于 Mock 模式与模型失败时的兜底。"""
    text = f"{title or ''} {description or ''}".strip().lower()
    suggested_type, type_hits = _detect_type(text)
    selected_type = (ticket_type or "").strip().upper()
    if not type_hits and selected_type in TICKET_TYPES:
        suggested_type = selected_type  # type: ignore[assignment]
    priority, priority_hits = _detect_priority(text)
    category, category_hits = _detect_category(text)

    evidence = list(dict.fromkeys(type_hits + priority_hits + category_hits))
    if evidence:
        confidence = _RULE_CONFIDENCE
        reason = f"规则建议：命中关键词 {'、'.join(evidence[:5])}"
    else:
        confidence = _DEFAULT_CONFIDENCE
        reason = "规则建议：未命中关键词，按默认类型与优先级给出参考值"

    return TriageResult(
        suggested_type=suggested_type,
        suggested_priority=priority,
        issue_category=category,
        confidence=confidence,
        reason=reason[:REASON_MAX_LENGTH],
    )


def _detect_type(text: str) -> tuple[TicketType, list[str]]:
    best_type: TicketType = "INCIDENT"
    best_hits: list[str] = []
    for ticket_type, keywords in _TYPE_KEYWORDS:
        hits = _match(keywords, text)
        if len(hits) > len(best_hits):
            best_type, best_hits = ticket_type, hits
    return best_type, best_hits


def _detect_priority(text: str) -> tuple[TicketPriority, list[str]]:
    urgent_hits = _match(_URGENT_KEYWORDS, text)
    if urgent_hits:
        return "URGENT", urgent_hits
    high_hits = _match(_HIGH_KEYWORDS, text)
    if high_hits:
        return "HIGH", high_hits
    return "MEDIUM", []


def _detect_category(text: str) -> tuple[str, list[str]]:
    for category, keywords in _CATEGORY_KEYWORDS:
        hits = _match(keywords, text)
        if hits:
            return category, hits
    return _DEFAULT_CATEGORY, []


def _match(keywords: tuple[str, ...], text: str) -> list[str]:
    return [keyword for keyword in keywords if keyword in text]
