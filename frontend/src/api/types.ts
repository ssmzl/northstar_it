/** 与后端统一响应结构一致：code = 0 表示成功 */
export interface ApiEnvelope<T> {
  code: number
  message: string
  data: T
  traceId: string
}
