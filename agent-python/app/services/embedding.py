"""Embedding 适配层：mock（离线确定性）与 openai_compatible（HTTP 调用）。"""

import abc
import hashlib
import logging
import math
import re
import time
from collections.abc import Sequence
from typing import cast

import httpx

from app.core.config import Settings
from app.core.errors import DependencyUnavailableError

logger = logging.getLogger(__name__)

_WORD_PATTERN = re.compile(r"[0-9a-z_]+")
_CACHE_MAX_ENTRIES = 512
_CACHE_MAX_TEXT_LENGTH = 512


class EmbeddingError(DependencyUnavailableError):
    """依赖不可用异常：reason 区分 timeout/rate_limited/provider_error/invalid_output。"""

    def __init__(self, message: str, *, reason: str = "provider_error") -> None:
        super().__init__(message)
        self.reason = reason


class EmbeddingProvider(abc.ABC):
    """向量化接口：批量输入、维度固定，短文本结果带缓存。"""

    def __init__(self, dimension: int) -> None:
        if dimension <= 0:
            raise DependencyUnavailableError("embeddingDimension 必须大于 0")
        self._dimension = dimension
        self._cache: dict[str, list[float]] = {}

    @property
    def dimension(self) -> int:
        return self._dimension

    def embed_texts(self, texts: Sequence[str]) -> list[list[float]]:
        if not texts:
            return []
        results: list[list[float] | None] = [None] * len(texts)
        pending: list[tuple[int, str]] = []
        for index, text in enumerate(texts):
            cached = self._cache.get(text)
            if cached is None:
                pending.append((index, text))
            else:
                results[index] = cached
        if pending:
            vectors = self._embed_uncached([text for _, text in pending])
            if len(vectors) != len(pending):
                raise EmbeddingError("Embedding 返回数量与输入不一致", reason="invalid_output")
            for position, (index, text) in enumerate(pending):
                vector = vectors[position]
                self._validate_vector(vector)
                self._remember(text, vector)
                results[index] = vector
        return [cast(list[float], vector) for vector in results]

    def embed_query(self, text: str) -> list[float]:
        return self.embed_texts([text])[0]

    @abc.abstractmethod
    def _embed_uncached(self, texts: list[str]) -> list[list[float]]:
        """真正调用供应商的实现，返回值数量必须与输入一致。"""

    def _validate_vector(self, vector: list[float]) -> None:
        if len(vector) != self._dimension:
            raise EmbeddingError(
                f"Embedding 维度与配置不一致（期望 {self._dimension}，实际 {len(vector)}）",
                reason="invalid_output",
            )
        if not all(math.isfinite(value) for value in vector):
            raise EmbeddingError("Embedding 返回了非法数值", reason="invalid_output")

    def _remember(self, text: str, vector: list[float]) -> None:
        if len(text) > _CACHE_MAX_TEXT_LENGTH:
            return
        if len(self._cache) >= _CACHE_MAX_ENTRIES:
            self._cache.pop(next(iter(self._cache)))
        self._cache[text] = vector


class MockEmbeddingProvider(EmbeddingProvider):
    """字符 bigram + 词级 token 的特征哈希，同一文本结果稳定，无需任何 Key。"""

    name = "mock"

    def _embed_uncached(self, texts: list[str]) -> list[list[float]]:
        return [self._vectorize(text) for text in texts]

    def _vectorize(self, text: str) -> list[float]:
        normalized = text.lower()
        features: dict[str, int] = {}
        for index in range(len(normalized) - 1):
            bigram = normalized[index : index + 2]
            if bigram.strip():
                features[bigram] = features.get(bigram, 0) + 1
        for word in _WORD_PATTERN.findall(normalized):
            token = f"w:{word}"
            features[token] = features.get(token, 0) + 1

        vector = [0.0] * self._dimension
        for feature, count in features.items():
            digest = hashlib.blake2b(feature.encode("utf-8"), digest_size=8).digest()
            hashed = int.from_bytes(digest, "big")
            slot = hashed % self._dimension
            weight = 1.0 + math.log(count)
            vector[slot] += weight if (hashed >> 63) & 1 else -weight

        norm = math.sqrt(sum(value * value for value in vector))
        if norm == 0.0:
            return vector
        return [value / norm for value in vector]


