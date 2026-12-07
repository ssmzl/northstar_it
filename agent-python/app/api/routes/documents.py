"""知识文档索引接口：只做 HTTP 层与参数校验，业务在 services。"""

import json
import logging

from fastapi import APIRouter, Depends, File, Form, Path, Query, UploadFile
from pydantic import ValidationError

from app.core.config import get_settings
from app.core.errors import BadRequestError
from app.core.trace import current_trace_id
from app.schemas.common import ApiResponse
from app.schemas.documents import (
    DocumentDeleteResult,
    DocumentEnabledRequest,
    DocumentEnabledResult,
    DocumentIndexMetadata,
    IndexResult,
    doc_type_from_filename,
)
from app.services.indexing import DocumentIndexService, get_index_service, get_vector_store
from app.services.vector_store import QdrantVectorStore

logger = logging.getLogger(__name__)

router = APIRouter(prefix="/api/v1", tags=["documents"])


def _parse_metadata(raw: str) -> DocumentIndexMetadata:
    try:
        payload = json.loads(raw)
    except ValueError as exc:
        raise BadRequestError("metadata 必须是合法的 JSON 字符串") from exc
    if not isinstance(payload, dict):
        raise BadRequestError("metadata 必须是 JSON 对象")
    try:
        return DocumentIndexMetadata.model_validate(payload)
    except ValidationError as exc:
        first = exc.errors()[0]
        field = ".".join(str(part) for part in first.get("loc", ()))
        raise BadRequestError(f"metadata 参数不合法：{field} {first.get('msg', '')}") from exc


def _read_upload(file: UploadFile, max_bytes: int) -> bytes:
    content = file.file.read(max_bytes + 1)
    if not content:
        raise BadRequestError("上传文件为空")
    if len(content) > max_bytes:
        raise BadRequestError(f"文件大小超过上限 {max_bytes} 字节")
    return content


def _resolve_extension_type(filename: str) -> str:
    basename = filename.replace("\\", "/").rsplit("/", 1)[-1]
    doc_type = doc_type_from_filename(basename)
    if doc_type is None:
        raise BadRequestError("仅支持 PDF/DOCX/TXT/MD 文件")
    return doc_type


@router.post(
    "/documents/index",
    response_model=ApiResponse[IndexResult],
    summary="解析并索引知识文档",
)
def index_document(
    file: UploadFile = File(..., description="PDF/DOCX/TXT/MD 文档"),
    metadata: str = Form(..., description="索引元数据 JSON 字符串"),
    service: DocumentIndexService = Depends(get_index_service),
) -> ApiResponse[IndexResult]:
    parsed = _parse_metadata(metadata)
    extension_type = _resolve_extension_type(file.filename or "")
    if extension_type != parsed.doc_type:
        raise BadRequestError(
            f"文件扩展名与 docType 不一致：{extension_type} != {parsed.doc_type}"
        )

    content = _read_upload(file, get_settings().max_document_bytes)
    result = service.index_document(content, parsed.doc_type, parsed)
    return ApiResponse[IndexResult](data=result, trace_id=current_trace_id())


@router.post(
    "/documents/{document_id}/metadata",
    response_model=ApiResponse[DocumentEnabledResult],
    summary="同步文档启停状态到向量库",
)
def update_document_enabled(
    body: DocumentEnabledRequest,
    document_id: int = Path(ge=1),
    store: QdrantVectorStore = Depends(get_vector_store),
) -> ApiResponse[DocumentEnabledResult]:
    updated = store.set_enabled(document_id, body.enabled)
    data = DocumentEnabledResult(
        document_id=document_id, enabled=body.enabled, updated=updated
    )
    return ApiResponse[DocumentEnabledResult](data=data, trace_id=current_trace_id())


@router.delete(
    "/documents/{document_id}",
    response_model=ApiResponse[DocumentDeleteResult],
    summary="删除文档向量",
)
def delete_document(
    document_id: int = Path(ge=1),
    version: int | None = Query(default=None, ge=0),
    store: QdrantVectorStore = Depends(get_vector_store),
) -> ApiResponse[DocumentDeleteResult]:
    removed = store.delete_document(document_id, version)
    data = DocumentDeleteResult(
        document_id=document_id, version=version, deleted=removed > 0
    )
    return ApiResponse[DocumentDeleteResult](data=data, trace_id=current_trace_id())
