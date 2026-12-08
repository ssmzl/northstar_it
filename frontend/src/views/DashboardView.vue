<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Plus, Refresh } from '@element-plus/icons-vue'

import EnumTag from '@/components/common/EnumTag.vue'
import MetricCard from '@/components/common/MetricCard.vue'
import PageHeader from '@/components/common/PageHeader.vue'
import { fetchDashboardSummary } from '@/api/dashboard'
import type { DashboardSummaryVO, TicketListItemVO } from '@/api/types'
import { PERMISSIONS } from '@/constants/enums'
import { useAuthStore } from '@/stores/auth'
import { formatDateTime, formatPercent } from '@/utils/format'

interface MetricItem {
  key: string
  label: string
  value: number
  hint: string
  tone: 'default' | 'brand' | 'warning' | 'danger'
  to: string
}

/** 接口返回的原始指标：null 表示无权限或未计算，过滤后再渲染 */
type MetricCandidate = Omit<MetricItem, 'value'> & { value: number | null }

const router = useRouter()
const auth = useAuthStore()

/** 首次加载与刷新分开：刷新不清空内容，避免页面闪烁 */
const loading = ref(true)
const refreshing = ref(false)
const errorMessage = ref('')
const summary = ref<DashboardSummaryVO | null>(null)

const canCreateTicket = computed(() => auth.has(PERMISSIONS.ticketCreate))
const canViewAnalytics = computed(() => auth.has(PERMISSIONS.analyticsView))

const subText = computed(() => {
  const roleText = auth.roleNames.join(' / ') || '未分配角色'
  const departmentText = auth.user?.department?.name ?? '未分配部门'
  return `欢迎回来，${auth.displayName} · ${roleText} · ${departmentText}`
})

const recentTickets = computed<TicketListItemVO[]>(() => summary.value?.recentTickets ?? [])
const globalOverview = computed(() => summary.value?.global ?? null)

/** 指标接口按权限返回 null，前端不推断权限，也不把 null 显示成 0 */
const metrics = computed<MetricItem[]>(() => {
  const data = summary.value
  if (!data) {
    return []
  }
  const currentUserId = auth.user?.id
  const candidates: MetricCandidate[] = [
    {
      key: 'myOpenTickets',
      label: '我的未关闭工单',
      value: data.myOpenTickets,
      hint: '我提交且尚未关闭',
      tone: 'brand',
      to: '/tickets',
    },
    {
      key: 'myPendingConfirm',
      label: '待确认',
      value: data.myPendingConfirm,
      hint: '等待我确认解决',
      tone: 'warning',
      to: '/tickets?status=PENDING_CONFIRM',
    },
    {
      key: 'poolTickets',
      label: '待分派池',
      value: data.poolTickets,
      hint: '尚未分派的工单',
      tone: 'warning',
      to: '/tickets?status=PENDING_ASSIGN',
    },
    {
      key: 'assignedToMe',
      label: '分配给我',
      value: data.assignedToMe,
      hint: '当前由我处理',
      tone: 'default',
      to: currentUserId ? `/tickets?assigneeId=${currentUserId}` : '/tickets',
    },
    {
      key: 'slaAtRisk',
      label: 'SLA 临期 / 超时',
      value: data.slaAtRisk,
      hint: '未关闭且临期或已超时',
      tone: 'danger',
      // ATTENTION 与后端 slaAtRisk 使用同一套条件，点进去的条数与卡片数字一致
      to: '/tickets?slaStatus=ATTENTION',
    },
  ]
  return candidates.filter((item): item is MetricItem => item.value !== null)
})

/** 全局指标：比率与均值可能为 null，统一显示 '—' */
const globalItems = computed(() => {
  const data = globalOverview.value
  if (!data) {
    return []
  }
  return [
    { key: 'totalTickets', label: '工单总数', value: String(data.totalTickets) },
    { key: 'openTickets', label: '未关闭', value: String(data.openTickets) },
    {
      key: 'avgFirstResponseMinutes',
      label: '平均首响',
      value: formatNumber(data.avgFirstResponseMinutes, ' 分钟', 0),
    },
    {
      key: 'avgResolveHours',
      label: '平均解决',
      value: formatNumber(data.avgResolveHours, ' 小时', 1),
    },
    { key: 'slaRate', label: 'SLA 达成率', value: formatPercent(data.slaRate) },
    { key: 'slaBreachedCount', label: 'SLA 超时数', value: String(data.slaBreachedCount) },
    { key: 'aiSuggestionCount', label: 'AI 建议数', value: String(data.aiSuggestionCount) },
    { key: 'aiAdoptionRate', label: 'AI 采纳率', value: formatPercent(data.aiAdoptionRate) },
  ]
})

function formatNumber(value: number | null, unit: string, digits: number): string {
  if (value === null || Number.isNaN(value)) {
    return '—'
  }
  return `${value.toFixed(digits)}${unit}`
}

