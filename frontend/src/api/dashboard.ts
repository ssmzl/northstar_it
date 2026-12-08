import { get } from '@/api/http'
import type { DashboardSummaryQuery, DashboardSummaryVO } from '@/api/types'

/** 工作台摘要：无权限的指标返回 null，前端不自行推断权限 */
export function fetchDashboardSummary(params?: DashboardSummaryQuery): Promise<DashboardSummaryVO> {
  return get<DashboardSummaryVO>('/dashboard/summary', params)
}
