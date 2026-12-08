<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CopyDocument, Refresh } from '@element-plus/icons-vue'

import JsonBlock from '@/components/common/JsonBlock.vue'
import PageHeader from '@/components/common/PageHeader.vue'
import { errorMessageOf } from '@/api/error'
import {
  fetchAuditLogs,
  fetchConfigs,
  fetchDeadLetters,
  ignoreDeadLetter,
  replayDeadLetter,
  updateConfigs,
} from '@/api/system'
import type {
  AuditLogVO,
  AuditQuery,
  ConfigItemPayload,
  ConfigVO,
  DeadLetterMessageVO,
  DeadLetterQuery,
} from '@/api/types'
import {
  CONFIG_VALUE_TYPE_OPTIONS,
  DEAD_LETTER_STATUS_OPTIONS,
  PERMISSIONS,
  labelOf,
} from '@/constants/enums'
import { useAuthStore } from '@/stores/auth'
import { formatDateTime } from '@/utils/format'

const PAGE_SIZE_OPTIONS = [10, 20, 50]
const DEFAULT_PAGE_SIZE = 20
/** 审计日志默认时间跨度：最近 7 天 */
const DEFAULT_RANGE_DAYS = 7
const TRACE_SHORT_LENGTH = 12

const auth = useAuthStore()

/* ============================ 权限（仅控制展示） ============================ */

const canConfig = computed(() => auth.has(PERMISSIONS.systemConfigManage))
const canAudit = computed(() => auth.has(PERMISSIONS.systemAuditRead))
const canMq = computed(() => auth.has(PERMISSIONS.systemMqManage))
/** tab 名为字符串，避免 el-tabs 的 update:modelValue 联合类型与字面量 ref 冲突 */
const activeTab = ref<string>(canConfig.value ? 'config' : canAudit.value ? 'audit' : 'mq')

/* ============================ 系统配置 ============================ */

const configList = ref<ConfigVO[]>([])
const configLoading = ref(false)
const configError = ref('')
/** 编辑副本：configKey → 字符串值，控件全部以字符串落库 */
const configDraft = ref<Record<string, string>>({})
/** 服务端值快照：用于变更比对与「放弃修改」 */
const configSnapshot = ref<Record<string, string>>({})
const savingConfigs = ref(false)

/** 统一 valueType 大小写；未知类型回退为文本输入 */
function configTypeOf(valueType: string | undefined): 'STRING' | 'NUMBER' | 'BOOLEAN' | 'JSON' {
  const normalized = (valueType ?? '').toUpperCase()
  if (normalized === 'NUMBER' || normalized === 'BOOLEAN' || normalized === 'JSON') {
    return normalized
  }
  return 'STRING'
}

function configTypeLabel(valueType: string): string {
  return labelOf(CONFIG_VALUE_TYPE_OPTIONS, valueType)
}

function numberValueOf(configKey: string): number | undefined {
  const raw = configDraft.value[configKey]
  if (raw === undefined || raw === '') {
    return undefined
  }
  const parsed = Number(raw)
  return Number.isNaN(parsed) ? undefined : parsed
}

function setNumberValue(configKey: string, value: number | undefined): void {
  configDraft.value[configKey] = value === undefined || value === null ? '' : String(value)
}

function setBooleanValue(configKey: string, value: string | number | boolean): void {
  configDraft.value[configKey] = value === true || value === 'true' ? 'true' : 'false'
}

const changedItems = computed<ConfigItemPayload[]>(() =>
  configList.value
    .filter(
      (item) =>
        (configDraft.value[item.configKey] ?? '') !== (configSnapshot.value[item.configKey] ?? ''),
    )
    .map((item) => ({
      configKey: item.configKey,
      configValue: configDraft.value[item.configKey] ?? '',
      valueType: item.valueType,
    })),
)

const hasUnsavedChanges = computed(() => changedItems.value.length > 0)

/** JSON 类型配置中无法解析的 key：保存前拦截 */
const invalidJsonKeys = computed(() =>
  configList.value
    .filter((item) => configTypeOf(item.valueType) === 'JSON')
    .map((item) => item.configKey)
    .filter((configKey) => {
      const text = (configDraft.value[configKey] ?? '').trim()
      if (!text) {
        return false
      }
      try {
        JSON.parse(text)
        return false
      } catch {
        return true
      }
    }),
)

async function loadConfigs() {
  configLoading.value = true
  configError.value = ''
  try {
    const list = await fetchConfigs()
    configList.value = list ?? []
    const nextDraft: Record<string, string> = {}
    configList.value.forEach((item) => {
      nextDraft[item.configKey] = item.configValue ?? ''
    })
    configDraft.value = nextDraft
    configSnapshot.value = { ...nextDraft }
  } catch (error) {
    configList.value = []
    configDraft.value = {}
    configSnapshot.value = {}
    configError.value = errorMessageOf(error, '系统配置加载失败，请稍后重试')
  } finally {
    configLoading.value = false
  }
}

function resetConfigs() {
  if (!hasUnsavedChanges.value) {
    return
  }
  configDraft.value = { ...configSnapshot.value }
  ElMessage.success('已放弃未保存的修改')
}

