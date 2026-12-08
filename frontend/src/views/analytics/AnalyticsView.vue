<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import type { Ref } from 'vue'
import * as echarts from 'echarts/core'
import type { EChartsCoreOption, EChartsType } from 'echarts/core'
import { BarChart, LineChart, PieChart } from 'echarts/charts'
import { GridComponent, LegendComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import { ElMessage } from 'element-plus'
import { Download, Refresh } from '@element-plus/icons-vue'

import MetricCard from '@/components/common/MetricCard.vue'
import PageHeader from '@/components/common/PageHeader.vue'
import {
  exportAnalytics,
  fetchAiMetrics,
  fetchDistribution,
  fetchOverview,
  fetchSla,
  fetchTrend,
} from '@/api/analytics'
import { errorMessageOf } from '@/api/error'
import { saveBlob } from '@/api/http'
import type {
  AiMetricsVO,
  AnalyticsOverviewVO,
  DistributionItemVO,
  SlaMetricsVO,
  TrendPointVO,
} from '@/api/types'
import {
  PERMISSIONS,
  TICKET_PRIORITY_OPTIONS,
  TICKET_STATUS_OPTIONS,
  TICKET_TYPE_OPTIONS,
  labelOf,
  type Option,
} from '@/constants/enums'
import { useAuthStore } from '@/stores/auth'
import { formatPercent } from '@/utils/format'

/** ECharts 按需引入：折线 / 柱状 / 饼图 + 网格、提示、图例 + Canvas 渲染器 */
echarts.use([
  LineChart,
  BarChart,
  PieChart,
  GridComponent,
  TooltipComponent,
  LegendComponent,
  CanvasRenderer,
])

type RangeKey = '7d' | '30d' | '90d'
type Granularity = 'day' | 'week'
type Dimension = 'status' | 'type' | 'priority' | 'department'
type ChartKey = 'trend' | 'distribution' | 'sla' | 'ai'

interface MetricItem {
  key: string
  label: string
  value: string
  hint: string
  tone: 'default' | 'brand' | 'warning' | 'danger'
}

interface RateRow {
  label: string
  value: number
}

const RANGE_OPTIONS: { value: RangeKey; label: string }[] = [
  { value: '7d', label: '近 7 天' },
  { value: '30d', label: '近 30 天' },
  { value: '90d', label: '近 90 天' },
]

const RANGE_LABELS: Record<RangeKey, string> = {
  '7d': '近 7 天',
  '30d': '近 30 天',
  '90d': '近 90 天',
}

const DIMENSION_OPTIONS: { value: Dimension; label: string }[] = [
  { value: 'status', label: '状态' },
  { value: 'type', label: '类型' },
  { value: 'priority', label: '优先级' },
  { value: 'department', label: '部门' },
]

/** 维度 → 本地字典：后端已本地化的 label 优先，未本地化时按字典兜底 */
const DIMENSION_DICTS: Record<Exclude<Dimension, 'department'>, Option[]> = {
  status: TICKET_STATUS_OPTIONS,
  type: TICKET_TYPE_OPTIONS,
  priority: TICKET_PRIORITY_OPTIONS,
}

/* ============================ 状态 ============================ */

const range = ref<RangeKey>('30d')
const granularity = ref<Granularity>('day')
const dimension = ref<Dimension>('status')

/** 整页首屏骨架屏；后续切换范围只做区块内 loading，避免闪烁 */
const initialLoading = ref(true)
const refreshing = ref(false)

const overview = ref<AnalyticsOverviewVO | null>(null)
const overviewLoading = ref(false)
const overviewError = ref('')

const trendPoints = ref<TrendPointVO[]>([])
const trendLoading = ref(false)
const trendError = ref('')

const distributionItems = ref<DistributionItemVO[]>([])
const distributionLoading = ref(false)
const distributionError = ref('')

const slaMetrics = ref<SlaMetricsVO | null>(null)
const slaLoading = ref(false)
const slaError = ref('')

const aiMetrics = ref<AiMetricsVO | null>(null)
const aiLoading = ref(false)
const aiError = ref('')

/** 请求序号：快速切换筛选时丢弃过期响应，避免旧数据覆盖新数据 */
let overviewSeq = 0
let trendSeq = 0
let distributionSeq = 0
let slaSeq = 0
let aiSeq = 0

const rangeLabel = computed(() => RANGE_LABELS[range.value])

function formatNumber(value: number | null, unit: string, digits: number): string {
  if (value === null || Number.isNaN(value)) {
    return '—'
  }
  return `${value.toFixed(digits)}${unit}`
}

/* ============================ 指标卡 ============================ */

const overviewCards = computed<MetricItem[]>(() => {
  const data = overview.value
  if (!data) {
    return []
  }
  return [
    {
      key: 'totalTickets',
      label: '工单总数',
      value: String(data.totalTickets),
      hint: `${rangeLabel.value}内创建`,
      tone: 'brand',
    },
    {
      key: 'openTickets',
      label: '未关闭工单',
      value: String(data.openTickets),
      hint: '当前全部未关闭',
      tone: data.openTickets > 0 ? 'warning' : 'default',
    },
    {
      key: 'avgFirstResponseMinutes',
      label: '平均首响',
      value: formatNumber(data.avgFirstResponseMinutes, ' 分钟', 1),
      hint: '首次响应耗时',
      tone: 'default',
    },
    {
      key: 'avgResolveHours',
      label: '平均解决',
      value: formatNumber(data.avgResolveHours, ' 小时', 1),
      hint: '创建到关闭',
      tone: 'default',
    },
    {
      key: 'slaRate',
      label: 'SLA 达成率',
      value: formatPercent(data.slaRate),
      hint: '按期关闭 / 已关闭',
      tone: 'brand',
    },
    {
      key: 'slaBreachedCount',
      label: 'SLA 超时数',
      value: String(data.slaBreachedCount),
      hint: '关闭时已超时',
      tone: data.slaBreachedCount > 0 ? 'danger' : 'default',
    },
    {
      key: 'aiSuggestionCount',
      label: 'AI 建议数',
      value: String(data.aiSuggestionCount),
      hint: '分类 / 诊断建议',
      tone: 'default',
    },
    {
      key: 'aiAdoptionRate',
      label: 'AI 采纳率',
      value: formatPercent(data.aiAdoptionRate),
      hint: '采纳 / 全部建议',
      tone: 'brand',
    },
  ]
})

const slaCards = computed<MetricItem[]>(() => {
  const data = slaMetrics.value
  if (!data) {
    return []
  }
  return [
    {
      key: 'closedCount',
      label: '已关闭工单',
      value: String(data.closedCount),
      hint: `${rangeLabel.value}内关闭`,
      tone: 'default',
    },
    {
      key: 'breachedCount',
      label: '超时关闭',
      value: String(data.breachedCount),
      hint: '关闭时已超 SLA',
      tone: data.breachedCount > 0 ? 'danger' : 'default',
    },
    {
      key: 'slaRate',
      label: 'SLA 达成率',
      value: formatPercent(data.slaRate),
      hint: '按期关闭 / 已关闭',
      tone: 'brand',
    },
    {
      key: 'avgFirstResponseMinutes',
      label: '平均首响',
      value: formatNumber(data.avgFirstResponseMinutes, ' 分钟', 1),
      hint: '首次响应耗时',
      tone: 'default',
    },
    {
      key: 'avgResolveHours',
      label: '平均解决',
      value: formatNumber(data.avgResolveHours, ' 小时', 1),
      hint: '创建到关闭',
      tone: 'default',
    },
  ]
})

const aiCards = computed<MetricItem[]>(() => {
  const data = aiMetrics.value
  if (!data) {
    return []
  }
  return [
    {
      key: 'suggestionCount',
      label: 'AI 建议数',
      value: String(data.suggestionCount),
      hint: '分类 / 诊断建议',
      tone: 'default',
    },
    {
      key: 'adoptedCount',
      label: '已采纳建议',
      value: String(data.adoptedCount),
      hint: '人工确认采纳',
      tone: 'brand',
    },
    {
      key: 'adoptionRate',
      label: '采纳率',
      value: formatPercent(data.adoptionRate),
      hint: '采纳 / 建议',
      tone: 'brand',
    },
    {
      key: 'taskCount',
      label: 'AI 任务数',
      value: String(data.taskCount),
      hint: '异步分析任务',
      tone: 'default',
    },
    {
      key: 'taskSuccessRate',
      label: '任务成功率',
      value: formatPercent(data.taskSuccessRate),
      hint: '成功 / 任务',
      tone: 'default',
    },
    {
      key: 'runCount',
      label: '工作流运行数',
      value: String(data.runCount),
      hint: 'Agent 运行记录',
      tone: 'default',
    },
    {
      key: 'runSuccessRate',
      label: '运行成功率',
      value: formatPercent(data.runSuccessRate),
      hint: '成功 / 运行',
      tone: 'default',
    },
  ]
})

const hasTrendData = computed(() => trendPoints.value.length > 0)
const hasDistributionData = computed(() => distributionItems.value.length > 0)

/** SLA 环形图：比率或已关闭数为空时不绘制，改为空态文本 */
const slaChartReady = computed(() => {
  const data = slaMetrics.value
  if (!data) {
    return false
  }
  return data.slaRate !== null && data.closedCount > 0
})

/** AI 比例柱状图：比率为 null 的项不绘制，全为 null 时显示“暂无数据” */
const aiRateRows = computed<RateRow[]>(() => {
  const data = aiMetrics.value
  if (!data) {
    return []
  }
  const rows: RateRow[] = []
  if (data.adoptionRate !== null) {
    rows.push({ label: '建议采纳率', value: toPercentValue(data.adoptionRate) })
  }
  if (data.taskSuccessRate !== null) {
    rows.push({ label: '任务成功率', value: toPercentValue(data.taskSuccessRate) })
  }
  if (data.runSuccessRate !== null) {
    rows.push({ label: '运行成功率', value: toPercentValue(data.runSuccessRate) })
  }
  return rows
})

const aiChartReady = computed(() => aiRateRows.value.length > 0)

function toPercentValue(rate: number): number {
  return Math.round(rate * 1000) / 10
}

/* ============================ 图表实例 ============================ */

/**
 * 图表配色：优先读取 tokens.css 的 CSS 变量；
 * 后备值仅用于变量缺失的场景，色值与 tokens.css 保持一致。
 */
const COLOR_FALLBACK = {
  brand: '#246b59',
  blue: '#416b9a',
  amber: '#a66a19',
  red: '#b44d4d',
  muted: '#77808c',
  line: '#e7e9ec',
}

function tokenColor(name: string, fallback: string): string {
  if (typeof window === 'undefined') {
    return fallback
  }
  const value = getComputedStyle(document.documentElement).getPropertyValue(name).trim()
  return value || fallback
}

function chartPalette(): string[] {
  return [
    tokenColor('--brand', COLOR_FALLBACK.brand),
    tokenColor('--blue', COLOR_FALLBACK.blue),
    tokenColor('--amber', COLOR_FALLBACK.amber),
    tokenColor('--red', COLOR_FALLBACK.red),
    tokenColor('--muted', COLOR_FALLBACK.muted),
  ]
}

const trendRef = ref<HTMLDivElement | null>(null)
const distributionRef = ref<HTMLDivElement | null>(null)
const slaRef = ref<HTMLDivElement | null>(null)
const aiRef = ref<HTMLDivElement | null>(null)

const chartElements: Record<ChartKey, Ref<HTMLDivElement | null>> = {
  trend: trendRef,
  distribution: distributionRef,
  sla: slaRef,
  ai: aiRef,
}

const chartInstances = new Map<ChartKey, EChartsType>()
const chartObservers = new Map<ChartKey, ResizeObserver>()

function disposeChart(key: ChartKey): void {
  chartObservers.get(key)?.disconnect()
  chartObservers.delete(key)
  chartInstances.get(key)?.dispose()
  chartInstances.delete(key)
}

/** 取容器并确保实例存在；容器不存在（空态）时销毁实例 */
function drawChart(key: ChartKey, option: EChartsCoreOption): void {
  const element = chartElements[key].value
  if (!element) {
    disposeChart(key)
    return
  }
  let chart = chartInstances.get(key)
  if (!chart) {
    chart = echarts.init(element)
    chartInstances.set(key, chart)
    // 容器尺寸变化（窗口缩放、栅格重排）时自适应
    const observer = new ResizeObserver(() => chart?.resize())
    observer.observe(element)
    chartObservers.set(key, observer)
  }
  chart.setOption(option, true)
  chart.resize()
}

function buildTrendOption(points: TrendPointVO[]): EChartsCoreOption {
  const muted = tokenColor('--muted', COLOR_FALLBACK.muted)
  const line = tokenColor('--line', COLOR_FALLBACK.line)
  return {
    color: [tokenColor('--brand', COLOR_FALLBACK.brand)],
    grid: { left: 12, right: 18, top: 26, bottom: 6, containLabel: true },
    tooltip: { trigger: 'axis', confine: true },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: points.map((point) => point.bucket),
      axisTick: { show: false },
      axisLine: { lineStyle: { color: line } },
      axisLabel: { color: muted, fontSize: 11, hideOverlap: true },
    },
    yAxis: {
      type: 'value',
      minInterval: 1,
      axisLine: { show: false },
      axisLabel: { color: muted, fontSize: 11 },
      splitLine: { lineStyle: { color: line, type: 'dashed' } },
    },
    series: [
      {
        name: '工单数',
        type: 'line',
        smooth: true,
        symbol: 'circle',
        symbolSize: 5,
        data: points.map((point) => point.total),
        lineStyle: { width: 2 },
        areaStyle: { opacity: 0.12 },
      },
    ],
  }
}

