<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'

import EnumTag from '@/components/common/EnumTag.vue'
import JsonBlock from '@/components/common/JsonBlock.vue'
import PageHeader from '@/components/common/PageHeader.vue'
import { errorMessageOf } from '@/api/error'
import {
  changeWorkflowStatus,
  createWorkflow,
  fetchRun,
  fetchRunSteps,
  fetchRuns,
  fetchWorkflow,
  fetchWorkflows,
  triggerRun,
  updateWorkflow,
} from '@/api/agent'
import type {
  RunDetailVO,
  RunListItemVO,
  RunQuery,
  RunStepVO,
  RunTriggerPayload,
  WorkflowCreatePayload,
  WorkflowDetailVO,
  WorkflowUpdatePayload,
  WorkflowVO,
} from '@/api/types'
import { PERMISSIONS, RUN_STATUS_OPTIONS } from '@/constants/enums'
import { useAuthStore } from '@/stores/auth'
import { formatDateTime, formatDurationMs } from '@/utils/format'

const PAGE_SIZE_OPTIONS = [10, 20, 50]
const DEFAULT_PAGE_SIZE = 20
/** 工作流编码：小写字母开头，仅小写字母 / 数字 / 下划线，长度 3-64 */
const CODE_PATTERN = /^[a-z][a-z0-9_]{2,63}$/
const TRACE_SHORT_LENGTH = 12

/** 触发来源文案：后端 TriggerType 枚举，页面仅做展示映射 */
const TRIGGER_TYPE_LABELS: Record<string, string> = {
  USER: '用户触发',
  TICKET: '工单事件',
  MQ: '消息队列',
  API: '接口调用',
}

const auth = useAuthStore()

/* ============================ 权限（仅控制展示） ============================ */

const canManage = computed(() => auth.has(PERMISSIONS.agentWorkflowManage))
const canRun = computed(() => auth.has(PERMISSIONS.agentRunExecute))

/** el-table 插槽行类型为 DefaultRow，这里显式收窄为工作流类型 */
function asWorkflow(row: Record<PropertyKey, unknown>): WorkflowVO {
  return row as unknown as WorkflowVO
}

/* ============================ 工作流列表 ============================ */

const workflows = ref<WorkflowVO[]>([])
const workflowLoading = ref(false)
const workflowError = ref('')
/** 正在变更状态的工作流 ID：用于按钮 loading 与防重复提交 */
const statusChangingId = ref(0)

async function loadWorkflows() {
  workflowLoading.value = true
  workflowError.value = ''
  try {
    workflows.value = await fetchWorkflows()
  } catch (error) {
    workflows.value = []
    workflowError.value = errorMessageOf(error, '工作流列表加载失败，请稍后重试')
  } finally {
    workflowLoading.value = false
  }
}

function statusActionText(status: string): string {
  return status === 'PUBLISHED' ? '停用' : '发布'
}

/** 合法流转：DRAFT → PUBLISHED → DISABLED → PUBLISHED */
async function toggleWorkflowStatus(row: WorkflowVO) {
  if (!canManage.value || statusChangingId.value !== 0) {
    return
  }
  const target = row.status === 'PUBLISHED' ? 'DISABLED' : 'PUBLISHED'
  const actionText = target === 'DISABLED' ? '停用' : '发布'
  try {
    await ElMessageBox.confirm(
      `确定要${actionText}工作流「${row.name}」吗？${actionText}后将${
        target === 'DISABLED' ? '无法再触发运行' : '允许触发运行'
      }。`,
      `${actionText}工作流`,
      { type: 'warning', confirmButtonText: actionText, cancelButtonText: '取消' },
    )
  } catch {
    // 用户取消确认框，保持当前状态
    return
  }
  statusChangingId.value = row.id
  try {
    await changeWorkflowStatus(row.id, target)
    ElMessage.success(`工作流已${actionText}`)
    await loadWorkflows()
    if (workflowDetail.value?.id === row.id) {
      void loadWorkflowDetail()
    }
  } catch (error) {
    ElMessage.error(errorMessageOf(error, `${actionText}失败，请稍后重试`))
  } finally {
    statusChangingId.value = 0
  }
}

/* ============================ 工作流详情 ============================ */

const workflowDetailVisible = ref(false)
const workflowDetail = ref<WorkflowDetailVO | null>(null)
const workflowDetailLoading = ref(false)
const workflowDetailError = ref('')
const workflowDetailId = ref(0)

async function loadWorkflowDetail() {
  if (!workflowDetailId.value) {
    return
  }
  workflowDetailLoading.value = true
  workflowDetailError.value = ''
  try {
    workflowDetail.value = await fetchWorkflow(workflowDetailId.value)
  } catch (error) {
    workflowDetail.value = null
    workflowDetailError.value = errorMessageOf(error, '工作流详情加载失败')
  } finally {
    workflowDetailLoading.value = false
  }
}