async function loadSummary(isRefresh = false) {
  if (isRefresh) {
    refreshing.value = true
  } else {
    loading.value = true
  }
  errorMessage.value = ''
  try {
    summary.value = await fetchDashboardSummary()
  } catch (error) {
    errorMessage.value = error instanceof Error ? error.message : '工作台数据加载失败'
  } finally {
    loading.value = false
    refreshing.value = false
  }
}

function goCreateTicket() {
  void router.push({ path: '/tickets', query: { create: '1' } })
}

function goMetric(to: string) {
  void router.push(to)
}

function openTicket(row: TicketListItemVO) {
  void router.push(`/tickets/${row.id}`)
}

function goTickets() {
  void router.push('/tickets')
}

function goAnalytics() {
  void router.push('/analytics')
}

onMounted(() => loadSummary())
</script>

<template>
  <PageHeader eyebrow="DASHBOARD" title="工作台" :sub="subText">
    <template #actions>
      <el-button :loading="refreshing" @click="loadSummary(true)">
        <el-icon><Refresh /></el-icon>
        刷新
      </el-button>
      <el-button v-if="canCreateTicket" type="primary" @click="goCreateTicket">
        <el-icon><Plus /></el-icon>
        创建工单
      </el-button>
    </template>
  </PageHeader>

  <el-alert
    v-if="errorMessage"
    class="dash-alert"
    :title="errorMessage"
    type="error"
    :closable="false"
    show-icon
  >
    <el-button
      size="small"
      class="retry-button"
      :loading="loading || refreshing"
      @click="loadSummary(Boolean(summary))"
    >
      重试
    </el-button>
  </el-alert>

  <el-skeleton v-if="loading && !summary" class="dash-skeleton" :rows="6" animated />

  <template v-else-if="summary">
    <section v-if="metrics.length > 0" class="metric-grid">
      <!-- MetricCard 的 click 是声明式 emit，监听器不会进入 attrs，故由外层容器承接点击 -->
      <div
        v-for="item in metrics"
        :key="item.key"
        class="metric-cell"
        role="button"
        tabindex="0"
        @click="goMetric(item.to)"
        @keydown.enter="goMetric(item.to)"
      >
        <MetricCard :label="item.label" :value="item.value" :hint="item.hint" :tone="item.tone" />
      </div>
    </section>

    <section class="panel">
      <header class="panel-head">
        <h3>最近工单</h3>
        <el-button link type="primary" @click="goTickets">查看全部 →</el-button>
      </header>
      <el-table :data="recentTickets" class="ticket-table" @row-click="openTicket">
        <el-table-column prop="ticketNo" label="工单号" width="160" />
        <el-table-column label="标题" min-width="240">
          <template #default="{ row }">
            <span class="ticket-title" :title="row.title">{{ row.title }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="130">
          <template #default="{ row }">
            <EnumTag kind="ticketStatus" :value="row.status" />
          </template>
        </el-table-column>
        <el-table-column label="优先级" width="100">
          <template #default="{ row }">
            <EnumTag kind="ticketPriority" :value="row.priority" />
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="180">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <template #empty>
          <el-empty description="暂无工单">
            <el-button v-if="canCreateTicket" type="primary" @click="goCreateTicket">
              创建工单
            </el-button>
          </el-empty>
        </template>
      </el-table>
    </section>

    <section v-if="globalOverview" class="panel">
      <header class="panel-head">
        <h3>全局概览</h3>
        <el-button v-if="canViewAnalytics" link type="primary" @click="goAnalytics">
          查看服务分析 →
        </el-button>
      </header>
      <div class="global-grid">
        <div v-for="item in globalItems" :key="item.key" class="global-item">
          <p class="global-label">{{ item.label }}</p>
          <p class="global-value">{{ item.value }}</p>
        </div>
      </div>
    </section>
  </template>
</template>

<style scoped>
.dash-alert {
  margin-bottom: 16px;
}

.retry-button {
  margin-top: 8px;
}

.dash-skeleton {
  padding: 18px;
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: var(--radius);
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 12px;
  margin-bottom: 20px;
}

.metric-cell {
  cursor: pointer;
  outline: none;
  transition: transform 0.16s ease;
}

.metric-cell:hover,
.metric-cell:focus-visible {
  transform: translateY(-1px);
}

.metric-cell:hover :deep(.metric-card),
.metric-cell:focus-visible :deep(.metric-card) {
  box-shadow: 0 6px 18px rgba(26, 34, 42, 0.08);
}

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

.ticket-table {
  border-radius: 0 0 var(--radius) var(--radius);
}

.ticket-title {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ticket-table :deep(.el-table__row) {
  cursor: pointer;
}

.global-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  gap: 1px;
  padding: 1px;
  background: var(--line);
  border-radius: 0 0 var(--radius) var(--radius);
}

.global-item {
  padding: 14px 17px;
  background: var(--panel);
}

.global-label {
  color: var(--muted);
  font-size: 11px;
  letter-spacing: 0.3px;
}

.global-value {
  margin-top: 5px;
  font-size: 18px;
  font-weight: 650;
  letter-spacing: -0.4px;
}

@media (max-width: 720px) {
  .panel-head {
    padding: 12px 14px;
  }
}
</style>
