import { del, download, get, post, put, upload, type DownloadedFile } from '@/api/http'
import type {
  AiTaskVO,
  AssigneeVO,
  PageResult,
  SuggestionVO,
  TicketAssignPayload,
  TicketAttachmentItem,
  TicketClosePayload,
  TicketCommentPayload,
  TicketCommentQuery,
  TicketCommentVO,
  TicketConfirmPayload,
  TicketCreatePayload,
  TicketDetailVO,
  TicketHistoryQuery,
  TicketHistoryVO,
  TicketListItemVO,
  TicketQuery,
  TicketReasonPayload,
  TicketResolvePayload,
  TicketUpdatePayload,
  TicketVersionPayload,
} from '@/api/types'

/** 创建工单 */
export function createTicket(payload: TicketCreatePayload): Promise<TicketDetailVO> {
  return post<TicketDetailVO>('/tickets', payload)
}

/** 工单分页 */
export function fetchTickets(query: TicketQuery): Promise<PageResult<TicketListItemVO>> {
  return get<PageResult<TicketListItemVO>>('/tickets', query)
}

/** 工单详情：allowedActions 由服务端计算 */
export function fetchTicket(id: number): Promise<TicketDetailVO> {
  return get<TicketDetailVO>(`/tickets/${id}`)
}

/** 编辑工单 */
export function updateTicket(id: number, payload: TicketUpdatePayload): Promise<void> {
  return put<void>(`/tickets/${id}`, payload)
}

/** 可选处理人 */
export function fetchAssignees(): Promise<AssigneeVO[]> {
  return get<AssigneeVO[]>('/tickets/assignees')
}

/** 分派 / 改派 */
export function assignTicket(id: number, payload: TicketAssignPayload): Promise<TicketDetailVO> {
  return post<TicketDetailVO>(`/tickets/${id}/assign`, payload)
}

/** 领取 */
export function claimTicket(id: number, payload: TicketVersionPayload = {}): Promise<TicketDetailVO> {
  return post<TicketDetailVO>(`/tickets/${id}/claim`, payload)
}

/** 受理 */
export function startTicket(id: number, payload: TicketVersionPayload = {}): Promise<TicketDetailVO> {
  return post<TicketDetailVO>(`/tickets/${id}/start`, payload)
}

/** 提交解决方案 */
export function resolveTicket(id: number, payload: TicketResolvePayload): Promise<TicketDetailVO> {
  return post<TicketDetailVO>(`/tickets/${id}/resolve`, payload)
}

/** 申请人确认解决 */
export function confirmTicket(id: number, payload: TicketConfirmPayload): Promise<TicketDetailVO> {
  return post<TicketDetailVO>(`/tickets/${id}/confirm`, payload)
}

/** 重新打开 */
export function reopenTicket(id: number, payload: TicketReasonPayload): Promise<TicketDetailVO> {
  return post<TicketDetailVO>(`/tickets/${id}/reopen`, payload)
}

/** 驳回 */
export function rejectTicket(id: number, payload: TicketReasonPayload): Promise<TicketDetailVO> {
  return post<TicketDetailVO>(`/tickets/${id}/reject`, payload)
}

/** 关闭 */
export function closeTicket(id: number, payload: TicketClosePayload): Promise<TicketDetailVO> {
  return post<TicketDetailVO>(`/tickets/${id}/close`, payload)
}

/** 申请人撤销 */
export function cancelTicket(id: number, payload: TicketReasonPayload): Promise<TicketDetailVO> {
  return post<TicketDetailVO>(`/tickets/${id}/cancel`, payload)
}

/** 评论分页 */
export function fetchTicketComments(
  id: number,
  query: TicketCommentQuery,
): Promise<PageResult<TicketCommentVO>> {
  return get<PageResult<TicketCommentVO>>(`/tickets/${id}/comments`, query)
}

/** 发表评论 */
export function addTicketComment(id: number, payload: TicketCommentPayload): Promise<TicketCommentVO> {
  return post<TicketCommentVO>(`/tickets/${id}/comments`, payload)
}

/** 删除评论 */
export function deleteTicketComment(commentId: number): Promise<void> {
  return del<void>(`/tickets/comments/${commentId}`)
}

/** 操作历史 */
export function fetchTicketHistory(
  id: number,
  query: TicketHistoryQuery,
): Promise<PageResult<TicketHistoryVO>> {
  return get<PageResult<TicketHistoryVO>>(`/tickets/${id}/history`, query)
}

/** 上传工单附件：文件名与类型由后端重新校验 */
export function uploadTicketAttachment(id: number, file: File): Promise<TicketAttachmentItem> {
  const form = new FormData()
  form.append('file', file)
  return upload<TicketAttachmentItem>(`/tickets/${id}/attachments`, form)
}

/** 下载工单附件 */
export function downloadTicketAttachment(attachmentId: number): Promise<DownloadedFile> {
  return download(`/tickets/attachments/${attachmentId}/download`)
}

/** 删除工单附件 */
export function deleteTicketAttachment(attachmentId: number): Promise<void> {
  return del<void>(`/tickets/attachments/${attachmentId}`)
}

/** 提交 AI 分析（异步，返回任务编号便于轮询） */
export function analyzeTicket(id: number): Promise<AiTaskVO> {
  return post<AiTaskVO>(`/tickets/${id}/ai/analyze`)
}

/** 工单 AI 建议列表 */
export function fetchTicketSuggestions(id: number): Promise<SuggestionVO[]> {
  return get<SuggestionVO[]>(`/tickets/${id}/ai/suggestions`)
}

/** 采纳 AI 建议：由服务端按权限写回工单 */
export function adoptTicketSuggestion(id: number, suggestionId: number): Promise<SuggestionVO> {
  return post<SuggestionVO>(`/tickets/${id}/ai/suggestions/${suggestionId}/adopt`)
}