function openWorkflowDetail(row: WorkflowVO) {
  workflowDetailId.value = row.id
  workflowDetail.value = null
  workflowDetailError.value = ''
  workflowDetailVisible.value = true
  void loadWorkflowDetail()
}

/* ============================ 新建工作流 ============================ */

const createDialogVisible = ref(false)
const creating = ref(false)
const createFormRef = ref<FormInstance>()

const createForm = reactive({
  code: '',
  name: '',
  description: '',
  template: 'CHAT',
})

const createRules: FormRules = {
  code: [
    { required: true, message: '请输入工作流编码', trigger: 'blur' },
    {
      trigger: 'blur',
      validator: (_rule, value, callback) => {
        const text = typeof value === 'string' ? value.trim() : ''
        if (!CODE_PATTERN.test(text)) {
          callback(new Error('编码需以小写字母开头，仅含小写字母、数字和下划线，长度 3-64'))
          return
        }
        callback()
      },
    },
  ],
  name: [
    { required: true, message: '请输入工作流名称', trigger: 'blur' },
    { max: 128, message: '名称不能超过 128 个字符', trigger: 'blur' },
  ],
  description: [{ max: 500, message: '描述不能超过 500 个字符', trigger: 'blur' }],
  template: [{ required: true, message: '请选择内置模板', trigger: 'change' }],
}

function resetCreateForm() {
  createForm.code = ''
  createForm.name = ''
  createForm.description = ''
  createForm.template = 'CHAT'
  createFormRef.value?.clearValidate()
}

function openCreateDialog() {
  if (!canManage.value) {
    ElMessage.warning('无工作流管理权限')
    return
  }
  resetCreateForm()
  createDialogVisible.value = true
}

async function submitCreate() {
  if (!createFormRef.value || creating.value) {
    return
  }
  const valid = await createFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  creating.value = true
  try {
    const payload: WorkflowCreatePayload = {
      code: createForm.code.trim(),
      name: createForm.name.trim(),
      template: createForm.template,
    }
    const description = createForm.description.trim()
    if (description) {
      payload.description = description
    }
    const created = await createWorkflow(payload)
    ElMessage.success(`工作流已创建：${created.code}`)
    createDialogVisible.value = false
    resetCreateForm()
    await loadWorkflows()
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '创建工作流失败，请稍后重试'))
  } finally {
    creating.value = false
  }
}

/* ============================ 编辑工作流 ============================ */

const editDialogVisible = ref(false)
const savingWorkflow = ref(false)
const editFormRef = ref<FormInstance>()
const editingId = ref(0)

const editForm = reactive<{
  name: string
  description: string
  timeoutSeconds: number | undefined
  maxRetries: number | undefined
}>({
  name: '',
  description: '',
  timeoutSeconds: undefined,
  maxRetries: undefined,
})

const editRules: FormRules = {
  name: [
    { required: true, message: '请输入工作流名称', trigger: 'blur' },
    { max: 128, message: '名称不能超过 128 个字符', trigger: 'blur' },
  ],
  description: [{ max: 500, message: '描述不能超过 500 个字符', trigger: 'blur' }],
  timeoutSeconds: [
    { required: true, message: '请输入超时时间', trigger: 'blur' },
    {
      type: 'number',
      min: 10,
      max: 600,
      message: '超时时间需在 10-600 秒之间',
      trigger: 'blur',
    },
  ],
  maxRetries: [
    { required: true, message: '请输入最大重试次数', trigger: 'blur' },
    {
      type: 'number',
      min: 0,
      max: 3,
      message: '最大重试次数需在 0-3 之间',
      trigger: 'blur',
    },
  ],
}

function openEditDialog(row: WorkflowVO) {
  if (!canManage.value) {
    ElMessage.warning('无工作流管理权限')
    return
  }
  editingId.value = row.id
  editForm.name = row.name
  editForm.description = row.description ?? ''
  editForm.timeoutSeconds = row.timeoutSeconds
  editForm.maxRetries = row.maxRetries
  editDialogVisible.value = true
  editFormRef.value?.clearValidate()
}

async function submitEdit() {
  if (!editFormRef.value || !editingId.value || savingWorkflow.value) {
    return
  }
  const valid = await editFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  const { timeoutSeconds, maxRetries } = editForm
  if (typeof timeoutSeconds !== 'number' || typeof maxRetries !== 'number') {
    ElMessage.warning('请填写完整的超时时间与最大重试次数')
    return
  }
  savingWorkflow.value = true
  try {
    const payload: WorkflowUpdatePayload = {
      name: editForm.name.trim(),
      description: editForm.description.trim(),
      timeoutSeconds,
      maxRetries,
    }
    await updateWorkflow(editingId.value, payload)
    ElMessage.success('工作流已更新')
    editDialogVisible.value = false
    await loadWorkflows()
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '更新工作流失败，请稍后重试'))
  } finally {
    savingWorkflow.value = false
  }
}