async function saveConfigs() {
  if (!canConfig.value || savingConfigs.value) {
    return
  }
  const items = changedItems.value
  if (items.length === 0) {
    ElMessage.info('没有需要保存的修改')
    return
  }
  if (invalidJsonKeys.value.length > 0) {
    ElMessage.warning(`以下配置的 JSON 格式不正确：${invalidJsonKeys.value.join('、')}`)
    return
  }
  try {
    await ElMessageBox.confirm(
      `将提交 ${items.length} 项配置修改，保存后立即生效，确定继续吗？`,
      '保存系统配置',
      { type: 'warning', confirmButtonText: '保存', cancelButtonText: '取消' },
    )
  } catch {
    // 用户取消确认框，保留编辑内容
    return
  }
  savingConfigs.value = true
  try {
    await updateConfigs(items)
    ElMessage.success('系统配置已保存')
    // 以服务端返回值为准重新加载，避免本地副本与后端不一致
    await loadConfigs()
  } catch (error) {
    // 失败时保留编辑内容，便于用户修正后重试
    ElMessage.error(errorMessageOf(error, '保存系统配置失败，请稍后重试'))
  } finally {
    savingConfigs.value = false
  }
}

/* ============================ 审计日志 ============================ */

function pad2(value: number): string {
  return String(value).padStart(2, '0')
}

/** 统一 'YYYY-MM-DD HH:mm:ss'，与后端 LocalDateTime 反序列化格式一致 */
function formatQueryTime(date: Date): string {
  const ymd = `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())}`
  const hms = `${pad2(date.getHours())}:${pad2(date.getMinutes())}:${pad2(date.getSeconds())}`
  return `${ymd} ${hms}`
}

/** 最近 N 天的时间范围 */
function recentRange(days: number): string[] {
  const to = new Date()
  const from = new Date(to.getTime() - days * 24 * 60 * 60 * 1000)
  return [formatQueryTime(from), formatQueryTime(to)]
}

const auditFilters = reactive<{
  action: string
  resourceType: string
  operatorId: number | undefined
  dateRange: string[] | null
}>({
  action: '',
  resourceType: '',
  operatorId: undefined,
  dateRange: recentRange(DEFAULT_RANGE_DAYS),
})

const auditLogs = ref<AuditLogVO[]>([])
const auditTotal = ref(0)
const auditPageNum = ref(1)
const auditPageSize = ref(DEFAULT_PAGE_SIZE)
const auditLoading = ref(false)
const auditError = ref('')
const auditLoaded = ref(false)

/** 资源类型建议：从当前已加载记录中去重取真实值，不做枚举硬编码 */
const resourceTypeSuggestions = computed(() =>
  Array.from(new Set(auditLogs.value.map((item) => item.resourceType).filter(Boolean))),
)

const auditFilterActive = computed(
  () =>
    Boolean(auditFilters.action.trim())
    || Boolean(auditFilters.resourceType)
    || typeof auditFilters.operatorId === 'number'
    || (auditFilters.dateRange?.length ?? 0) === 2,
)

const auditEmptyText = computed(() =>
  auditFilterActive.value ? '没有符合筛选条件的审计日志' : '暂无审计日志',
)

function buildAuditQuery(): AuditQuery {
  const query: AuditQuery = {
    pageNum: auditPageNum.value,
    pageSize: auditPageSize.value,
  }
  const action = auditFilters.action.trim()
  if (action) {
    query.action = action
  }
  if (auditFilters.resourceType) {
    query.resourceType = auditFilters.resourceType
  }
  if (typeof auditFilters.operatorId === 'number' && auditFilters.operatorId > 0) {
    query.operatorId = auditFilters.operatorId
  }
  if (auditFilters.dateRange && auditFilters.dateRange.length === 2) {
    query.from = auditFilters.dateRange[0]
    query.to = auditFilters.dateRange[1]
  }
  return query
}

/** 请求序号：筛选条件快速切换时丢弃过期响应 */
let auditLoadSeq = 0

async function loadAuditLogs() {
  if (!canAudit.value) {
    return
  }
  auditLoaded.value = true
  const seq = ++auditLoadSeq
  auditLoading.value = true
  auditError.value = ''
  try {
    const page = await fetchAuditLogs(buildAuditQuery())
    if (seq !== auditLoadSeq) {
      return
    }
    auditLogs.value = page.list ?? []
    auditTotal.value = page.total ?? 0
    auditPageNum.value = page.pageNum ?? auditPageNum.value
    auditPageSize.value = page.pageSize ?? auditPageSize.value
  } catch (error) {
    if (seq !== auditLoadSeq) {
      return
    }
    auditLogs.value = []
    auditTotal.value = 0
    auditError.value = errorMessageOf(error, '审计日志加载失败，请稍后重试')
  } finally {
    if (seq === auditLoadSeq) {
      auditLoading.value = false
    }
  }
}

function handleAuditSearch() {
  auditPageNum.value = 1
  void loadAuditLogs()
}

function handleAuditReset() {
  auditFilters.action = ''
  auditFilters.resourceType = ''
  auditFilters.operatorId = undefined
  auditFilters.dateRange = recentRange(DEFAULT_RANGE_DAYS)
  auditPageNum.value = 1
  void loadAuditLogs()
}

function applyRecentRange(days: number) {
  auditFilters.dateRange = recentRange(days)
  handleAuditSearch()
}

function handleAuditPageChange(next: number) {
  if (next === auditPageNum.value) {
    return
  }
  auditPageNum.value = next
  void loadAuditLogs()
}