/** 展示文案：后端 label 已是中文时直接使用；仍是枚举原值时按本地字典兜底 */
function distributionLabel(item: DistributionItemVO): string {
  const text = typeof item.label === 'string' ? item.label.trim() : ''
  if (dimension.value !== 'department') {
    if (!text || text === item.key) {
      return labelOf(DIMENSION_DICTS[dimension.value], item.key)
    }
  }
  return text || item.key || '—'
}

function buildDistributionOption(items: DistributionItemVO[]): EChartsCoreOption {
  const muted = tokenColor('--muted', COLOR_FALLBACK.muted)
  const line = tokenColor('--line', COLOR_FALLBACK.line)
  const palette = chartPalette()
  const labels = items.map(distributionLabel)
  const rotate = labels.some((label) => label.length > 5) ? 26 : 0
  return {
    grid: { left: 12, right: 18, top: 26, bottom: 6, containLabel: true },
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' }, confine: true },
    xAxis: {
      type: 'category',
      data: labels,
      axisTick: { show: false },
      axisLine: { lineStyle: { color: line } },
      axisLabel: { color: muted, fontSize: 11, interval: 0, rotate },
    },
    yAxis: {
      type: 'value',
      minInterval: 1,
      axisLine: { show: false },
      axisLabel: { color: muted, fontSize: 11 },
      splitLine: { lineStyle: { color: line, type: 'dashed' } },
    },
    series: [
      {
        name: '工单数',
        type: 'bar',
        barMaxWidth: 38,
        itemStyle: { borderRadius: [4, 4, 0, 0] },
        data: items.map((item, index) => ({
          value: item.total,
          itemStyle: { color: palette[index % palette.length] },
        })),
      },
    ],
  }
}