/* ============================ 触发运行 ============================ */

const triggerDialogVisible = ref(false)
const triggering = ref(false)
const triggerWorkflow = ref<WorkflowVO | null>(null)
const triggerInputText = ref('')
const triggerInputError = ref('')

/** 按工作流编码选择示例：TRIAGE 使用题目标题/描述，其余按知识问答处理 */
function sampleInputOf(workflow: WorkflowVO | null): string {
  const code = (workflow?.code ?? '').toLowerCase()
  if (code.includes('triage')) {
    return JSON.stringify(
      {
        title: 'VPN 无法连接',
        description: '在家办公时 VPN 客户端提示认证失败，已尝试重启客户端与更换网络。',
      },
      null,
      2,
    )
  }
  return JSON.stringify({ question: 'VPN 无法连接' }, null, 2)
}

function openTriggerDialog(row: WorkflowVO) {
  if (!canRun.value) {
    ElMessage.warning('无触发运行权限')
    return
  }
  if (row.status !== 'PUBLISHED') {
    ElMessage.warning('工作流未发布，无法触发运行')
    return
  }
  triggerWorkflow.value = row
  triggerInputText.value = ''
  triggerInputError.value = ''
  triggerDialogVisible.value = true
}

function fillSampleInput() {
  triggerInputText.value = sampleInputOf(triggerWorkflow.value)
  triggerInputError.value = ''
}

/** 校验输入 JSON：返回 undefined 表示非法，{} 表示未填写输入 */
function parseInputJson(text: string): Record<string, unknown> | undefined {
  const trimmed = text.trim()
  if (!trimmed) {
    return {}
  }
  let parsed: unknown
  try {
    parsed = JSON.parse(trimmed)
  } catch {
    triggerInputError.value = 'JSON 格式不正确，请检查引号与括号'
    return undefined
  }
  if (parsed === null || typeof parsed !== 'object' || Array.isArray(parsed)) {
    triggerInputError.value = '输入必须是 JSON 对象，例如 {"question":"VPN 无法连接"}'
    return undefined
  }
  triggerInputError.value = ''
  return parsed as Record<string, unknown>
}

async function submitTrigger() {
  const workflow = triggerWorkflow.value
  if (!workflow || triggering.value) {
    return
  }
  const input = parseInputJson(triggerInputText.value)
  if (input === undefined) {
    ElMessage.warning(triggerInputError.value)
    return
  }
  triggering.value = true
  try {
    const payload: RunTriggerPayload = { input }
    const result = await triggerRun(workflow.id, payload)
    ElMessage.success(`已提交运行：${result.runNo}`)
    triggerDialogVisible.value = false
    runPageNum.value = 1
    await loadRuns()
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '触发运行失败，请稍后重试'))
  } finally {
    triggering.value = false
  }
}

/* ============================ 运行记录筛选与列表 ============================ */

const runFilters = reactive<{
  workflowCode: string
  status: string
  /** 业务 ID：数字输入，未填写时保持 undefined */
  bizId: number | undefined
  /** el-date-picker 使用 value-format，取到的是字符串数组 */
  dateRange: string[] | null
}>({
  workflowCode: '',
  status: '',
  bizId: undefined,
  dateRange: null,
})

const runs = ref<RunListItemVO[]>([])
const runTotal = ref(0)
const runPageNum = ref(1)
const runPageSize = ref(DEFAULT_PAGE_SIZE)
const runLoading = ref(false)
const runError = ref('')

const runFilterActive = computed(
  () =>
    Boolean(runFilters.workflowCode)
    || Boolean(runFilters.status)
    || typeof runFilters.bizId === 'number'
    || (runFilters.dateRange?.length ?? 0) === 2,
)

const runEmptyText = computed(() =>
  runFilterActive.value ? '没有符合筛选条件的运行记录' : '暂无运行记录',
)

const workflowOptions = computed(() =>
  workflows.value.map((item) => ({
    value: item.code,
    label: `${item.name}（${item.code}）`,
  })),
)

