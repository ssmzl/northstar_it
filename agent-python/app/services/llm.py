"""LLM 适配层：mock 模式不调用外部模型，openai_compatible 走 ChatOpenAI。

Mock 回答是确定性的本地占位实现：只复述检索到的资料片段，不编造命令、链接或执行结果。
"""

import logging
import math
import re
from collections.abc import Sequence
from typing import Any, Literal

from langchain_core.language_models import BaseChatModel
from langchain_core.messages import BaseMessage
from langchain_openai import ChatOpenAI
from pydantic import SecretStr

from app.core.config import Settings
from app.core.errors import DependencyUnavailableError
from app.schemas.documents import RetrievalHit

logger = logging.getLogger(__name__)

Intent = Literal["KNOWLEDGE_QA", "TICKET_ASSIST", "SMALLTALK"]

MOCK_MODEL_NAME = "mock"

_CJK_PATTERN = re.compile(r"[\u4e00-\u9fff]")
_SENTENCE_SPLIT_PATTERN = re.compile(r"[。！？!?；;\n]+")
_PUNCTUATION_PATTERN = re.compile(r"[\s,，.。!！?？~～、:：;；\"'“”‘’（）()]+")

# 这些表述属于“已经执行”，Mock 回答不得出现
_FORBIDDEN_CLAIMS = ("已执行", "已重置", "已授权")

_TICKET_KEYWORDS = (
    "工单",
    "报修",
    "故障",
    "打不开",
    "连不上",
    "连不上网",
    "权限申请",
    "无法登录",
    "登录不了",
    "无法访问",
)
_GREETING_EXACT = frozenset(
    {
        "hi",
        "hello",
        "hey",
        "thanks",
        "thankyou",
        "thx",
        "你好",
        "您好",
        "在吗",
        "谢谢",
        "多谢",
        "再见",
        "早上好",
        "中午好",
        "下午好",
        "晚上好",
    }
)
_GREETING_PREFIXES = (
    "你好",
    "您好",
    "hello",
    "谢谢",
    "多谢",
    "早上好",
    "下午好",
    "晚上好",
)

_MAX_SUGGESTIONS = 3
_MIN_SUGGESTION_CHARS = 6
_MAX_SUGGESTION_CHARS = 120
_MAX_TICKET_SUMMARY_CHARS = 120
_MAX_SMALLTALK_CHARS = 20


class LLMConfigError(DependencyUnavailableError):
    """模型配置缺失或供应商不支持：调用方据此降级为 Mock 实现，不返回 500。"""


def create_chat_model(settings: Settings) -> BaseChatModel | None:
    """provider=mock 返回 None；openai_compatible 返回 ChatOpenAI 实例。

    只传递配置项，不记录 Key 与内部服务地址；配置缺失时抛可读异常由调用方降级。
    """
    provider = (settings.llm_provider or "mock").strip().lower()
    if provider == "mock":
        return None
    if provider not in ("openai_compatible", "openai"):
        raise LLMConfigError(f"不支持的 LLM 供应商配置：{settings.llm_provider}")
    if not settings.llm_api_key.strip():
        raise LLMConfigError("LLM 未配置 API Key，无法调用模型服务")
    if not settings.llm_base_url.strip():
        raise LLMConfigError("LLM 未配置 baseUrl，无法调用模型服务")

    return ChatOpenAI(
        model=settings.llm_model,
        base_url=settings.llm_base_url,
        api_key=SecretStr(settings.llm_api_key),
        timeout=settings.llm_timeout_seconds,
        max_retries=max(0, settings.llm_max_retries),
        temperature=settings.llm_temperature,
    )


def compose_mock_answer(
    question: str,
    hits: Sequence[RetrievalHit],
    ticket_context: str | None = None,
) -> str:
    """确定性 Mock 回答：有命中引用《标题》并复用资料片段，无命中给出降级提示。

    question 保留在签名中供调用方复用同一接口，Mock 不解析用户输入，避免伪造个性化内容。
    """
    lines: list[str] = []
    summary = _ticket_summary(ticket_context)
    if summary:
        lines.append(f"当前工单状态：{summary}")

    if not hits:
        lines.append("未找到与该问题相关的知识库资料，因此无法给出准确的自查步骤。")
        lines.append(
            "建议提交工单，写明报错信息、发生时间和影响范围，由 IT 服务工程师跟进处理。"
        )
        return "\n".join(lines)

    titles = _unique_titles(hits)
    if titles:
        lines.append(f"根据知识库资料《{'》《'.join(titles)}》，可以按以下步骤自查：")
    else:
        lines.append("根据知识库中检索到的资料，可以按以下步骤自查：")

    suggestions = _collect_suggestions(hits)
    if suggestions:
        lines.extend(f"{index}. {text}" for index, text in enumerate(suggestions, 1))
    else:
        lines.append("资料中提到了该问题的处理方向，但没有可直接复用的操作步骤。")

    lines.append(
        "以上仅为基于知识库资料的建议，我未执行任何操作；如需变更配置或权限，"
        "请在工单中由 IT 服务工程师确认后处理。"
    )
    return "\n".join(lines)


