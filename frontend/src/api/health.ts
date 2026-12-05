import http from '@/api/http'
import type { ApiEnvelope } from '@/api/types'

export interface HealthData {
  service: string
  status: string
  serverTime: string
}

export async function fetchHealth(): Promise<HealthData> {
  const response = await http.get<ApiEnvelope<HealthData>>('/health')
  return response.data.data
}
