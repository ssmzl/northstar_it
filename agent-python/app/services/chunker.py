"""文本切片：按段落边界聚合到目标长度，保留重叠，超长段落硬切。"""

import re

from app.core.errors import BadRequestError
from app.schemas.documents import TextChunk

_PARAGRAPH_SEPARATOR = re.compile(r"\n\s*\n")
_JOINER = "\n\n"


def split_chunks(text: str, chunk_size: int, chunk_overlap: int) -> list[TextChunk]:
    """切分文本，返回 chunkIndex 从 0 连续递增且内容非空的切片列表。"""
    if chunk_size <= 0:
        raise BadRequestError("chunkSize 必须大于 0")
    if chunk_overlap < 0 or chunk_overlap >= chunk_size:
        raise BadRequestError("chunkOverlap 必须满足 0 <= chunkOverlap < chunkSize")

    units: list[str] = []
    for paragraph in _paragraphs(text):
        units.extend(_hard_split(paragraph, chunk_size))
    if not units:
        return []

    contents: list[str] = []
    buffer = ""
    for unit in units:
        if not buffer:
            buffer = unit
            continue
        merged = f"{buffer}{_JOINER}{unit}"
        if len(merged) <= chunk_size:
            buffer = merged
            continue
        contents.append(buffer)
        buffer = _carry_overlap(buffer, unit, chunk_size, chunk_overlap)

    if buffer:
        contents.append(buffer)

    non_empty = [content.strip() for content in contents if content.strip()]
    return [
        TextChunk(chunk_index=index, content=content)
        for index, content in enumerate(non_empty)
    ]


def _paragraphs(text: str) -> list[str]:
    candidates = _PARAGRAPH_SEPARATOR.split(text or "")
    paragraphs = [candidate.strip() for candidate in candidates]
    return [paragraph for paragraph in paragraphs if paragraph]


def _hard_split(paragraph: str, chunk_size: int) -> list[str]:
    if len(paragraph) <= chunk_size:
        return [paragraph]
    return [paragraph[start : start + chunk_size] for start in range(0, len(paragraph), chunk_size)]


def _carry_overlap(previous: str, unit: str, chunk_size: int, chunk_overlap: int) -> str:
    if chunk_overlap <= 0:
        return unit
    tail = previous[-chunk_overlap:].lstrip()
    if not tail:
        return unit
    merged = f"{tail}{_JOINER}{unit}"
    return merged if len(merged) <= chunk_size else unit