function buildSlaOption(metrics: SlaMetricsVO): EChartsCoreOption {
  const muted = tokenColor('--muted', COLOR_FALLBACK.muted)
  const palette = chartPalette()
  const onTime = Math.max(metrics.closedCount - metrics.breachedCount, 0)
  return {
    tooltip: { trigger: 'item', formatter: '{b}：{c} 个（{d}%）', confine: true },
    legend: {
      bottom: 0,
      icon: 'circle',
      itemWidth: 8,
      itemHeight: 8,
      itemGap: 14,
      textStyle: { color: muted, fontSize: 11 },
    },
    series: [
      {
        type: 'pie',
        radius: ['58%', '80%'],
        center: ['50%', '44%'],
        avoidLabelOverlap: true,
        label: { show: false },
        labelLine: { show: false },
        itemStyle: { borderColor: 'transparent', borderWidth: 2 },
        data: [
          { name: '按期关闭', value: onTime, itemStyle: { color: palette[0] } },
          { name: '超时关闭', value: metrics.breachedCount, itemStyle: { color: palette[3] } },
        ],
      },
    ],
  }
}

function buildAiOption(rows: RateRow[]): EChartsCoreOption {
  const muted = tokenColor('--muted', COLOR_FALLBACK.muted)
  const line = tokenColor('--line', COLOR_FALLBACK.line)
  const palette = chartPalette()
  return {
    grid: { left: 12, right: 32, top: 16, bottom: 6, containLabel: true },
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' }, confine: true },
    xAxis: {
      type: 'value',
      min: 0,
      max: 100,
      axisLabel: { color: muted, fontSize: 11, formatter: '{value}%' },
      splitLine: { lineStyle: { color: line, type: 'dashed' } },
    },
    yAxis: {
      type: 'category',
      data: rows.map((row) => row.label),
      inverse: true,
      axisTick: { show: false },
      axisLine: { show: false },
      axisLabel: { color: muted, fontSize: 11 },
    },
    series: [
      {
        name: '比例',
        type: 'bar',
        barMaxWidth: 16,
        itemStyle: { borderRadius: [0, 4, 4, 0] },
        data: rows.map((row, index) => ({
          value: row.value,
          itemStyle: { color: palette[index % palette.length] },
        })),
      },
    ],
  }
}

