import { ApiError } from '@/api/error'
import { BASE_URL } from '@/api/http'
import { getAccessToken } from '@/utils/token'

export interface SseHandlers {
  /** 每收到一个完整事件回调一次；data 为 JSON 解析结果 */
  onEvent: (event: string, data: unknown) => void
  signal?: AbortSignal
}

function isAbortError(error: unknown): boolean {
  return error instanceof DOMException
    ? error.name === 'AbortError'
    : error instanceof Error && error.name === 'AbortError'
}

function parseJson(text: string): { ok: boolean; value: unknown } {
  try {
    return { ok: true, value: JSON.parse(text) as unknown }
  } catch {
    return { ok: false, value: undefined }
  }
}

/** 解析单个事件块：支持多行 data 与默认 message 事件名 */
function dispatchEvent(raw: string, onEvent: SseHandlers['onEvent']): void {
  let event = 'message'
  const dataLines: string[] = []
  for (const line of raw.split('\n')) {
    if (!line || line.startsWith(':')) {
      continue
    }
    const index = line.indexOf(':')
    const field = index >= 0 ? line.slice(0, index) : line
    let value = index >= 0 ? line.slice(index + 1) : ''
    if (value.startsWith(' ')) {
      value = value.slice(1)
    }
    if (field === 'event') {
      event = value || 'message'
    } else if (field === 'data') {
      dataLines.push(value)
    }
  }
  if (dataLines.length === 0) {
    return
  }
  const parsed = parseJson(dataLines.join('\n'))
  if (!parsed.ok) {
    // 非 JSON 事件无法处理，跳过而不是中断流
    return
  }
  onEvent(event, parsed.value)
}

/**
 * POST 方式发起 SSE 请求：fetch + ReadableStream 手动解析，便于携带令牌与请求体。
 */
export async function postSse(url: string, body: unknown, handlers: SseHandlers): Promise<void> {
  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    Accept: 'text/event-stream',
  }
  const token = getAccessToken()
  if (token) {
    headers.Authorization = `Bearer ${token}`
  }

  let response: Response
  try {
    response = await fetch(`${BASE_URL}${url}`, {
      method: 'POST',
      headers,
      body: JSON.stringify(body ?? {}),
      signal: handlers.signal,
    })
  } catch (error) {
    if (isAbortError(error)) {
      return
    }
    throw new ApiError('AI 服务连接失败，请稍后重试')
  }

  if (!response.ok || !response.body) {
    const text = await response.text().catch(() => '')
    const parsed = parseJson(text)
    const envelope = parsed.ok && parsed.value && typeof parsed.value === 'object'
      ? (parsed.value as { code?: number; message?: string; traceId?: string })
      : undefined
    if (typeof envelope?.code === 'number') {
      throw new ApiError(envelope.message || '请求失败', envelope.code, response.status, envelope.traceId ?? '')
    }
    throw new ApiError(text || `请求失败（HTTP ${response.status}）`, -1, response.status)
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  try {
    for (;;) {
      const { done, value } = await reader.read()
      if (done) {
        break
      }
      buffer = (buffer + decoder.decode(value, { stream: true })).replace(/\r\n/g, '\n')
      let boundary = buffer.indexOf('\n\n')
      while (boundary >= 0) {
        const raw = buffer.slice(0, boundary)
        buffer = buffer.slice(boundary + 2)
        dispatchEvent(raw, handlers.onEvent)
        boundary = buffer.indexOf('\n\n')
      }
    }
    if (buffer.trim()) {
      dispatchEvent(buffer, handlers.onEvent)
    }
  } catch (error) {
    if (isAbortError(error)) {
      return
    }
    throw error instanceof ApiError ? error : new ApiError('AI 流式响应中断，请稍后重试')
  } finally {
    reader.releaseLock()
  }
}
