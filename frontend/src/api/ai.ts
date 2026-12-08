import { del, get, post } from '@/api/http'
import type {
  CitationItem,
  ConversationCreatePayload,
  ConversationVO,
  MessagePageVO,
  MessageQuery,
  PageResult,
  SendMessagePayload,
  SendMessageVO,
  StreamDonePayload,
  StreamMessageHandlers,
} from '@/api/types'
import { postSse } from '@/utils/sse'

/** 创建会话 */
export function createConversation(payload: ConversationCreatePayload): Promise<ConversationVO> {
  return post<ConversationVO>('/ai/conversations', payload)
}

/** 本人会话分页 */
export function fetchConversations(query: {
  pageNum?: number
  pageSize?: number
}): Promise<PageResult<ConversationVO>> {
  return get<PageResult<ConversationVO>>('/ai/conversations', query)
}

/** 会话详情 */
export function fetchConversation(id: number): Promise<ConversationVO> {
  return get<ConversationVO>(`/ai/conversations/${id}`)
}

/** 删除会话 */
export function deleteConversation(id: number): Promise<void> {
  return del<void>(`/ai/conversations/${id}`)
}

/** 会话消息分页：hasMore 表示更早的消息是否还有 */
export function fetchMessages(id: number, query: MessageQuery = {}): Promise<MessagePageVO> {
  return get<MessagePageVO>(`/ai/conversations/${id}/messages`, query)
}

/** 同步问答：一次性返回完整回答与引用来源 */
export function sendMessage(id: number, payload: SendMessagePayload): Promise<SendMessageVO> {
  return post<SendMessageVO>(`/ai/conversations/${id}/messages`, payload)
}

/** SSE 事件 data 统一按对象读取，避免使用 any */
function asRecord(data: unknown): Record<string, unknown> {
  return data && typeof data === 'object' ? (data as Record<string, unknown>) : {}
}

function toCitation(data: unknown): CitationItem | null {
  const source = asRecord(data)
  if (typeof source.documentId !== 'number' || typeof source.documentTitle !== 'string') {
    return null
  }
  return {
    documentId: source.documentId,
    documentTitle: source.documentTitle,
    chunkIndex: typeof source.chunkIndex === 'number' ? source.chunkIndex : 0,
    score: typeof source.score === 'number' ? source.score : undefined,
  }
}

function toDone(data: unknown): StreamDonePayload {
  const source = asRecord(data)
  const citations = Array.isArray(source.citations)
    ? source.citations
      .map((item) => toCitation(item))
      .filter((item): item is CitationItem => item !== null)
    : undefined
  return {
    assistantMessageId: typeof source.assistantMessageId === 'number' ? source.assistantMessageId : null,
    runNo: typeof source.runNo === 'string' ? source.runNo : '',
    degraded: source.degraded === true,
    modelName: typeof source.modelName === 'string' ? source.modelName : undefined,
    content: typeof source.content === 'string' ? source.content : undefined,
    citations,
  }
}

/**
 * 流式问答：事件协议为 message（增量）/ citation / done / error。
 * 客户端主动中断（AbortError）时静默结束。
 */
export async function streamMessage(
  id: number,
  payload: SendMessagePayload,
  handlers: StreamMessageHandlers,
  signal?: AbortSignal,
): Promise<void> {
  await postSse(`/ai/conversations/${id}/messages/stream`, payload, {
    signal,
    onEvent: (event, data) => {
      if (event === 'message') {
        const delta = asRecord(data).delta
        if (typeof delta === 'string' && delta) {
          handlers.onMessage(delta)
        }
        return
      }
      if (event === 'citation') {
        const citation = toCitation(data)
        if (citation) {
          handlers.onCitation(citation)
        }
        return
      }
      if (event === 'done') {
        handlers.onDone(toDone(data))
        return
      }
      if (event === 'error') {
        const source = asRecord(data)
        handlers.onError({
          code: typeof source.code === 'number' ? source.code : -1,
          message: typeof source.message === 'string' && source.message
            ? source.message
            : 'AI 服务暂不可用',
        })
      }
    },
  })
}
