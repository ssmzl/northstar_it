"""文档解析：把 PDF/DOCX/TXT/MD 转成可切片的纯文本。"""

import io
import logging
import re

from app.core.errors import BadRequestError
from app.schemas.documents import DOC_TYPES

logger = logging.getLogger(__name__)

MAX_PAGES = 500
MAX_CHARS = 2_000_000

_BLANK_LINES = re.compile(r"\n{3,}")
_SPACES = re.compile(r"[ \t\u00a0]+")


class DocumentParseError(BadRequestError):
    """确定性解析失败：调用方应把文档标记为 FAILED，而不是让接口报 500。"""


def parse_document(content: bytes, doc_type: str) -> str:
    """按文档类型解析文本，空文本或不支持的类型抛可读的中文解析错误。"""
    if not content:
        raise DocumentParseError("文档内容为空，无法解析")

    normalized_type = doc_type.strip().upper()
    if normalized_type not in DOC_TYPES:
        raise DocumentParseError(f"不支持的文档类型：{doc_type}")

    if normalized_type == "PDF":
        text = _parse_pdf(content)
    elif normalized_type == "DOCX":
        text = _parse_docx(content)
    else:
        text = _decode_text(content)

    text = _normalize(text)
    if not text:
        raise DocumentParseError("文档未解析出可索引文本（可能为空文件或纯图片扫描件）")
    if len(text) > MAX_CHARS:
        raise DocumentParseError(f"文档正文超过上限 {MAX_CHARS} 字符，请拆分后重新上传")
    return text


def _decode_text(content: bytes) -> str:
    try:
        return content.decode("utf-8")
    except UnicodeDecodeError:
        logger.info("文本不是 UTF-8 编码，回退 gb18030 解码")
        return content.decode("gb18030", errors="replace")


def _parse_pdf(content: bytes) -> str:
    from pypdf import PdfReader

    try:
        reader = PdfReader(io.BytesIO(content))
        if reader.is_encrypted:
            raise DocumentParseError("PDF 已加密，无法解析")
        page_count = len(reader.pages)
        if page_count > MAX_PAGES:
            raise DocumentParseError(f"PDF 页数 {page_count} 超过上限 {MAX_PAGES} 页")
        parts: list[str] = []
        total_chars = 0
        for page in reader.pages:
            page_text = page.extract_text() or ""
            total_chars += len(page_text)
            if total_chars > MAX_CHARS:
                raise DocumentParseError(f"PDF 文本超过上限 {MAX_CHARS} 字符，请拆分后重新上传")
            parts.append(page_text)
        return "\n\n".join(parts)
    except DocumentParseError:
        raise
    except Exception as exc:  # pypdf 的异常类型较多，统一转成可读解析错误
        logger.warning("PDF 解析失败：%s", type(exc).__name__)
        raise DocumentParseError("PDF 文件解析失败，可能文件损坏或格式不受支持") from exc


def _parse_docx(content: bytes) -> str:
    import docx
    from docx.document import Document as DocxDocument

    try:
        document: DocxDocument = docx.Document(io.BytesIO(content))
    except Exception as exc:
        logger.warning("DOCX 解析失败：%s", type(exc).__name__)
        raise DocumentParseError("DOCX 文件解析失败，可能文件损坏或格式不受支持") from exc

    parts = [paragraph.text for paragraph in document.paragraphs if paragraph.text.strip()]
    for table in document.tables:
        for row in table.rows:
            cells = [cell.text.strip() for cell in row.cells if cell.text.strip()]
            if cells:
                parts.append(" | ".join(cells))
    return "\n\n".join(parts)


def _normalize(text: str) -> str:
    unified = text.replace("\r\n", "\n").replace("\r", "\n").replace("\u3000", " ")
    unified = _SPACES.sub(" ", unified)
    unified = "\n".join(line.strip() for line in unified.split("\n"))
    unified = _BLANK_LINES.sub("\n\n", unified)
    return unified.strip()