/** 单个图表绘制入口：数据为空时销毁实例，避免残留已卸载容器的实例 */
function syncTrendChart(): void {
  if (hasTrendData.value) {
    drawChart('trend', buildTrendOption(trendPoints.value))
  } else {
    disposeChart('trend')
  }
}

function syncDistributionChart(): void {
  if (hasDistributionData.value) {
    drawChart('distribution', buildDistributionOption(distributionItems.value))
  } else {
    disposeChart('distribution')
  }
}

function syncSlaChart(): void {
  if (slaChartReady.value && slaMetrics.value) {
    drawChart('sla', buildSlaOption(slaMetrics.value))
  } else {
    disposeChart('sla')
  }
}

function syncAiChart(): void {
  if (aiChartReady.value) {
    drawChart('ai', buildAiOption(aiRateRows.value))
  } else {
    disposeChart('ai')
  }
}

function syncAllCharts(): void {
  syncTrendChart()
  syncDistributionChart()
  syncSlaChart()
  syncAiChart()
}

/* ============================ 数据加载 ============================ */

async function loadOverview(): Promise<void> {
  const seq = ++overviewSeq
  overviewLoading.value = true
  overviewError.value = ''
  try {
    const data = await fetchOverview(range.value)
    if (seq === overviewSeq) {
      overview.value = data
    }
  } catch (error) {
    if (seq === overviewSeq) {
      overview.value = null
      overviewError.value = errorMessageOf(error, '概览数据加载失败')
    }
  } finally {
    if (seq === overviewSeq) {
      overviewLoading.value = false
    }
  }
}