function handleAuditSizeChange(size: number) {
  auditPageSize.value = size
  auditPageNum.value = 1
  void loadAuditLogs()
}

function shortTraceId(value: string): string {
  if (!value) {
    return '—'
  }
  return value.length <= TRACE_SHORT_LENGTH ? value : `${value.slice(0, TRACE_SHORT_LENGTH)}…`
}

/* ============================ 审计详情 ============================ */

const auditDetailVisible = ref(false)
const auditDetail = ref<AuditLogVO | null>(null)

function openAuditDetail(row: AuditLogVO) {
  auditDetail.value = row
  auditDetailVisible.value = true
}

/** detail 通常是 JSON 字符串：可解析时交给 JsonBlock，失败按原文展示 */
const detailView = computed<{ isJson: boolean; data: unknown; raw: string }>(() => {
  const raw = auditDetail.value?.detail ?? ''
  const text = raw.trim()
  if (!text) {
    return { isJson: false, data: null, raw: '' }
  }
  try {
    return { isJson: true, data: JSON.parse(text) as unknown, raw: text }
  } catch {
    return { isJson: false, data: null, raw }
  }
})

async function copyTraceId(value: string) {
  if (!value) {
    return
  }
  try {
    await navigator.clipboard.writeText(value)
    ElMessage.success('traceId 已复制')
  } catch {
    // 剪贴板不可用（非 HTTPS 或未授权）时静默失败，不打断用户操作
  }
}

/* ============================ 死信消息 ============================ */

const deadLetterFilters = reactive<{ status: string; keyword: string }>({
  status: '',
  keyword: '',
})

const deadLetters = ref<DeadLetterMessageVO[]>([])
const deadLetterTotal = ref(0)
const deadLetterPageNum = ref(1)
const deadLetterPageSize = ref(DEFAULT_PAGE_SIZE)
const deadLetterLoading = ref(false)
const deadLetterError = ref('')
const deadLetterLoaded = ref(false)
/** 正在重放 / 忽略的消息 ID：用于按钮 loading 与防重复点击 */
const deadLetterBusyId = ref<number | null>(null)

const deadLetterFilterActive = computed(
  () => Boolean(deadLetterFilters.status) || Boolean(deadLetterFilters.keyword.trim()),
)

const deadLetterEmptyText = computed(() =>
  deadLetterFilterActive.value ? '没有符合筛选条件的死信消息' : '暂无死信消息',
)

function buildDeadLetterQuery(): DeadLetterQuery {
  const query: DeadLetterQuery = {
    pageNum: deadLetterPageNum.value,
    pageSize: deadLetterPageSize.value,
  }
  if (deadLetterFilters.status) {
    query.status = deadLetterFilters.status
  }
  const keyword = deadLetterFilters.keyword.trim()
  if (keyword) {
    query.keyword = keyword
  }
  return query
}

let deadLetterLoadSeq = 0

async function loadDeadLetters() {
  if (!canMq.value) {
    return
  }
  deadLetterLoaded.value = true
  const seq = ++deadLetterLoadSeq
  deadLetterLoading.value = true
  deadLetterError.value = ''
  try {
    const page = await fetchDeadLetters(buildDeadLetterQuery())
    if (seq !== deadLetterLoadSeq) {
      return
    }
    deadLetters.value = page.list ?? []
    deadLetterTotal.value = page.total ?? 0
    deadLetterPageNum.value = page.pageNum ?? deadLetterPageNum.value
    deadLetterPageSize.value = page.pageSize ?? deadLetterPageSize.value
  } catch (error) {
    if (seq !== deadLetterLoadSeq) {
      return
    }
    deadLetters.value = []
    deadLetterTotal.value = 0
    deadLetterError.value = errorMessageOf(error, '死信消息加载失败，请稍后重试')
  } finally {
    if (seq === deadLetterLoadSeq) {
      deadLetterLoading.value = false
    }
  }
}

function handleDeadLetterSearch() {
  deadLetterPageNum.value = 1
  void loadDeadLetters()
}

function handleDeadLetterReset() {
  deadLetterFilters.status = ''
  deadLetterFilters.keyword = ''
  deadLetterPageNum.value = 1
  void loadDeadLetters()
}

function handleDeadLetterPageChange(next: number) {
  if (next === deadLetterPageNum.value) {
    return
  }
  deadLetterPageNum.value = next
  void loadDeadLetters()
}

function handleDeadLetterSizeChange(size: number) {
  deadLetterPageSize.value = size
  deadLetterPageNum.value = 1
  void loadDeadLetters()
}

function deadLetterStatusLabel(status: string): string {
  return labelOf(DEAD_LETTER_STATUS_OPTIONS, status)
}

/** el-table 插槽行类型较宽松，这里显式收窄为业务类型 */
function asDeadLetter(row: unknown): DeadLetterMessageVO {
  return row as DeadLetterMessageVO
}

function deadLetterStatusTagType(status: string): 'primary' | 'success' | 'info' | 'warning' | 'danger' {
  const matched = DEAD_LETTER_STATUS_OPTIONS.find((item) => item.value === status)
  return matched?.tagType ?? 'info'
}

