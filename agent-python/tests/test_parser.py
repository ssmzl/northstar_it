"""文档解析测试：TXT/MD/PDF/DOCX 与异常输入。"""

import io

import pytest
from docx import Document
from reportlab.pdfgen import canvas

from app.services.parser import DocumentParseError, parse_document


def _make_pdf(text: str) -> bytes:
    buffer = io.BytesIO()
    pdf = canvas.Canvas(buffer)
    pdf.drawString(72, 720, text)
    pdf.showPage()
    pdf.save()
    return buffer.getvalue()


def _make_docx() -> bytes:
    document = Document()
    document.add_paragraph("VPN 连接失败时请先检查网络策略")
    document.add_paragraph("其次确认客户端版本")
    table = document.add_table(rows=1, cols=2)
    table.cell(0, 0).text = "错误码"
    table.cell(0, 1).text = "E1024"
    buffer = io.BytesIO()
    document.save(buffer)
    return buffer.getvalue()


def test_parse_txt_utf8() -> None:
    text = parse_document("打印机无法连接。\n\n请重启打印服务。".encode("utf-8"), "TXT")

    assert "打印机无法连接" in text
    assert "请重启打印服务" in text


def test_parse_txt_falls_back_to_gb18030() -> None:
    text = parse_document("登录故障排查".encode("gb18030"), "TXT")

    assert text == "登录故障排查"


def test_parse_markdown_keeps_paragraphs() -> None:
    content = "# VPN 指南\n\n1. 检查网络\n\n2. 重启客户端".encode("utf-8")

    text = parse_document(content, "MD")

    assert text.startswith("# VPN 指南")
    assert "重启客户端" in text


def test_parse_docx_includes_paragraphs_and_tables() -> None:
    text = parse_document(_make_docx(), "DOCX")

    assert "VPN 连接失败时请先检查网络策略" in text
    assert "其次确认客户端版本" in text
    assert "错误码 | E1024" in text


def test_parse_pdf_extracts_page_text() -> None:
    text = parse_document(_make_pdf("VPN access guide for staff"), "PDF")

    assert "VPN access guide for staff" in text


def test_parse_rejects_empty_content() -> None:
    with pytest.raises(DocumentParseError) as error:
        parse_document(b"", "TXT")

    assert "为空" in str(error.value)


def test_parse_rejects_blank_text() -> None:
    with pytest.raises(DocumentParseError):
        parse_document(b"   \n\n\t  ", "MD")


def test_parse_rejects_unsupported_doc_type() -> None:
    with pytest.raises(DocumentParseError) as error:
        parse_document(b"col1,col2", "XLSX")

    assert "不支持的文档类型" in str(error.value)


def test_parse_rejects_corrupted_pdf() -> None:
    with pytest.raises(DocumentParseError):
        parse_document(b"%PDF-1.4 broken stream", "PDF")


def test_parse_normalizes_windows_newlines() -> None:
    text = parse_document("第一段\r\n\r\n\r\n第二段".encode("utf-8"), "TXT")

    assert text == "第一段\n\n第二段"