async function loadTrend(): Promise<void> {
  const seq = ++trendSeq
  trendLoading.value = true
  trendError.value = ''
  try {
    const data = await fetchTrend({ range: range.value, granularity: granularity.value })
    if (seq === trendSeq) {
      trendPoints.value = data
    }
  } catch (error) {
    if (seq === trendSeq) {
      trendPoints.value = []
      trendError.value = errorMessageOf(error, '趋势数据加载失败')
    }
  } finally {
    if (seq === trendSeq) {
      trendLoading.value = false
      await nextTick()
      syncTrendChart()
    }
  }
}

async function loadDistribution(): Promise<void> {
  const seq = ++distributionSeq
  distributionLoading.value = true
  distributionError.value = ''
  try {
    const data = await fetchDistribution({ dimension: dimension.value, range: range.value })
    if (seq === distributionSeq) {
      distributionItems.value = data
    }
  } catch (error) {
    if (seq === distributionSeq) {
      distributionItems.value = []
      distributionError.value = errorMessageOf(error, '分布数据加载失败')
    }
  } finally {
    if (seq === distributionSeq) {
      distributionLoading.value = false
      await nextTick()
      syncDistributionChart()
    }
  }
}

async function loadSla(): Promise<void> {
  const seq = ++slaSeq
  slaLoading.value = true
  slaError.value = ''
  try {
    const data = await fetchSla(range.value)
    if (seq === slaSeq) {
      slaMetrics.value = data
    }
  } catch (error) {
    if (seq === slaSeq) {
      slaMetrics.value = null
      slaError.value = errorMessageOf(error, 'SLA 数据加载失败')
    }
  } finally {
    if (seq === slaSeq) {
      slaLoading.value = false
      await nextTick()
      syncSlaChart()
    }
  }
}

async function loadAi(): Promise<void> {
  const seq = ++aiSeq
  aiLoading.value = true
  aiError.value = ''
  try {
    const data = await fetchAiMetrics(range.value)
    if (seq === aiSeq) {
      aiMetrics.value = data
    }
  } catch (error) {
    if (seq === aiSeq) {
      aiMetrics.value = null
      aiError.value = errorMessageOf(error, 'AI 指标加载失败')
    }
  } finally {
    if (seq === aiSeq) {
      aiLoading.value = false
      await nextTick()
      syncAiChart()
    }
  }
}