/** 重放会重新投递到业务交换机，必须二次确认 */
async function handleReplay(row: DeadLetterMessageVO) {
  if (deadLetterBusyId.value !== null) {
    return
  }
  try {
    await ElMessageBox.confirm(
      `将按原始路由键 ${row.routingKey || '（缺失）'} 重新投递该消息，确认重放吗？`,
      '重放死信消息',
      { type: 'warning', confirmButtonText: '重放', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  deadLetterBusyId.value = row.id
  try {
    await replayDeadLetter(row.id)
    ElMessage.success('已提交重放')
    // 重放成功后状态变为已重放，需刷新当前列表
    await loadDeadLetters()
    syncDeadLetterDetail(row.id)
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '重放失败，请稍后重试'))
    await loadDeadLetters()
    syncDeadLetterDetail(row.id)
  } finally {
    deadLetterBusyId.value = null
  }
}

async function handleIgnore(row: DeadLetterMessageVO) {
  if (deadLetterBusyId.value !== null) {
    return
  }
  try {
    await ElMessageBox.confirm('忽略后该消息不会再被重放，但仍保留记录，确认忽略吗？', '忽略死信消息', {
      type: 'warning',
      confirmButtonText: '忽略',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  deadLetterBusyId.value = row.id
  try {
    await ignoreDeadLetter(row.id)
    ElMessage.success('已忽略该消息')
    await loadDeadLetters()
    syncDeadLetterDetail(row.id)
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '操作失败，请稍后重试'))
  } finally {
    deadLetterBusyId.value = null
  }
}

/** 列表刷新后同步抽屉里的同一条记录，避免详情停留在旧状态 */
function syncDeadLetterDetail(id: number) {
  if (deadLetterDetail.value?.id !== id) {
    return
  }
  const latest = deadLetters.value.find((item) => item.id === id)
  if (latest) {
    deadLetterDetail.value = latest
  }
}

/* ============================ 死信详情 ============================ */

const deadLetterDetailVisible = ref(false)
const deadLetterDetail = ref<DeadLetterMessageVO | null>(null)

function openDeadLetterDetail(row: DeadLetterMessageVO) {
  deadLetterDetail.value = row
  deadLetterDetailVisible.value = true
}

/** payload 正常为 JSON；解析失败时按原文展示，避免页面直接报错 */
const payloadView = computed<{ isJson: boolean; data: unknown; raw: string }>(() => {
  const raw = deadLetterDetail.value?.payload ?? ''
  const text = raw.trim()
  if (!text) {
    return { isJson: false, data: null, raw: '' }
  }
  try {
    return { isJson: true, data: JSON.parse(text) as unknown, raw: text }
  } catch {
    return { isJson: false, data: null, raw }
  }
})

/* ============================ 刷新与生命周期 ============================ */

const refreshing = ref(false)

async function refreshActive() {
  if (refreshing.value) {
    return
  }
  if (activeTab.value === 'config') {
    if (!canConfig.value) {
      ElMessage.warning('无系统配置管理权限')
      return
    }
    if (hasUnsavedChanges.value) {
      ElMessage.warning('存在未保存的修改，请先保存或放弃修改后再刷新')
      return
    }
  }
  refreshing.value = true
  try {
    if (activeTab.value === 'config') {
      await loadConfigs()
    } else if (activeTab.value === 'audit') {
      await loadAuditLogs()
    } else {
      await loadDeadLetters()
    }
  } finally {
    refreshing.value = false
  }
}

watch(activeTab, (tab) => {
  if (tab === 'audit' && canAudit.value && !auditLoaded.value) {
    void loadAuditLogs()
  }
  if (tab === 'mq' && canMq.value && !deadLetterLoaded.value) {
    void loadDeadLetters()
  }
})

onBeforeRouteLeave(async () => {
  if (!hasUnsavedChanges.value) {
    return true
  }
  try {
    await ElMessageBox.confirm(
      '系统配置存在未保存的修改，离开后修改将丢失，确定离开吗？',
      '离开确认',
      { type: 'warning', confirmButtonText: '离开', cancelButtonText: '留在本页' },
    )
    return true
  } catch {
    return false
  }
})

onMounted(() => {
  if (canConfig.value) {
    void loadConfigs()
  } else if (canAudit.value) {
    void loadAuditLogs()
  } else if (canMq.value) {
    void loadDeadLetters()
  }
})
</script>

<template>
  <PageHeader
    eyebrow="SYSTEM SETTINGS"
    title="系统设置"
    sub="维护系统运行参数并查看关键操作审计记录。"
  >
    <template #actions>
      <el-button :loading="refreshing" @click="refreshActive">
        <el-icon><Refresh /></el-icon>
        刷新
      </el-button>
      <template v-if="activeTab === 'config' && canConfig">
        <el-button :disabled="!hasUnsavedChanges" @click="resetConfigs">放弃修改</el-button>
        <el-button
          type="primary"
          :loading="savingConfigs"
          :disabled="!hasUnsavedChanges"
          :title="hasUnsavedChanges ? '保存修改' : '没有需要保存的修改'"
          @click="saveConfigs"
        >
          保存修改
        </el-button>
      </template>
    </template>
  </PageHeader>

  <el-alert
    v-if="!canConfig && !canAudit && !canMq"
    title="当前账号没有系统设置的访问权限"
    type="warning"
    :closable="false"
    show-icon
  />

  <section v-else class="panel">
    <el-tabs v-model="activeTab" class="settings-tabs">
      <el-tab-pane label="系统配置" name="config">
        <div class="tab-body">
          <el-alert
            v-if="!canConfig"
            title="当前账号没有系统配置管理权限（system:config:manage），无法查看或修改系统配置。"
            type="warning"
            :closable="false"
            show-icon
          />

          <template v-else>
            <div class="tab-toolbar">
              <span class="muted-text">共 {{ configList.length }} 项配置</span>
              <span :class="hasUnsavedChanges ? 'status-dirty' : 'muted-text'">
                {{
                  hasUnsavedChanges
                    ? `${changedItems.length} 项修改待保存`
                    : '没有需要保存的修改'
                }}
              </span>
            </div>

            <div v-if="configError" class="list-error">
              <el-alert :title="configError" type="error" :closable="false" show-icon />
              <el-button class="list-error-retry" @click="loadConfigs">重试</el-button>
            </div>

            <el-table
              v-loading="configLoading"
              :data="configList"
              row-key="configKey"
              class="config-table"
            >
              <el-table-column label="配置项" min-width="230">
                <template #default="{ row }">
                  <span class="mono break-all">{{ row.configKey }}</span>
                </template>
              </el-table-column>
              <el-table-column label="描述" min-width="200">
                <template #default="{ row }">
                  <span class="cell-desc">{{ row.description || '—' }}</span>
                </template>
              </el-table-column>
              <el-table-column label="值" min-width="320">
                <template #default="{ row }">
                  <div class="value-cell">
                    <el-switch
                      v-if="configTypeOf(row.valueType) === 'BOOLEAN'"
                      :model-value="configDraft[row.configKey] === 'true'"
                      active-text="true"
                      inactive-text="false"
                      inline-prompt
                      @update:model-value="(value) => setBooleanValue(row.configKey, value)"
                    />
                    <el-input-number
                      v-else-if="configTypeOf(row.valueType) === 'NUMBER'"
                      :model-value="numberValueOf(row.configKey)"
                      class="w-180"
                      :controls="false"
                      placeholder="请输入数字"
                      @update:model-value="(value) => setNumberValue(row.configKey, value)"
                    />
                    <el-input
                      v-else-if="configTypeOf(row.valueType) === 'JSON'"
                      v-model="configDraft[row.configKey]"
                      type="textarea"
                      :rows="3"
                      class="json-input"
                      placeholder='请输入合法 JSON，例如 {"enabled":true}'
                    />
                    <el-input
                      v-else
                      v-model="configDraft[row.configKey]"
                      placeholder="请输入配置值"
                    />
                    <p
                      v-if="
                        configTypeOf(row.valueType) === 'JSON'
                          && invalidJsonKeys.includes(row.configKey)
                      "
                      class="field-error"
                    >
                      JSON 格式不正确，需为可解析的 JSON
                    </p>
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="类型" width="110">
                <template #default="{ row }">
                  <el-tag size="small" type="info" disable-transitions>
                    {{ configTypeLabel(row.valueType) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="更新时间" width="168">
                <template #default="{ row }">{{ formatDateTime(row.updatedAt) }}</template>
              </el-table-column>

              <template #empty>
                <el-empty description="暂无系统配置" :image-size="72" />
              </template>
            </el-table>

            <p class="table-tip">
              值的编辑结果以字符串提交；BOOLEAN 保存为 'true' / 'false'，JSON 必须可被解析。
            </p>
          </template>
        </div>
      </el-tab-pane>

      <el-tab-pane v-if="canAudit" label="审计日志" name="audit">
        <div class="tab-body">
          <el-form class="filter-form" :inline="true" @submit.prevent>
            <el-form-item label="动作">
              <el-input
                v-model="auditFilters.action"
                class="w-180"
                placeholder="如 CREATE / UPDATE / LOGIN"
                clearable
              />
            </el-form-item>
            <el-form-item label="资源类型">
              <el-select
                v-model="auditFilters.resourceType"
                class="w-180"
                placeholder="全部资源"
                clearable
                filterable
                allow-create
                default-first-option
              >
                <el-option
                  v-for="item in resourceTypeSuggestions"
                  :key="item"
                  :label="item"
                  :value="item"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="操作人 ID">
              <el-input-number
                v-model="auditFilters.operatorId"
                class="w-140"
                :min="1"
                :precision="0"
                :controls="false"
                placeholder="可留空"
              />
            </el-form-item>
            <el-form-item label="时间范围">
              <el-date-picker
                v-model="auditFilters.dateRange"
                type="datetimerange"
                value-format="YYYY-MM-DD HH:mm:ss"
                range-separator="至"
                start-placeholder="开始时间"
                end-placeholder="结束时间"
                class="w-380"
              />
            </el-form-item>
            <el-form-item class="filter-actions">
              <el-button type="primary" @click="handleAuditSearch">查询</el-button>
              <el-button @click="handleAuditReset">重置</el-button>
              <el-button link type="primary" @click="applyRecentRange(7)">最近 7 天</el-button>
              <el-button link type="primary" @click="applyRecentRange(30)">最近 30 天</el-button>
            </el-form-item>
          </el-form>

          <div v-if="auditError" class="list-error">
            <el-alert :title="auditError" type="error" :closable="false" show-icon />
            <el-button class="list-error-retry" @click="loadAuditLogs">重试</el-button>
          </div>

          <el-table
            v-loading="auditLoading"
            :data="auditLogs"
            row-key="id"
            class="audit-table"
            @row-click="openAuditDetail"
          >
            <el-table-column label="时间" width="168">
              <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column label="操作人" width="150">
              <template #default="{ row }">
                <span class="operator-cell">
                  <span class="cell-name" :title="row.operatorName || ''">
                    {{ row.operatorName || '—' }}
                  </span>
                  <span class="muted-text">#{{ row.operatorId }}</span>
                </span>
              </template>
            </el-table-column>
            <el-table-column label="动作" width="120">
              <template #default="{ row }">
                <span class="mono">{{ row.action || '—' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="资源类型" width="120">
              <template #default="{ row }">
                <span class="muted-text">{{ row.resourceType || '—' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="资源 ID" width="120">
              <template #default="{ row }">
                <span class="mono break-all">{{ row.resourceId || '—' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="请求" min-width="230">
              <template #default="{ row }">
                <span
                  class="request-cell"
                  :title="`${row.httpMethod || ''} ${row.requestPath || ''}`"
                >
                  <el-tag v-if="row.httpMethod" size="small" type="info" disable-transitions>
                    {{ row.httpMethod }}
                  </el-tag>
                  <span class="mono cell-ellipsis">{{ row.requestPath || '—' }}</span>
                </span>
              </template>
            </el-table-column>
            <el-table-column label="结果" width="86">
              <template #default="{ row }">
                <el-tag
                  :type="row.success === 1 ? 'success' : 'danger'"
                  size="small"
                  disable-transitions
                >
                  {{ row.success === 1 ? '成功' : '失败' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="IP" width="132">
              <template #default="{ row }">
                <span class="mono muted-text">{{ row.ip || '—' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="traceId" width="150">
              <template #default="{ row }">
                <span class="mono muted-text" :title="row.traceId || ''">
                  {{ shortTraceId(row.traceId) }}
                </span>
              </template>
            </el-table-column>

            <template #empty>
              <el-empty :description="auditEmptyText" :image-size="72" />
            </template>
          </el-table>

          <div v-if="auditTotal > 0" class="pager">
            <el-pagination
              :current-page="auditPageNum"
              :page-size="auditPageSize"
              :page-sizes="PAGE_SIZE_OPTIONS"
              :total="auditTotal"
              background
              layout="total, sizes, prev, pager, next, jumper"
              @current-change="handleAuditPageChange"
              @size-change="handleAuditSizeChange"
            />
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane v-if="canMq" label="MQ 死信" name="mq">
        <div class="tab-body">
          <el-form class="filter-form" :inline="true" @submit.prevent>
            <el-form-item label="状态">
              <el-select
                v-model="deadLetterFilters.status"
                class="w-180"
                placeholder="全部状态"
                clearable
              >
                <el-option
                  v-for="item in DEAD_LETTER_STATUS_OPTIONS"
                  :key="item.value"
                  :label="item.label"
                  :value="item.value"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="关键字">
              <el-input
                v-model="deadLetterFilters.keyword"
                class="w-220"
                placeholder="messageId / 事件类型 / 路由键"
                clearable
                @keyup.enter="handleDeadLetterSearch"
              />
            </el-form-item>
            <el-form-item class="filter-actions">
              <el-button type="primary" @click="handleDeadLetterSearch">查询</el-button>
              <el-button @click="handleDeadLetterReset">重置</el-button>
            </el-form-item>
          </el-form>

          <p class="table-tip">
            消费失败重试 3 次后进入死信队列并在此留存。重放会按原始路由键重新投递，消费端仍然是幂等的。
          </p>

          <div v-if="deadLetterError" class="list-error">
            <el-alert :title="deadLetterError" type="error" :closable="false" show-icon />
            <el-button class="list-error-retry" @click="loadDeadLetters">重试</el-button>
          </div>

          <el-table
            v-loading="deadLetterLoading"
            :data="deadLetters"
            row-key="id"
            class="dead-letter-table"
            @row-click="openDeadLetterDetail"
          >
            <el-table-column label="进入时间" width="168">
              <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
            </el-table-column>
            <el-table-column label="事件类型" min-width="170">
              <template #default="{ row }">
                <span class="mono">{{ row.eventType || '—' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="路由键" min-width="160">
              <template #default="{ row }">
                <span class="mono">{{ row.routingKey || '—' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="messageId" width="150">
              <template #default="{ row }">
                <span class="mono muted-text" :title="row.messageId || ''">
                  {{ shortTraceId(row.messageId || '') }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="失败原因" min-width="220">
              <template #default="{ row }">
                <span class="cell-ellipsis" :title="row.exceptionMessage || ''">
                  {{ row.exceptionMessage || '—' }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="110">
              <template #default="{ row }">
                <el-tag :type="deadLetterStatusTagType(row.status)" size="small" disable-transitions>
                  {{ deadLetterStatusLabel(row.status) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="重放" width="90">
              <template #default="{ row }">
                <span class="muted-text">{{ row.replayCount }} 次</span>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="160" fixed="right">
              <template #default="{ row }">
                <div class="row-actions" @click.stop>
                  <el-button
                    link
                    type="primary"
                    :loading="deadLetterBusyId === row.id"
                    :disabled="row.status !== 'PENDING' && row.status !== 'FAILED'"
                    @click="handleReplay(asDeadLetter(row))"
                  >
                    重放
                  </el-button>
                  <el-button
                    link
                    type="info"
                    :disabled="deadLetterBusyId === row.id || row.status === 'IGNORED'"
                    @click="handleIgnore(asDeadLetter(row))"
                  >
                    忽略
                  </el-button>
                </div>
              </template>
            </el-table-column>

            <template #empty>
              <el-empty :description="deadLetterEmptyText" :image-size="72" />
            </template>
          </el-table>

          <div v-if="deadLetterTotal > 0" class="pager">
            <el-pagination
              :current-page="deadLetterPageNum"
              :page-size="deadLetterPageSize"
              :page-sizes="PAGE_SIZE_OPTIONS"
              :total="deadLetterTotal"
              background
              layout="total, sizes, prev, pager, next, jumper"
              @current-change="handleDeadLetterPageChange"
              @size-change="handleDeadLetterSizeChange"
            />
          </div>
        </div>
      </el-tab-pane>
    </el-tabs>
  </section>

  <el-drawer v-model="auditDetailVisible" title="审计日志详情" size="620px">
    <div v-if="auditDetail" class="drawer-body">
      <dl class="meta-grid">
        <div class="meta-item">
          <dt>时间</dt>
          <dd>{{ formatDateTime(auditDetail.createdAt) }}</dd>
        </div>
        <div class="meta-item">
          <dt>操作人</dt>
          <dd>
            {{ auditDetail.operatorName || '—' }}
            <span class="muted-text">#{{ auditDetail.operatorId }}</span>
          </dd>
        </div>
        <div class="meta-item">
          <dt>动作</dt>
          <dd class="mono">{{ auditDetail.action || '—' }}</dd>
        </div>
        <div class="meta-item">
          <dt>资源类型</dt>
          <dd>{{ auditDetail.resourceType || '—' }}</dd>
        </div>
        <div class="meta-item">
          <dt>资源 ID</dt>
          <dd class="mono break-all">{{ auditDetail.resourceId || '—' }}</dd>
        </div>
        <div class="meta-item">
          <dt>请求方法</dt>
          <dd class="mono">{{ auditDetail.httpMethod || '—' }}</dd>
        </div>
        <div class="meta-item">
          <dt>IP</dt>
          <dd class="mono">{{ auditDetail.ip || '—' }}</dd>
        </div>
        <div class="meta-item">
          <dt>结果</dt>
          <dd>
            <el-tag
              :type="auditDetail.success === 1 ? 'success' : 'danger'"
              size="small"
              disable-transitions
            >
              {{ auditDetail.success === 1 ? '成功' : '失败' }}
            </el-tag>
          </dd>
        </div>
      </dl>

      <section class="drawer-section">
        <h4>请求路径</h4>
        <p class="drawer-text mono break-all">{{ auditDetail.requestPath || '—' }}</p>
      </section>

      <section class="drawer-section">
        <h4>traceId</h4>
        <div class="trace-row">
          <span class="mono break-all">{{ auditDetail.traceId || '—' }}</span>
          <el-button
            v-if="auditDetail.traceId"
            link
            type="primary"
            @click="copyTraceId(auditDetail.traceId)"
          >
            <el-icon><CopyDocument /></el-icon>
            复制
          </el-button>
        </div>
      </section>

      <el-alert
        v-if="auditDetail.errorMessage"
        :title="auditDetail.errorMessage"
        type="error"
        :closable="false"
        show-icon
      />

      <section class="drawer-section">
        <h4>详情（detail）</h4>
        <JsonBlock v-if="detailView.isJson" :value="detailView.data" empty-text="无详情" />
        <pre v-else-if="detailView.raw" class="json-raw">{{ detailView.raw }}</pre>
        <p v-else class="muted-text">无详情</p>
      </section>
    </div>

    <el-empty v-else description="暂无详情" :image-size="64" />
  </el-drawer>

  <el-drawer v-model="deadLetterDetailVisible" title="死信消息详情" size="640px">
    <div v-if="deadLetterDetail" class="drawer-body">
      <dl class="meta-grid">
        <div class="meta-item">
          <dt>进入时间</dt>
          <dd>{{ formatDateTime(deadLetterDetail.createdAt) }}</dd>
        </div>
        <div class="meta-item">
          <dt>状态</dt>
          <dd>
            <el-tag
              :type="deadLetterStatusTagType(deadLetterDetail.status)"
              size="small"
              disable-transitions
            >
              {{ deadLetterStatusLabel(deadLetterDetail.status) }}
            </el-tag>
          </dd>
        </div>
        <div class="meta-item">
          <dt>事件类型</dt>
          <dd class="mono">{{ deadLetterDetail.eventType || '—' }}</dd>
        </div>
        <div class="meta-item">
          <dt>交换机</dt>
          <dd class="mono">{{ deadLetterDetail.originalExchange || '—' }}</dd>
        </div>
        <div class="meta-item">
          <dt>路由键</dt>
          <dd class="mono">{{ deadLetterDetail.routingKey || '—' }}</dd>
        </div>
        <div class="meta-item">
          <dt>messageId</dt>
          <dd class="mono break-all">{{ deadLetterDetail.messageId || '—' }}</dd>
        </div>
        <div class="meta-item">
          <dt>重放次数</dt>
          <dd>{{ deadLetterDetail.replayCount }}</dd>
        </div>
        <div class="meta-item">
          <dt>最近重放</dt>
          <dd>{{ formatDateTime(deadLetterDetail.replayedAt) }}</dd>
        </div>
      </dl>

      <el-alert
        v-if="deadLetterDetail.exceptionMessage"
        :title="deadLetterDetail.exceptionMessage"
        type="error"
        :closable="false"
        show-icon
      />
      <el-alert
        v-if="deadLetterDetail.lastError"
        :title="`最近一次重放失败：${deadLetterDetail.lastError}`"
        type="warning"
        :closable="false"
        show-icon
      />

      <section class="drawer-section">
        <h4>消息体（payload）</h4>
        <JsonBlock v-if="payloadView.isJson" :value="payloadView.data" empty-text="无消息体" />
        <pre v-else-if="payloadView.raw" class="json-raw">{{ payloadView.raw }}</pre>
        <p v-else class="muted-text">无消息体</p>
      </section>

      <div class="drawer-actions">
        <el-button
          type="primary"
          :loading="deadLetterBusyId === deadLetterDetail.id"
          :disabled="
            deadLetterDetail.status !== 'PENDING' && deadLetterDetail.status !== 'FAILED'
          "
          @click="handleReplay(deadLetterDetail)"
        >
          重放该消息
        </el-button>
        <el-button
          :disabled="deadLetterBusyId === deadLetterDetail.id || deadLetterDetail.status === 'IGNORED'"
          @click="handleIgnore(deadLetterDetail)"
        >
          忽略
        </el-button>
      </div>
    </div>

    <el-empty v-else description="暂无详情" :image-size="64" />
  </el-drawer>
</template>

<style scoped>
.panel {
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: var(--radius);
}

.settings-tabs :deep(.el-tabs__header) {
  margin: 0;
  padding: 0 17px;
}

.settings-tabs :deep(.el-tabs__nav-wrap::after) {
  height: 1px;
  background: var(--line);
}

.tab-body {
  padding: 16px 17px 12px;
}

.tab-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;
  font-size: 11px;
}

.status-dirty {
  color: var(--warning);
  font-size: 11px;
}

.list-error {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.list-error :deep(.el-alert) {
  flex: 1;
  min-width: 0;
}

.list-error-retry {
  flex-shrink: 0;
}

.config-table,
.audit-table,
.dead-letter-table {
  width: 100%;
}

.audit-table :deep(.el-table__row),
.dead-letter-table :deep(.el-table__row) {
  cursor: pointer;
}

.row-actions {
  display: flex;
  align-items: center;
  gap: 4px;
}

.drawer-actions {
  display: flex;
  gap: 10px;
  padding-top: 4px;
}

.mono {
  font-family: 'JetBrains Mono', 'SFMono-Regular', Consolas, 'Liberation Mono', monospace;
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.break-all {
  word-break: break-all;
}

.muted-text {
  color: var(--muted);
  font-size: 12px;
}

.cell-desc {
  display: block;
  color: var(--muted);
  font-size: 12px;
  line-height: 1.6;
}

.cell-name {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cell-ellipsis {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.value-cell {
  width: 100%;
}

.value-cell :deep(.el-input) {
  width: 100%;
}

.json-input :deep(.el-textarea__inner) {
  font-family: 'JetBrains Mono', 'SFMono-Regular', Consolas, 'Liberation Mono', monospace;
  font-size: 12px;
  line-height: 1.6;
}

.field-error {
  margin: 5px 0 0;
  color: var(--danger);
  font-size: 11px;
}

.table-tip {
  margin-top: 10px;
  color: var(--muted);
  font-size: 11px;
}

.operator-cell {
  display: flex;
  align-items: baseline;
  gap: 6px;
  min-width: 0;
}

.request-cell {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.filter-form {
  display: flex;
  flex-wrap: wrap;
  gap: 0 4px;
  margin-bottom: 4px;
}

.filter-form :deep(.el-form-item) {
  margin: 0 12px 14px 0;
}

.filter-form :deep(.filter-actions) {
  margin-left: auto;
}

.w-140 {
  width: 140px;
}

.w-180 {
  width: 180px;
}

.w-220 {
  width: 220px;
}

.w-380 {
  width: 380px;
}

.pager {
  display: flex;
  justify-content: flex-end;
  padding: 12px 0 6px;
}

/* ============================ 抽屉 ============================ */

.drawer-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.meta-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(160px, 1fr));
  gap: 12px 20px;
  margin: 0;
  padding: 14px 16px;
  background: var(--soft);
  border: 1px solid var(--line);
  border-radius: var(--radius);
}

.meta-item dt {
  color: var(--muted);
  font-size: 11px;
}

.meta-item dd {
  margin: 3px 0 0;
  font-size: 13px;
  word-break: break-word;
}

.drawer-section h4 {
  margin: 0 0 8px;
  font-size: 12px;
  font-weight: 650;
}

.drawer-text {
  font-size: 12px;
  line-height: 1.7;
  word-break: break-word;
}

.trace-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.json-raw {
  max-height: 320px;
  margin: 0;
  padding: 12px 14px;
  overflow: auto;
  background: var(--soft);
  border: 1px solid var(--line);
  border-radius: 8px;
  color: var(--ink);
  font-family: 'JetBrains Mono', 'SFMono-Regular', Consolas, 'Liberation Mono', monospace;
  font-size: 11.5px;
  line-height: 1.55;
  white-space: pre-wrap;
  word-break: break-word;
}

@media (max-width: 960px) {
  .filter-form :deep(.filter-actions) {
    margin-left: 0;
  }

  .w-140,
  .w-180,
  .w-220,
  .w-380 {
    width: 100%;
  }
}
</style>
