import { download, get, type DownloadedFile } from '@/api/http'
import type {
  AiMetricsVO,
  AnalyticsOverviewVO,
  DistributionItemVO,
  DistributionQuery,
  SlaMetricsVO,
  TrendPointVO,
  TrendQuery,
} from '@/api/types'

/** 概览指标 */
export function fetchOverview(range: string): Promise<AnalyticsOverviewVO> {
  return get<AnalyticsOverviewVO>('/analytics/overview', { range })
}

/** 工单趋势 */
export function fetchTrend(query: TrendQuery): Promise<TrendPointVO[]> {
  return get<TrendPointVO[]>('/analytics/tickets/trend', query)
}

/** 工单分布 */
export function fetchDistribution(query: DistributionQuery): Promise<DistributionItemVO[]> {
  return get<DistributionItemVO[]>('/analytics/tickets/distribution', query)
}

/** SLA 指标 */
export function fetchSla(range: string): Promise<SlaMetricsVO> {
  return get<SlaMetricsVO>('/analytics/sla', { range })
}

/** AI 与 Agent 指标 */
export function fetchAiMetrics(range: string): Promise<AiMetricsVO> {
  return get<AiMetricsVO>('/analytics/ai', { range })
}

/** 导出聚合指标 CSV：需要 analytics:export 权限 */
export function exportAnalytics(range: string): Promise<DownloadedFile> {
  return download('/analytics/export', { range }, `northstar-analytics-${range}.csv`)
}
