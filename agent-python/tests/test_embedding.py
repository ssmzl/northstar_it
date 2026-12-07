"""Embedding 测试：mock 维度、确定性与归一化；openai_compatible 缺 Key 报依赖异常。"""

import math

import pytest

from app.core.config import Settings
from app.services.embedding import (
    EmbeddingError,
    MockEmbeddingProvider,
    build_embedding_provider,
)


def test_mock_embedding_has_configured_dimension() -> None:
    provider = MockEmbeddingProvider(dimension=64)

    vectors = provider.embed_texts(["VPN 无法连接", "打印机离线"])

    assert len(vectors) == 2
    assert all(len(vector) == 64 for vector in vectors)


def test_mock_embedding_is_deterministic() -> None:
    provider = MockEmbeddingProvider(dimension=32)
    text = "VPN 客户端提示证书过期，请更新证书后重试"

    first = provider.embed_texts([text])[0]
    second = provider.embed_texts([text])[0]

    assert first == second


def test_mock_embedding_is_l2_normalized() -> None:
    provider = MockEmbeddingProvider(dimension=128)

    vector = provider.embed_query("邮箱无法收发邮件")

    norm = math.sqrt(sum(value * value for value in vector))
    assert norm == pytest.approx(1.0, rel=1e-6)


def test_mock_embedding_differs_for_different_texts() -> None:
    provider = MockEmbeddingProvider(dimension=64)

    first, second = provider.embed_texts(["VPN 断开后重连", "会议室投影仪无信号"])

    assert first != second


def test_mock_embedding_similar_text_scores_higher() -> None:
    provider = MockEmbeddingProvider(dimension=256)
    base, similar, unrelated = provider.embed_texts(
        ["VPN 无法连接企业内网", "VPN 无法连接内网怎么办", "打印机驱动安装失败"]
    )

    dot = lambda left, right: sum(a * b for a, b in zip(left, right))
    assert dot(base, similar) > dot(base, unrelated)


def test_mock_embedding_empty_text_returns_zero_vector() -> None:
    provider = MockEmbeddingProvider(dimension=16)

    vector = provider.embed_query("")

    assert vector == [0.0] * 16


def test_embed_texts_returns_empty_for_empty_input() -> None:
    provider = MockEmbeddingProvider(dimension=16)

    assert provider.embed_texts([]) == []


def test_build_provider_defaults_to_mock() -> None:
    provider = build_embedding_provider(Settings(embedding_dimension=8))

    assert isinstance(provider, MockEmbeddingProvider)
    assert provider.dimension == 8


def test_openai_compatible_provider_requires_api_key() -> None:
    provider = build_embedding_provider(
        Settings(
            embedding_provider="openai_compatible",
            embedding_base_url="http://127.0.0.1:1/v1",
            embedding_api_key="",
            embedding_model="text-embedding-3-small",
            embedding_dimension=8,
        )
    )

    with pytest.raises(EmbeddingError) as error:
        provider.embed_texts(["VPN 无法连接"])

    assert error.value.reason == "provider_error"
