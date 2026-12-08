import axios, {
  type AxiosError,
  type AxiosInstance,
  type AxiosRequestConfig,
  type AxiosResponse,
  type InternalAxiosRequestConfig,
} from 'axios'

import { ApiError } from '@/api/error'
import type { Result, TokenResponse } from '@/api/types'
import { clearTokens, getAccessToken, getRefreshToken, setTokens } from '@/utils/token'

/** 接口前缀：默认走 Vite 代理，部署时可用 VITE_API_BASE_URL 覆盖 */
export const BASE_URL = import.meta.env.VITE_API_BASE_URL || '/api/v1'

const TIMEOUT = 15000

/** 需要触发令牌刷新的业务码：40101 未登录 / 40102 令牌过期 */
const UNAUTHORIZED_CODES = [40101, 40102]

/** 登录、刷新接口自身不参与刷新重放，避免死循环或重复跳转 */
const AUTH_ENDPOINTS = ['/auth/login', '/auth/refresh']

interface RetriableConfig extends InternalAxiosRequestConfig {
  /** 标记已重放一次，防止连续 401 无限重试 */
  _retried?: boolean
}

const http: AxiosInstance = axios.create({ baseURL: BASE_URL, timeout: TIMEOUT })

http.interceptors.request.use((config) => {
  const token = getAccessToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

/** 单飞刷新：并发请求同时 401 时只发一次刷新请求 */
let refreshPromise: Promise<string> | null = null

function refreshAccessToken(): Promise<string> {
  if (!refreshPromise) {
    refreshPromise = requestNewToken().finally(() => {
      refreshPromise = null
    })
  }
  return refreshPromise
}

async function requestNewToken(): Promise<string> {
  const refreshToken = getRefreshToken()
  if (!refreshToken) {
    throw new ApiError('登录已过期，请重新登录', 40101, 401)
  }
  // 独立实例：不经过拦截器，避免刷新请求自身再次触发刷新逻辑
  const response = await axios.post<Result<TokenResponse>>(
    `${BASE_URL}/auth/refresh`,
    { refreshToken },
    { timeout: TIMEOUT },
  )
  const body = response.data
  if (!body || body.code !== 0 || !body.data?.accessToken) {
    throw new ApiError(body?.message || '刷新登录状态失败', body?.code ?? 40101, response.status, body?.traceId)
  }
  setTokens(body.data.accessToken, body.data.refreshToken)
  return body.data.accessToken
}

function redirectToLogin(): void {
  clearTokens()
  if (window.location.pathname.startsWith('/login')) {
    return
  }
  const current = window.location.pathname + window.location.search
  window.location.assign(`/login?redirect=${encodeURIComponent(current)}`)
}

function isUnauthorized(httpStatus: number | undefined, code: number): boolean {
  return httpStatus === 401 || UNAUTHORIZED_CODES.includes(code)
}

function isAuthEndpoint(url: string | undefined): boolean {
  if (!url) {
    return false
  }
  return AUTH_ENDPOINTS.some((endpoint) => url.includes(endpoint))
}

/** 刷新令牌成功后重放原请求一次；刷新失败则清理登录态并跳登录页 */
async function retryAfterRefresh(
  config: InternalAxiosRequestConfig,
  origin: ApiError,
): Promise<AxiosResponse> {
  const retriable = config as RetriableConfig
  if (retriable._retried) {
    redirectToLogin()
    throw origin
  }
  try {
    await refreshAccessToken()
  } catch {
    redirectToLogin()
    throw origin
  }
  // 重放时由请求拦截器注入新的访问令牌
  const replay: RetriableConfig = { ...retriable, _retried: true }
  return http.request(replay)
}

function envelopeOf(data: unknown): Result<unknown> | undefined {
  if (data && typeof data === 'object' && 'code' in data) {
    return data as Result<unknown>
  }
  return undefined
}

http.interceptors.response.use(
  (response) => {
    const body = envelopeOf(response.data)
    if (body && typeof body.code === 'number' && body.code !== 0) {
      const error = new ApiError(body.message || '请求失败', body.code, response.status, body.traceId)
      if (isUnauthorized(response.status, body.code) && !isAuthEndpoint(response.config.url)) {
        return retryAfterRefresh(response.config, error)
      }
      return Promise.reject(error)
    }
    return response
  },
  (error: AxiosError<unknown>) => {
    const response = error.response
    const body = envelopeOf(response?.data)
    const code = typeof body?.code === 'number' ? body.code : -1
    const message = body?.message
      || (response ? `请求失败（HTTP ${response.status}）` : '网络异常，请稍后重试')
    const apiError = new ApiError(message, code, response?.status ?? 0, body?.traceId ?? '')
    if (response && error.config
      && isUnauthorized(response.status, code)
      && !isAuthEndpoint(error.config.url)) {
      return retryAfterRefresh(error.config, apiError)
    }
    return Promise.reject(apiError)
  },
)

/** 统一取出 Result.data，业务码校验已在拦截器完成 */
function unwrap<T>(response: AxiosResponse<Result<T>>): T {
  return response.data?.data as T
}

export async function get<T>(url: string, params?: object): Promise<T> {
  const response = await http.get<Result<T>>(url, { params })
  return unwrap(response)
}

export async function post<T>(url: string, body?: unknown, config?: AxiosRequestConfig): Promise<T> {
  const response = await http.post<Result<T>>(url, body, config)
  return unwrap(response)
}

export async function put<T>(url: string, body?: unknown): Promise<T> {
  const response = await http.put<Result<T>>(url, body)
  return unwrap(response)
}

export async function del<T>(url: string): Promise<T> {
  const response = await http.delete<Result<T>>(url)
  return unwrap(response)
}

/** multipart 上传：不手动设置 Content-Type，交由浏览器补全 boundary */
export async function upload<T>(url: string, formData: FormData): Promise<T> {
  const response = await http.post<Result<T>>(url, formData)
  return unwrap(response)
}

/** 二进制下载结果 */
export interface DownloadedFile {
  blob: Blob
  fileName: string
}

/**
 * 文件下载：后端以 attachment 响应，文件名从 Content-Disposition 解析。
 * 失败时后端仍返回 JSON 错误体，这里转成可读文案而不是把 Blob 当成错误信息。
 */
export async function download(
  url: string,
  params?: object,
  fallbackName = 'download.bin',
): Promise<DownloadedFile> {
  let response: AxiosResponse<Blob>
  try {
    response = await http.get<Blob>(url, { params, responseType: 'blob' })
  } catch (error) {
    throw blobError(error, fallbackName)
  }
  const disposition = response.headers['content-disposition'] as string | undefined
  return { blob: response.data, fileName: fileNameOf(disposition, fallbackName) }
}

/** 下载失败时给可读文案：403 明确提示缺少导出权限 */
function blobError(error: unknown, fallbackName: string): unknown {
  if (!(error instanceof ApiError)) {
    return error
  }
  if (error.httpStatus === 403) {
    return new ApiError('没有下载权限，请联系管理员申请对应权限', error.code, error.httpStatus, error.traceId)
  }
  return new ApiError(error.message || `下载失败：${fallbackName}`, error.code, error.httpStatus, error.traceId)
}

/** 优先取 RFC 5987 的 filename*，中文文件名需要解码 */
function fileNameOf(disposition: string | undefined, fallback: string): string {
  if (!disposition) {
    return fallback
  }
  const encoded = /filename\*=UTF-8''([^;]+)/i.exec(disposition)
  if (encoded && encoded[1]) {
    try {
      return decodeURIComponent(encoded[1])
    } catch {
      // 解码失败时回退到普通 filename
    }
  }
  const plain = /filename=(?!\*)"?([^";]+)"?/i.exec(disposition)
  return plain && plain[1] ? plain[1] : fallback
}

/** 触发浏览器保存 Blob */
export function saveBlob(blob: Blob, fileName: string): void {
  const url = window.URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = fileName
  document.body.appendChild(anchor)
  anchor.click()
  document.body.removeChild(anchor)
  window.URL.revokeObjectURL(url)
}

export default http