function buildRunQuery(): RunQuery {
  const query: RunQuery = {
    pageNum: runPageNum.value,
    pageSize: runPageSize.value,
  }
  if (runFilters.workflowCode) {
    query.workflowCode = runFilters.workflowCode
  }
  if (runFilters.status) {
    query.status = runFilters.status
  }
  if (typeof runFilters.bizId === 'number' && runFilters.bizId > 0) {
    query.bizId = runFilters.bizId
  }
  if (runFilters.dateRange && runFilters.dateRange.length === 2) {
    query.startTime = runFilters.dateRange[0]
    query.endTime = runFilters.dateRange[1]
  }
  return query
}

/** 请求序号：筛选条件快速切换时丢弃过期响应 */
let runLoadSeq = 0

async function loadRuns() {
  const seq = ++runLoadSeq
  runLoading.value = true
  runError.value = ''
  try {
    const page = await fetchRuns(buildRunQuery())
    if (seq !== runLoadSeq) {
      return
    }
    runs.value = page.list ?? []
    runTotal.value = page.total ?? 0
    runPageNum.value = page.pageNum ?? runPageNum.value
    runPageSize.value = page.pageSize ?? runPageSize.value
  } catch (error) {
    if (seq !== runLoadSeq) {
      return
    }
    runs.value = []
    runTotal.value = 0
    runError.value = errorMessageOf(error, '运行记录加载失败，请稍后重试')
  } finally {
    if (seq === runLoadSeq) {
      runLoading.value = false
    }
  }
}

function handleRunSearch() {
  runPageNum.value = 1
  void loadRuns()
}

function handleRunReset() {
  runFilters.workflowCode = ''
  runFilters.status = ''
  runFilters.bizId = undefined
  runFilters.dateRange = null
  runPageNum.value = 1
  void loadRuns()
}

function handleRunPageChange(next: number) {
  if (next === runPageNum.value) {
    return
  }
  runPageNum.value = next
  void loadRuns()
}

function handleRunSizeChange(size: number) {
  runPageSize.value = size
  runPageNum.value = 1
  void loadRuns()
}

function triggerTypeLabel(value: string): string {
  if (!value) {
    return '—'
  }
  return TRIGGER_TYPE_LABELS[value] ?? value
}

function bizText(bizType: string, bizId: number | null): string {
  if (!bizType && (bizId === null || bizId === undefined)) {
    return '—'
  }
  return `${bizType || '—'} / ${bizId ?? '—'}`
}

function shortTraceId(value: string): string {
  if (!value) {
    return '—'
  }
  return value.length <= TRACE_SHORT_LENGTH ? value : `${value.slice(0, TRACE_SHORT_LENGTH)}…`
}

/* ============================ 运行详情 ============================ */

const runDetailVisible = ref(false)
const runDetail = ref<RunDetailVO | null>(null)
const runSteps = ref<RunStepVO[]>([])
const runDetailLoading = ref(false)
const runDetailError = ref('')
const runDetailNo = ref('')

async function loadRunDetail(runNo: string) {
  if (!runNo) {
    return
  }
  runDetailLoading.value = true
  runDetailError.value = ''
  try {
    const [detail, steps] = await Promise.all([fetchRun(runNo), fetchRunSteps(runNo)])
    runDetail.value = detail
    runSteps.value = steps ?? []
  } catch (error) {
    runDetail.value = null
    runSteps.value = []
    runDetailError.value = errorMessageOf(error, '运行详情加载失败，请稍后重试')
  } finally {
    runDetailLoading.value = false
  }
}

function openRunDetail(row: RunListItemVO) {
  runDetailNo.value = row.runNo
  runDetail.value = null
  runSteps.value = []
  runDetailError.value = ''
  runDetailVisible.value = true
  void loadRunDetail(row.runNo)
}

/* ============================ 刷新与生命周期 ============================ */

const refreshing = ref(false)

async function refreshAll() {
  if (refreshing.value) {
    return
  }
  refreshing.value = true
  try {
    await Promise.all([loadWorkflows(), loadRuns()])
  } finally {
    refreshing.value = false
  }
}

onMounted(() => {
  void refreshAll()
})
</script>