def classify_intent(question: str, has_ticket: bool = False) -> Intent:
    """规则意图分类：工单相关 > 寒暄 > 知识问答。"""
    text = (question or "").strip().lower()
    if has_ticket:
        return "TICKET_ASSIST"
    if any(keyword in text for keyword in _TICKET_KEYWORDS):
        return "TICKET_ASSIST"
    if _is_smalltalk(text):
        return "SMALLTALK"
    return "KNOWLEDGE_QA"


def estimate_tokens(text: str) -> int:
    """粗估 token（中文 1.5 字符/token、其余 4 字符/token），仅用于响应里的 tokenUsage 观测。"""
    if not text:
        return 0
    cjk_count = len(_CJK_PATTERN.findall(text))
    other_count = max(0, len(text) - cjk_count)
    return int(math.ceil(cjk_count / 1.5 + other_count / 4))


def extract_tool_calls(ai_message: BaseMessage) -> list[dict[str, Any]]:
    """提取 LangChain AIMessage.tool_calls，供图中白名单工具执行。"""
    raw_calls = getattr(ai_message, "tool_calls", None) or []
    calls: list[dict[str, Any]] = []
    for index, call in enumerate(raw_calls):
        if not isinstance(call, dict):
            continue
        name = call.get("name")
        if not isinstance(name, str) or not name.strip():
            continue
        arguments = call.get("args")
        calls.append(
            {
                "name": name.strip(),
                "args": arguments if isinstance(arguments, dict) else {},
                "id": str(call.get("id") or f"call-{index + 1}"),
            }
        )
    return calls


def _ticket_summary(ticket_context: str | None) -> str:
    text = " ".join((ticket_context or "").split())
    if not text:
        return ""
    if len(text) <= _MAX_TICKET_SUMMARY_CHARS:
        return text
    return text[:_MAX_TICKET_SUMMARY_CHARS].rstrip() + "…"


def _unique_titles(hits: Sequence[RetrievalHit]) -> list[str]:
    titles: list[str] = []
    for hit in hits:
        title = " ".join((hit.document_title or "").split())
        if title and title not in titles:
            titles.append(title)
        if len(titles) >= 2:
            break
    return titles


def _collect_suggestions(hits: Sequence[RetrievalHit]) -> list[str]:
    """从切片正文抽取原句作为建议，不改写、不补充命令或链接。"""
    suggestions: list[str] = []
    seen: set[str] = set()
    for hit in hits:
        for raw in _SENTENCE_SPLIT_PATTERN.split(hit.content or ""):
            sentence = _normalize_sentence(raw)
            if len(sentence) < _MIN_SUGGESTION_CHARS:
                continue
            if any(claim in sentence for claim in _FORBIDDEN_CLAIMS):
                continue
            key = sentence.lower()
            if key in seen:
                continue
            seen.add(key)
            suggestions.append(sentence)
            if len(suggestions) >= _MAX_SUGGESTIONS:
                return suggestions
    return suggestions


def _normalize_sentence(sentence: str) -> str:
    text = " ".join(sentence.split())
    text = text.lstrip("#-*•·> ").strip()
    if len(text) <= _MAX_SUGGESTION_CHARS:
        return text
    return text[:_MAX_SUGGESTION_CHARS].rstrip() + "…"


def _is_smalltalk(text: str) -> bool:
    normalized = _PUNCTUATION_PATTERN.sub("", text).lower()
    if not normalized or len(normalized) > _MAX_SMALLTALK_CHARS:
        return False
    if normalized in _GREETING_EXACT:
        return True
    return any(normalized.startswith(prefix) for prefix in _GREETING_PREFIXES)
