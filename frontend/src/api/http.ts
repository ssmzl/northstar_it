import axios, { type AxiosError, type AxiosInstance } from 'axios'

import type { ApiEnvelope } from '@/api/types'

const http: AxiosInstance = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api/v1',
  timeout: 10000,
})

http.interceptors.response.use(
  (response) => {
    const body = response.data as ApiEnvelope<unknown> | undefined
    if (body && typeof body.code === 'number' && body.code !== 0) {
      return Promise.reject(new Error(body.message || '请求失败'))
    }
    return response
  },
  (error: AxiosError<ApiEnvelope<unknown>>) => {
    const message = error.response?.data?.message ?? error.message ?? '网络异常，请稍后重试'
    return Promise.reject(new Error(message))
  },
)

export default http
