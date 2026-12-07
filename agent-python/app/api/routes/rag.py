"""知识库检索接口：权限由 Java 负责，Python 只做参数校验与检索。"""

import logging

from fastapi import APIRouter, Depends

from app.core.trace import current_trace_id
from app.schemas.common import ApiResponse
from app.schemas.rag import RagSearchData, RagSearchRequest
from app.services.rag import RagService, get_rag_service, to_rag_chunk

logger = logging.getLogger(__name__)

router = APIRouter(prefix="/api/v1", tags=["rag"])


@router.post(
    "/rag/search",
    response_model=ApiResponse[RagSearchData],
    summary="知识库语义检索",
)
def search_knowledge(
    body: RagSearchRequest,
    service: RagService = Depends(get_rag_service),
) -> ApiResponse[RagSearchData]:
    hits = service.search(
        body.query,
        top_k=body.top_k,
        category_ids=body.category_ids,
        score_threshold=body.score_threshold,
    )
    data = RagSearchData(chunks=[to_rag_chunk(hit) for hit in hits])
    return ApiResponse[RagSearchData](data=data, trace_id=current_trace_id())
