"""白名单只读工具实现：工单/用户信息经 Java 内部 API，知识检索走本地 RAG。"""

import asyncio
import logging

from app.services.java_client import JavaClient, ToolResult
from app.services.rag import RagService, build_snippet
from app.tools.registry import (
    TOOL_GET_TICKET_COMMENTS,
    TOOL_GET_TICKET_CONTEXT,
    TOOL_GET_TICKET_HISTORY,
    TOOL_GET_USER_BRIEF,
    TOOL_SEARCH_KNOWLEDGE,
    GetTicketCommentsArgs,
    GetTicketContextArgs,
    GetTicketHistoryArgs,
    GetUserBriefArgs,
    SearchKnowledgeArgs,
    ToolContext,
    ToolDefinition,
    ToolRegistry,
)

logger = logging.getLogger(__name__)


def build_tool_registry(java_client: JavaClient, rag_service: RagService) -> ToolRegistry:
    """构建白名单注册表：参数上限统一由 registry 常量约束。"""

    async def get_ticket_context(args: GetTicketContextArgs, ctx: ToolContext) -> ToolResult:
        return await java_client.get_ticket(args.ticket_id, ctx.actor_user_id)

    async def get_ticket_history(args: GetTicketHistoryArgs, ctx: ToolContext) -> ToolResult:
        return await java_client.get_ticket_history(
            args.ticket_id, args.limit, ctx.actor_user_id
        )

    async def get_ticket_comments(args: GetTicketCommentsArgs, ctx: ToolContext) -> ToolResult:
        return await java_client.get_ticket_comments(
            args.ticket_id, args.include_internal, ctx.actor_user_id
        )

    async def get_user_brief(args: GetUserBriefArgs, ctx: ToolContext) -> ToolResult:
        return await java_client.get_user_brief(args.user_id, ctx.actor_user_id)

    async def search_knowledge(args: SearchKnowledgeArgs, ctx: ToolContext) -> ToolResult:
        del ctx  # 检索不涉及用户数据范围，可见文档由 Java 侧决定
        hits = await asyncio.to_thread(rag_service.search, args.query, args.top_k)
        return ToolResult.success(
            [
                {
                    "documentId": hit.document_id,
                    "documentTitle": hit.document_title,
                    "chunkIndex": hit.chunk_index,
                    "score": hit.score,
                    "snippet": build_snippet(hit.content),
                }
                for hit in hits
            ]
        )

    return ToolRegistry(
        [
            ToolDefinition(
                name=TOOL_GET_TICKET_CONTEXT,
                description="按工单主键查询当前用户可见的工单摘要（类型、优先级、状态、标题与描述）",
                args_model=GetTicketContextArgs,
                execute=get_ticket_context,
            ),
            ToolDefinition(
                name=TOOL_GET_TICKET_HISTORY,
                description="查询工单最近的处理历史（状态变更、分派与操作备注）",
                args_model=GetTicketHistoryArgs,
                execute=get_ticket_history,
            ),
            ToolDefinition(
                name=TOOL_GET_TICKET_COMMENTS,
                description="查询工单评论摘要，默认不包含内部评论",
                args_model=GetTicketCommentsArgs,
                execute=get_ticket_comments,
            ),
            ToolDefinition(
                name=TOOL_GET_USER_BRIEF,
                description="查询用户简要信息（姓名、部门、角色编码），不含联系方式",
                args_model=GetUserBriefArgs,
                execute=get_user_brief,
            ),
            ToolDefinition(
                name=TOOL_SEARCH_KNOWLEDGE,
                description="在企业知识库中检索与问题相关的资料片段",
                args_model=SearchKnowledgeArgs,
                execute=search_knowledge,
            ),
        ]
    )