/** 各区块独立容错：单个接口失败不影响其它区块渲染 */
async function loadAll(isRefresh = false): Promise<void> {
  if (isRefresh) {
    refreshing.value = true
  }
  await Promise.allSettled([
    loadOverview(),
    loadTrend(),
    loadDistribution(),
    loadSla(),
    loadAi(),
  ])
  initialLoading.value = false
  refreshing.value = false
  // 首屏骨架屏在此刻才替换为真实面板，容器挂载后需要再绘制一次
  await nextTick()
  syncAllCharts()
}

/* ============================ 导出 ============================ */

const auth = useAuthStore()
const canExport = computed(() => auth.has(PERMISSIONS.analyticsExport))
const exporting = ref(false)

/** 导出当前统计区间的聚合指标 CSV，需要 analytics:export 权限 */
async function handleExport() {
  if (exporting.value) {
    return
  }
  exporting.value = true
  try {
    const file = await exportAnalytics(range.value)
    saveBlob(file.blob, file.fileName)
    ElMessage.success('导出成功')
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '导出失败，请稍后重试'))
  } finally {
    exporting.value = false
  }
}

watch(range, () => {
  void loadAll()
})

watch(granularity, () => {
  void loadTrend()
})

watch(dimension, () => {
  void loadDistribution()
})

onMounted(() => {
  void loadAll()
})

onBeforeUnmount(() => {
  for (const key of chartInstances.keys()) {
    disposeChart(key)
  }
})
</script>