<template>
  <PageHeader
    eyebrow="AGENT WORKFLOWS"
    title="Agent 工作流"
    sub="查看工作流定义、触发运行并追踪每个节点的执行结果。"
  >
    <template #actions>
      <el-button :loading="refreshing" @click="refreshAll">
        <el-icon><Refresh /></el-icon>
        刷新
      </el-button>
      <el-button v-if="canManage" type="primary" @click="openCreateDialog">
        <el-icon><Plus /></el-icon>
        新建工作流
      </el-button>
    </template>
  </PageHeader>

  <section class="panel">
    <header class="panel-head">
      <h3>工作流列表</h3>
      <span>共 {{ workflows.length }} 个</span>
    </header>

    <div class="panel-body">
      <div v-if="workflowError" class="list-error">
        <el-alert :title="workflowError" type="error" :closable="false" show-icon />
        <el-button class="list-error-retry" @click="loadWorkflows">重试</el-button>
      </div>

      <el-table v-loading="workflowLoading" :data="workflows" row-key="id" class="agent-table">
        <el-table-column prop="code" label="编码" min-width="160">
          <template #default="{ row }">
            <span class="mono">{{ row.code }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="name" label="名称" min-width="180">
          <template #default="{ row }">
            <span class="cell-name" :title="row.name">{{ row.name }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <EnumTag kind="workflowStatus" :value="row.status" />
          </template>
        </el-table-column>
        <el-table-column label="版本" width="76">
          <template #default="{ row }">v{{ row.version }}</template>
        </el-table-column>
        <el-table-column label="超时（秒）" width="104">
          <template #default="{ row }">{{ row.timeoutSeconds }}</template>
        </el-table-column>
        <el-table-column label="最大重试" width="90">
          <template #default="{ row }">{{ row.maxRetries }}</template>
        </el-table-column>
        <el-table-column prop="updatedAt" label="更新时间" width="168">
          <template #default="{ row }">{{ formatDateTime(row.updatedAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="248" fixed="right">
          <template #default="{ row }">
            <span class="row-actions">
              <el-button link type="primary" @click="openWorkflowDetail(asWorkflow(row))">
                详情
              </el-button>
              <el-button
                v-if="canManage"
                link
                type="primary"
                @click="openEditDialog(asWorkflow(row))"
              >
                编辑
              </el-button>
              <el-button
                v-if="canManage"
                link
                type="warning"
                :loading="statusChangingId === row.id"
                :disabled="statusChangingId !== 0 && statusChangingId !== row.id"
                @click="toggleWorkflowStatus(asWorkflow(row))"
              >
                {{ statusActionText(row.status) }}
              </el-button>
              <el-button
                v-if="canRun"
                link
                type="success"
                :disabled="row.status !== 'PUBLISHED'"
                :title="row.status === 'PUBLISHED' ? '触发一次运行' : '工作流未发布，无法触发运行'"
                @click="openTriggerDialog(asWorkflow(row))"
              >
                触发运行
              </el-button>
            </span>
          </template>
        </el-table-column>

        <template #empty>
          <el-empty description="暂无工作流，可从内置模板创建" :image-size="72" />
        </template>
      </el-table>
    </div>
  </section>

  <section class="panel runs-panel">
    <header class="panel-head">
      <h3>运行记录</h3>
      <span>共 {{ runTotal }} 条</span>
    </header>

    <div class="panel-body">
      <el-form class="filter-form" :inline="true" @submit.prevent>
        <el-form-item label="工作流">
          <el-select
            v-model="runFilters.workflowCode"
            class="w-240"
            placeholder="全部工作流"
            clearable
            filterable
          >
            <el-option
              v-for="option in workflowOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="runFilters.status" class="w-140" placeholder="全部状态" clearable>
            <el-option
              v-for="option in RUN_STATUS_OPTIONS"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="业务 ID">
          <el-input-number
            v-model="runFilters.bizId"
            class="w-140"
            :min="1"
            :precision="0"
            :controls="false"
            placeholder="可留空"
          />
        </el-form-item>
        <el-form-item label="时间范围">
          <el-date-picker
            v-model="runFilters.dateRange"
            type="datetimerange"
            value-format="YYYY-MM-DD HH:mm:ss"
            range-separator="至"
            start-placeholder="开始时间"
            end-placeholder="结束时间"
            class="w-360"
          />
        </el-form-item>
        <el-form-item class="filter-actions">
          <el-button type="primary" @click="handleRunSearch">查询</el-button>
          <el-button @click="handleRunReset">重置</el-button>
        </el-form-item>
      </el-form>

      <div v-if="runError" class="list-error">
        <el-alert :title="runError" type="error" :closable="false" show-icon />
        <el-button class="list-error-retry" @click="loadRuns">重试</el-button>
      </div>

      <el-table
        v-loading="runLoading"
        :data="runs"
        row-key="id"
        class="agent-table run-table"
        @row-click="openRunDetail"
      >
        <el-table-column prop="runNo" label="运行编号" width="168">
          <template #default="{ row }">
            <span class="mono">{{ row.runNo }}</span>
          </template>
        </el-table-column>
        <el-table-column label="工作流" min-width="160">
          <template #default="{ row }">
            <span class="cell-name" :title="`${row.workflowName}（${row.workflowCode}）`">
              {{ row.workflowName || row.workflowCode }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="触发类型" width="104">
          <template #default="{ row }">{{ triggerTypeLabel(row.triggerType) }}</template>
        </el-table-column>
        <el-table-column label="业务" width="150">
          <template #default="{ row }">
            <span class="muted-text">{{ bizText(row.bizType, row.bizId) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="96">
          <template #default="{ row }">
            <EnumTag kind="runStatus" :value="row.status" />
          </template>
        </el-table-column>
        <el-table-column label="当前节点" width="120">
          <template #default="{ row }">
            <span class="cell-name">{{ row.currentNode || '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="耗时" width="92">
          <template #default="{ row }">{{ formatDurationMs(row.durationMs) }}</template>
        </el-table-column>
        <el-table-column label="开始时间" width="168">
          <template #default="{ row }">{{ formatDateTime(row.startedAt) }}</template>
        </el-table-column>
        <el-table-column label="结束时间" width="168">
          <template #default="{ row }">{{ formatDateTime(row.finishedAt) }}</template>
        </el-table-column>
        <el-table-column label="traceId" width="140">
          <template #default="{ row }">
            <span class="mono muted-text" :title="row.traceId || ''">
              {{ shortTraceId(row.traceId) }}
            </span>
          </template>
        </el-table-column>

        <template #empty>
          <el-empty :description="runEmptyText" :image-size="72" />
        </template>
      </el-table>

      <div v-if="runTotal > 0" class="pager">
        <el-pagination
          :current-page="runPageNum"
          :page-size="runPageSize"
          :page-sizes="PAGE_SIZE_OPTIONS"
          :total="runTotal"
          background
          layout="total, sizes, prev, pager, next, jumper"
          @current-change="handleRunPageChange"
          @size-change="handleRunSizeChange"
        />
      </div>
    </div>
  </section>

  <el-drawer v-model="workflowDetailVisible" title="工作流详情" size="560px">
    <div v-loading="workflowDetailLoading" class="drawer-body">
      <template v-if="workflowDetailError">
        <el-alert :title="workflowDetailError" type="error" :closable="false" show-icon />
        <el-button class="drawer-retry" @click="loadWorkflowDetail">重试</el-button>
      </template>

      <template v-else-if="workflowDetail">
        <dl class="meta-grid">
          <div class="meta-item">
            <dt>编码</dt>
            <dd class="mono">{{ workflowDetail.code }}</dd>
          </div>
          <div class="meta-item">
            <dt>名称</dt>
            <dd>{{ workflowDetail.name }}</dd>
          </div>
          <div class="meta-item">
            <dt>状态</dt>
            <dd><EnumTag kind="workflowStatus" :value="workflowDetail.status" /></dd>
          </div>
          <div class="meta-item">
            <dt>版本</dt>
            <dd>v{{ workflowDetail.version }}</dd>
          </div>
          <div class="meta-item">
            <dt>超时时间</dt>
            <dd>{{ workflowDetail.timeoutSeconds }} 秒</dd>
          </div>
          <div class="meta-item">
            <dt>最大重试</dt>
            <dd>{{ workflowDetail.maxRetries }} 次</dd>
          </div>
          <div class="meta-item">
            <dt>创建时间</dt>
            <dd>{{ formatDateTime(workflowDetail.createdAt) }}</dd>
          </div>
          <div class="meta-item">
            <dt>更新时间</dt>
            <dd>{{ formatDateTime(workflowDetail.updatedAt) }}</dd>
          </div>
        </dl>

        <section class="drawer-section">
          <h4>描述</h4>
          <p class="drawer-text">{{ workflowDetail.description || '—' }}</p>
        </section>

        <section class="drawer-section">
          <h4>图结构（graphSpec）</h4>
          <JsonBlock :value="workflowDetail.graphSpec" empty-text="暂无图结构" />
        </section>
      </template>

      <el-empty v-else-if="!workflowDetailLoading" description="暂无详情" :image-size="64" />
    </div>
  </el-drawer>

  <el-drawer v-model="runDetailVisible" title="运行详情" size="760px">
    <div v-loading="runDetailLoading" class="drawer-body">
      <template v-if="runDetailError">
        <el-alert :title="runDetailError" type="error" :closable="false" show-icon />
        <el-button class="drawer-retry" @click="loadRunDetail(runDetailNo)">重试</el-button>
      </template>

      <template v-else-if="runDetail">
        <header class="run-head">
          <div class="run-head-main">
            <span class="mono run-no">{{ runDetail.runNo }}</span>
            <EnumTag kind="runStatus" :value="runDetail.status" />
          </div>
          <span class="run-duration">耗时 {{ formatDurationMs(runDetail.durationMs) }}</span>
        </header>

        <el-alert
          v-if="runDetail.errorMessage"
          class="run-error"
          :title="runDetail.errorMessage"
          type="error"
          :closable="false"
          show-icon
        />

        <dl class="meta-grid">
          <div class="meta-item">
            <dt>运行编号</dt>
            <dd class="mono">{{ runDetail.runNo }}</dd>
          </div>
          <div class="meta-item">
            <dt>工作流</dt>
            <dd>{{ runDetail.workflowName || runDetail.workflowCode }}</dd>
          </div>
          <div class="meta-item">
            <dt>版本</dt>
            <dd>v{{ runDetail.workflowVersion }}</dd>
          </div>
          <div class="meta-item">
            <dt>触发类型</dt>
            <dd>{{ triggerTypeLabel(runDetail.triggerType) }}</dd>
          </div>
          <div class="meta-item">
            <dt>触发用户</dt>
            <dd>{{ runDetail.triggerUserId || '—' }}</dd>
          </div>
          <div class="meta-item">
            <dt>业务</dt>
            <dd>{{ bizText(runDetail.bizType, runDetail.bizId) }}</dd>
          </div>
          <div class="meta-item">
            <dt>当前节点</dt>
            <dd>{{ runDetail.currentNode || '—' }}</dd>
          </div>
          <div class="meta-item">
            <dt>开始时间</dt>
            <dd>{{ formatDateTime(runDetail.startedAt) }}</dd>
          </div>
          <div class="meta-item">
            <dt>结束时间</dt>
            <dd>{{ formatDateTime(runDetail.finishedAt) }}</dd>
          </div>
          <div class="meta-item">
            <dt>traceId</dt>
            <dd class="mono break-all">{{ runDetail.traceId || '—' }}</dd>
          </div>
        </dl>

        <section class="drawer-section">
          <h4>输入</h4>
          <JsonBlock :value="runDetail.input" empty-text="无输入" />
        </section>

        <section class="drawer-section">
          <h4>输出</h4>
          <JsonBlock :value="runDetail.output" empty-text="暂无输出" />
        </section>

        <section class="drawer-section">
          <h4>节点步骤</h4>
          <el-table :data="runSteps" size="small" class="step-table">
            <el-table-column label="序号" width="64">
              <template #default="{ row }">{{ row.seq }}</template>
            </el-table-column>
            <el-table-column prop="nodeName" label="节点" min-width="130">
              <template #default="{ row }">
                <span class="mono">{{ row.nodeName }}</span>
              </template>
            </el-table-column>
            <el-table-column label="类型" width="104">
              <template #default="{ row }">
                <span class="muted-text">{{ row.nodeType || '—' }}</span>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="92">
              <template #default="{ row }">
                <EnumTag kind="runStatus" :value="row.status" />
              </template>
            </el-table-column>
            <el-table-column label="耗时" width="88">
              <template #default="{ row }">{{ formatDurationMs(row.durationMs) }}</template>
            </el-table-column>
            <el-table-column label="token" width="80">
              <template #default="{ row }">{{ row.tokenUsage ?? '—' }}</template>
            </el-table-column>
            <el-table-column label="错误" min-width="150">
              <template #default="{ row }">
                <span :class="row.errorMessage ? 'step-error' : 'muted-text'">
                  {{ row.errorMessage || '—' }}
                </span>
              </template>
            </el-table-column>

            <template #empty>
              <el-empty description="暂无节点步骤" :image-size="56" />
            </template>
          </el-table>
        </section>
      </template>

      <el-empty v-else-if="!runDetailLoading" description="暂无详情" :image-size="64" />
    </div>
  </el-drawer>

  <el-dialog
    v-model="createDialogVisible"
    title="新建工作流"
    width="560px"
    :close-on-click-modal="false"
    @closed="resetCreateForm"
  >
    <el-form
      ref="createFormRef"
      :model="createForm"
      :rules="createRules"
      label-width="88px"
      @submit.prevent
    >
      <el-form-item label="编码" prop="code">
        <el-input
          v-model="createForm.code"
          maxlength="64"
          show-word-limit
          placeholder="如 it_chat_2026"
          autocomplete="off"
        />
      </el-form-item>
      <el-form-item label="名称" prop="name">
        <el-input
          v-model="createForm.name"
          maxlength="128"
          show-word-limit
          placeholder="请输入工作流名称"
        />
      </el-form-item>
      <el-form-item label="描述" prop="description">
        <el-input
          v-model="createForm.description"
          type="textarea"
          :rows="3"
          maxlength="500"
          show-word-limit
          placeholder="简要说明工作流的用途（可留空）"
        />
      </el-form-item>
      <el-form-item label="模板" prop="template">
        <div class="template-field">
          <el-radio-group v-model="createForm.template">
            <el-radio value="CHAT" border>CHAT 知识问答</el-radio>
            <el-radio value="TRIAGE" border>TRIAGE 工单分诊</el-radio>
          </el-radio-group>
          <p class="form-tip">
            CHAT：意图识别 → 知识检索 / 工单上下文 → 回答汇总，适合 IT 知识问答。
            TRIAGE：分诊意图 → 知识检索 → 结构化分类，适合工单类型与优先级建议。
          </p>
        </div>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="createDialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="creating" @click="submitCreate">创建</el-button>
    </template>
  </el-dialog>

  <el-dialog
    v-model="editDialogVisible"
    title="编辑工作流"
    width="520px"
    :close-on-click-modal="false"
  >
    <el-form
      ref="editFormRef"
      :model="editForm"
      :rules="editRules"
      label-width="96px"
      @submit.prevent
    >
      <el-form-item label="名称" prop="name">
        <el-input v-model="editForm.name" maxlength="128" show-word-limit />
      </el-form-item>
      <el-form-item label="描述" prop="description">
        <el-input
          v-model="editForm.description"
          type="textarea"
          :rows="3"
          maxlength="500"
          show-word-limit
        />
      </el-form-item>
      <el-form-item label="超时（秒）" prop="timeoutSeconds">
        <el-input-number
          v-model="editForm.timeoutSeconds"
          :min="10"
          :max="600"
          :precision="0"
          class="w-160"
        />
      </el-form-item>
      <el-form-item label="最大重试" prop="maxRetries">
        <el-input-number
          v-model="editForm.maxRetries"
          :min="0"
          :max="3"
          :precision="0"
          class="w-160"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="editDialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="savingWorkflow" @click="submitEdit">保存</el-button>
    </template>
  </el-dialog>

  <el-dialog
    v-model="triggerDialogVisible"
    title="触发运行"
    width="560px"
    :close-on-click-modal="false"
  >
    <el-form label-width="88px" @submit.prevent>
      <el-form-item label="工作流">
        <span class="trigger-target">
          {{ triggerWorkflow?.name }}
          <span class="mono muted-text">{{ triggerWorkflow?.code }}</span>
        </span>
      </el-form-item>
      <el-form-item label="输入 JSON">
        <div class="trigger-input">
          <el-input
            v-model="triggerInputText"
            type="textarea"
            :rows="8"
            placeholder='可留空，例如 {"question":"VPN 无法连接"}'
            @input="triggerInputError = ''"
          />
          <div class="trigger-tools">
            <el-button link type="primary" @click="fillSampleInput">填入示例</el-button>
            <span class="muted-text">留空表示不传输入；填写时必须为合法 JSON 对象</span>
          </div>
          <p v-if="triggerInputError" class="field-error">{{ triggerInputError }}</p>
        </div>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="triggerDialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="triggering" @click="submitTrigger">
        触发运行
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.panel {
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: var(--radius);
}

.runs-panel {
  margin-top: 16px;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 15px 17px;
  border-bottom: 1px solid var(--line);
}

.panel-head h3 {
  font-size: 12px;
  font-weight: 650;
}

.panel-head span {
  color: var(--muted);
  font-size: 10px;
}

.panel-body {
  padding: 14px 17px 10px;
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

.agent-table {
  width: 100%;
}

.run-table :deep(.el-table__row) {
  cursor: pointer;
}

.mono {
  font-family: 'JetBrains Mono', 'SFMono-Regular', Consolas, 'Liberation Mono', monospace;
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.cell-name {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.muted-text {
  color: var(--muted);
  font-size: 12px;
}

.break-all {
  word-break: break-all;
}

.row-actions {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 2px;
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

.w-160 {
  width: 160px;
}

.w-240 {
  width: 240px;
}

.w-360 {
  width: 360px;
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
  min-height: 120px;
}

.drawer-retry {
  align-self: flex-start;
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
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

.run-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--line);
}

.run-head-main {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.run-no {
  font-size: 13px;
  font-weight: 600;
}

.run-duration {
  color: var(--muted);
  font-size: 12px;
}

.run-error {
  margin-top: -4px;
}

.step-table {
  width: 100%;
}

.step-error {
  color: var(--danger);
  font-size: 12px;
  word-break: break-word;
}

/* ============================ 表单 ============================ */

.form-tip {
  margin: 6px 0 0;
  color: var(--muted);
  font-size: 11px;
  line-height: 1.6;
}

.template-field {
  width: 100%;
}

.trigger-target {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 8px;
  font-size: 13px;
}

.trigger-input {
  width: 100%;
}

.trigger-tools {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-top: 6px;
}

.field-error {
  margin: 6px 0 0;
  color: var(--danger);
  font-size: 11px;
}

@media (max-width: 960px) {
  .filter-form :deep(.filter-actions) {
    margin-left: 0;
  }

  .w-140,
  .w-240,
  .w-360 {
    width: 100%;
  }
}
</style>