class OpenAICompatibleEmbeddingProvider(EmbeddingProvider):
    """OpenAI 兼容 /embeddings 接口，超时、重试与错误分类。"""

    name = "openai_compatible"

    def __init__(
        self,
        *,
        base_url: str,
        api_key: str,
        model: str,
        dimension: int,
        timeout_seconds: float,
        max_retries: int,
    ) -> None:
        super().__init__(dimension)
        self._base_url = base_url.strip()
        self._api_key = api_key.strip()
        self._model = model.strip()
        self._timeout_seconds = timeout_seconds
        self._max_retries = max(0, max_retries)

    def _embed_uncached(self, texts: list[str]) -> list[list[float]]:
        if not self._api_key:
            raise EmbeddingError("Embedding 服务未配置 API Key", reason="provider_error")
        if not self._base_url or not self._model:
            raise EmbeddingError("Embedding 服务未配置 baseUrl 或 model", reason="provider_error")

        url = f"{self._base_url.rstrip('/')}/embeddings"
        payload = {"model": self._model, "input": list(texts)}
        headers = {
            "Authorization": f"Bearer {self._api_key}",
            "Content-Type": "application/json",
        }
        last_reason = "provider_error"
        for attempt in range(self._max_retries + 1):
            try:
                response = httpx.post(
                    url, json=payload, headers=headers, timeout=self._timeout_seconds
                )
            except httpx.TimeoutException:
                last_reason = "timeout"
                logger.warning("Embedding 调用超时 attempt=%s", attempt + 1)
                self._backoff(attempt)
                continue
            except httpx.HTTPError as exc:
                logger.warning("Embedding 连接失败：%s", type(exc).__name__)
                raise EmbeddingError("Embedding 服务连接失败", reason="provider_error") from exc

            if response.status_code == 429:
                last_reason = "rate_limited"
                logger.warning("Embedding 触发限流 attempt=%s", attempt + 1)
                self._backoff(attempt)
                continue
            if response.status_code >= 500:
                last_reason = "provider_error"
                logger.warning("Embedding 服务异常 status=%s", response.status_code)
                self._backoff(attempt)
                continue
            if response.status_code >= 400:
                raise EmbeddingError(
                    f"Embedding 服务返回错误状态 {response.status_code}", reason="provider_error"
                )
            try:
                body = response.json()
            except ValueError as exc:
                raise EmbeddingError("Embedding 返回内容不是合法 JSON", reason="invalid_output") from exc
            return self._parse(body)

        raise EmbeddingError("Embedding 服务多次调用失败，请稍后重试", reason=last_reason)

    def _parse(self, body: object) -> list[list[float]]:
        try:
            assert isinstance(body, dict)
            items = body["data"]
            assert isinstance(items, list)
            ordered = sorted(items, key=lambda item: item.get("index", 0))
            return [[float(value) for value in item["embedding"]] for item in ordered]
        except (AssertionError, KeyError, TypeError, ValueError) as exc:
            raise EmbeddingError("Embedding 返回结构不合法", reason="invalid_output") from exc

    @staticmethod
    def _backoff(attempt: int) -> None:
        if attempt > 0:
            time.sleep(min(0.5 * (2**attempt), 2.0))


def build_embedding_provider(settings: Settings) -> EmbeddingProvider:
    provider = (settings.embedding_provider or "mock").strip().lower()
    if provider == "mock":
        return MockEmbeddingProvider(dimension=settings.embedding_dimension)
    if provider in ("openai_compatible", "openai"):
        return OpenAICompatibleEmbeddingProvider(
            base_url=settings.embedding_base_url,
            api_key=settings.embedding_api_key,
            model=settings.embedding_model,
            dimension=settings.embedding_dimension,
            timeout_seconds=settings.llm_timeout_seconds,
            max_retries=settings.llm_max_retries,
        )
    raise DependencyUnavailableError(f"不支持的 Embedding 供应商配置：{settings.embedding_provider}")