<template>
  <PageHeader
    eyebrow="SERVICE ANALYTICS"
    title="服务分析"
    sub="基于真实工单与 AI 数据统计，无数据时显示空状态。"
  >
    <template #actions>
      <el-radio-group v-model="range" :disabled="initialLoading">
        <el-radio-button v-for="option in RANGE_OPTIONS" :key="option.value" :value="option.value">
          {{ option.label }}
        </el-radio-button>
      </el-radio-group>
      <el-button :loading="refreshing" :disabled="initialLoading" @click="loadAll(true)">
        <el-icon><Refresh /></el-icon>
        刷新
      </el-button>
      <el-button
        v-if="canExport"
        type="primary"
        :loading="exporting"
        :disabled="initialLoading"
        @click="handleExport"
      >
        <el-icon><Download /></el-icon>
        导出 CSV
      </el-button>
    </template>
  </PageHeader>

  <template v-if="initialLoading">
    <div class="skeleton-grid">
      <div v-for="index in 8" :key="index" class="skeleton-card">
        <el-skeleton :rows="2" animated />
      </div>
    </div>
    <section v-for="index in 3" :key="index" class="panel skeleton-panel">
      <el-skeleton :rows="4" animated />
    </section>
  </template>

  <template v-else>
    <section class="panel">
      <header class="panel-head">
        <h3>概览指标</h3>
        <span class="panel-note">{{ rangeLabel }}</span>
      </header>
      <div v-loading="overviewLoading" class="panel-body">
        <div v-if="overviewError" class="block-error">
          <span>{{ overviewError }}</span>
          <el-button size="small" @click="loadOverview">重试</el-button>
        </div>
        <div v-else class="metric-grid">
          <MetricCard
            v-for="item in overviewCards"
            :key="item.key"
            :label="item.label"
            :value="item.value"
            :hint="item.hint"
            :tone="item.tone"
          />
        </div>
      </div>
    </section>

    <div class="chart-row">
      <section class="panel">
        <header class="panel-head">
          <h3>工单趋势</h3>
          <el-radio-group v-model="granularity" size="small">
            <el-radio-button value="day">按天</el-radio-button>
            <el-radio-button value="week">按周</el-radio-button>
          </el-radio-group>
        </header>
        <div v-loading="trendLoading" class="panel-body">
          <div v-if="trendError" class="block-error">
            <span>{{ trendError }}</span>
            <el-button size="small" @click="loadTrend">重试</el-button>
          </div>
          <div v-else-if="hasTrendData" ref="trendRef" class="chart chart-trend"></div>
          <el-empty v-else description="暂无趋势数据" :image-size="70" />
        </div>
      </section>

      <section class="panel">
        <header class="panel-head">
          <h3>工单分布</h3>
          <el-radio-group v-model="dimension" size="small">
            <el-radio-button
              v-for="option in DIMENSION_OPTIONS"
              :key="option.value"
              :value="option.value"
            >
              {{ option.label }}
            </el-radio-button>
          </el-radio-group>
        </header>
        <div v-loading="distributionLoading" class="panel-body">
          <div v-if="distributionError" class="block-error">
            <span>{{ distributionError }}</span>
            <el-button size="small" @click="loadDistribution">重试</el-button>
          </div>
          <div
            v-else-if="hasDistributionData"
            ref="distributionRef"
            class="chart chart-distribution"
          ></div>
          <el-empty v-else description="暂无分布数据" :image-size="70" />
        </div>
      </section>
    </div>

    <section class="panel">
      <header class="panel-head">
        <h3>SLA 达成</h3>
        <span class="panel-note">{{ rangeLabel }}</span>
      </header>
      <div v-loading="slaLoading" class="panel-body">
        <div v-if="slaError" class="block-error">
          <span>{{ slaError }}</span>
          <el-button size="small" @click="loadSla">重试</el-button>
        </div>
        <div v-else class="split">
          <div class="metric-grid metric-grid-compact">
            <MetricCard
              v-for="item in slaCards"
              :key="item.key"
              :label="item.label"
              :value="item.value"
              :hint="item.hint"
              :tone="item.tone"
            />
          </div>
          <div class="chart-box">
            <div v-if="slaChartReady" ref="slaRef" class="chart chart-ring"></div>
            <p v-else class="empty-text">暂无 SLA 数据</p>
          </div>
        </div>
      </div>
    </section>

    <section class="panel">
      <header class="panel-head">
        <h3>AI 与 Agent 指标</h3>
        <span class="panel-note">{{ rangeLabel }}</span>
      </header>
      <div v-loading="aiLoading" class="panel-body">
        <div v-if="aiError" class="block-error">
          <span>{{ aiError }}</span>
          <el-button size="small" @click="loadAi">重试</el-button>
        </div>
        <div v-else class="split">
          <div class="metric-grid metric-grid-compact">
            <MetricCard
              v-for="item in aiCards"
              :key="item.key"
              :label="item.label"
              :value="item.value"
              :hint="item.hint"
              :tone="item.tone"
            />
          </div>
          <div class="chart-box">
            <div v-if="aiChartReady" ref="aiRef" class="chart chart-ai"></div>
            <p v-else class="empty-text">暂无数据</p>
          </div>
        </div>
      </div>
    </section>
  </template>
</template>

<style scoped>
.panel {
  margin-bottom: 20px;
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: var(--radius);
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 14px 17px;
  border-bottom: 1px solid var(--line);
}

.panel-head h3 {
  font-size: 12px;
  font-weight: 650;
}

.panel-note {
  color: var(--muted);
  font-size: 11px;
}

.panel-body {
  padding: 16px 17px;
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(170px, 1fr));
  gap: 12px;
}

.metric-grid-compact {
  grid-template-columns: repeat(auto-fit, minmax(140px, 1fr));
}

.chart-row {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(360px, 1fr));
  gap: 16px;
  margin-bottom: 20px;
}

.chart-row .panel {
  margin-bottom: 0;
}

.chart {
  width: 100%;
}

.chart-trend,
.chart-distribution {
  height: 264px;
}

.chart-ring,
.chart-ai {
  height: 200px;
}

.chart-box {
  display: flex;
  align-items: center;
  justify-content: center;
  min-width: 0;
  min-height: 200px;
}

.split {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 250px;
  gap: 16px;
  align-items: center;
}

.empty-text {
  color: var(--muted);
  font-size: 12px;
}

.block-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  min-height: 60px;
  color: var(--danger);
  font-size: 12px;
}

.skeleton-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(170px, 1fr));
  gap: 12px;
  margin-bottom: 20px;
}

.skeleton-card {
  padding: 16px 18px;
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: var(--radius);
}

.skeleton-panel {
  padding: 18px;
}

@media (max-width: 900px) {
  .split {
    grid-template-columns: minmax(0, 1fr);
  }

  .panel-head {
    flex-wrap: wrap;
  }
}
</style>
