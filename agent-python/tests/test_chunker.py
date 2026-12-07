"""切片测试：边界、重叠、超长段落与索引连续性。"""

import pytest

from app.core.errors import BadRequestError
from app.services.chunker import split_chunks


def test_empty_text_returns_no_chunks() -> None:
    assert split_chunks("", chunk_size=100, chunk_overlap=10) == []
    assert split_chunks("   \n\n  \n", chunk_size=100, chunk_overlap=10) == []


def test_chunk_index_is_continuous_and_content_not_empty() -> None:
    text = "\n\n".join(f"第{index}段内容" * 20 for index in range(10))

    chunks = split_chunks(text, chunk_size=200, chunk_overlap=20)

    assert len(chunks) > 1
    assert [chunk.chunk_index for chunk in chunks] == list(range(len(chunks)))
    assert all(chunk.content.strip() for chunk in chunks)
    assert all(len(chunk.content) <= 200 for chunk in chunks)


def test_long_paragraph_is_hard_split() -> None:
    text = "A" * 5000

    chunks = split_chunks(text, chunk_size=800, chunk_overlap=120)

    assert len(chunks) == 7
    assert all(len(chunk.content) <= 800 for chunk in chunks)
    assert all(set(chunk.content) <= {"A", "\n"} for chunk in chunks)
    assert chunks[0].content == "A" * 800
    assert chunks[-1].content.endswith("A" * 200)


def test_overlap_carries_previous_tail() -> None:
    text = "\n\n".join(["a" * 300, "b" * 300, "c" * 300])

    chunks = split_chunks(text, chunk_size=800, chunk_overlap=120)

    assert len(chunks) == 2
    assert chunks[0].content.endswith("b" * 300)
    assert chunks[1].content.startswith("b" * 120)
    assert chunks[1].content.endswith("c" * 300)


def test_short_paragraphs_are_aggregated() -> None:
    text = "\n\n".join(["第一段 100 字" * 10, "第二段 100 字" * 10])

    chunks = split_chunks(text, chunk_size=1000, chunk_overlap=100)

    assert len(chunks) == 1
    assert "第一段" in chunks[0].content and "第二段" in chunks[0].content


def test_invalid_chunk_config_is_rejected() -> None:
    with pytest.raises(BadRequestError):
        split_chunks("内容", chunk_size=0, chunk_overlap=0)
    with pytest.raises(BadRequestError):
        split_chunks("内容", chunk_size=100, chunk_overlap=100)
