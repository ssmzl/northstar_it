/**
 * 业务/网络错误统一异常：http.ts 与 utils/sse.ts 共用，避免循环依赖。
 */
export class ApiError extends Error {
  /** 业务码：code = 0 表示成功，非 0 为失败 */
  readonly code: number
  /** HTTP 状态码，网络异常时为 0 */
  readonly httpStatus: number
  /** 后端请求追踪标识，便于排查 */
  readonly traceId: string

  constructor(message: string, code = -1, httpStatus = 0, traceId = '') {
    super(message)
    this.name = 'ApiError'
    this.code = code
    this.httpStatus = httpStatus
    this.traceId = traceId
  }
}

/** 判断是否为业务异常，用于区分编程错误 */
export function isApiError(error: unknown): error is ApiError {
  return error instanceof ApiError
}

/** 提取可展示的错误信息 */
export function errorMessageOf(error: unknown, fallback = '请求失败，请稍后重试'): string {
  if (error instanceof ApiError) {
    return error.message || fallback
  }
  if (error instanceof Error) {
    return error.message || fallback
  }
  return fallback
}
