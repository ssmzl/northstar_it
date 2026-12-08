<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import type { LocationQueryValue } from 'vue-router'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'

import EnumTag from '@/components/common/EnumTag.vue'
import PageHeader from '@/components/common/PageHeader.vue'
import { errorMessageOf } from '@/api/error'
import { createTicket, fetchAssignees, fetchTickets } from '@/api/tickets'
import type { AssigneeVO, TicketCreatePayload, TicketListItemVO, TicketQuery } from '@/api/types'
import {
  PERMISSIONS,
  SLA_STATUS_OPTIONS,
  TICKET_PRIORITY_OPTIONS,
  TICKET_STATUS_OPTIONS,
  TICKET_TYPE_OPTIONS,
} from '@/constants/enums'
import { useAuthStore } from '@/stores/auth'
import { formatDateTime } from '@/utils/format'

type SortBy = 'createdAt' | 'updatedAt' | 'priority'
type SortOrder = 'asc' | 'desc'

const PAGE_SIZE_OPTIONS = [10, 20, 50]
const DEFAULT_PAGE_SIZE = 20
/** 操作列标识：行点击时需排除该列 */
const ACTION_COLUMN_LABEL = '操作'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const canCreate = computed(() => auth.has(PERMISSIONS.ticketCreate))
const canAssign = computed(() => auth.has(PERMISSIONS.ticketAssign))

/* ============================ 筛选条件 ============================ */

interface FilterState {
  keyword: string
  status: string
  type: string
  priority: string
  slaStatus: string
  assigneeId: number | undefined
  /** el-date-picker 使用 value-format，取到的是字符串数组 */
  dateRange: string[] | null
}

const filters = reactive<FilterState>({
  keyword: '',
  status: '',
  type: '',
  priority: '',
  slaStatus: '',
  assigneeId: undefined,
  dateRange: null,
})

/* ============================ 列表状态 ============================ */

const items = ref<TicketListItemVO[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(DEFAULT_PAGE_SIZE)
const sortBy = ref<SortBy>('createdAt')
const sortOrder = ref<SortOrder>('desc')
const loading = ref(false)
const loadError = ref('')

const hasActiveFilter = computed(
  () =>
    Boolean(filters.keyword.trim())
    || Boolean(filters.status)
    || Boolean(filters.type)
    || Boolean(filters.priority)
    || Boolean(filters.slaStatus)
    || Boolean(filters.assigneeId)
    || (filters.dateRange?.length ?? 0) === 2,
)

const emptyText = computed(() =>
  hasActiveFilter.value ? '没有符合筛选条件的工单' : '暂无工单数据',
)

/* ============================ URL query 同步 ============================ */

function queryText(value: LocationQueryValue | LocationQueryValue[] | undefined): string {
  if (Array.isArray(value)) {
    const first = value[0]
    return typeof first === 'string' ? first : ''
  }
  return typeof value === 'string' ? value : ''
}

function queryPositiveInt(
  value: LocationQueryValue | LocationQueryValue[] | undefined,
  fallback: number,
): number {
  const parsed = Number(queryText(value))
  return Number.isInteger(parsed) && parsed > 0 ? parsed : fallback
}

/** 从 URL 还原筛选、分页与排序，用于其他页面带 query 进入的场景 */
function applyRouteQuery() {
  const query = route.query
  filters.keyword = queryText(query.keyword)
  filters.status = queryText(query.status)
  filters.type = queryText(query.type)
  filters.priority = queryText(query.priority)
  filters.slaStatus = queryText(query.slaStatus)

  const assigneeId = queryPositiveInt(query.assigneeId, 0)
  filters.assigneeId = assigneeId > 0 ? assigneeId : undefined

  const createdFrom = queryText(query.createdFrom)
  const createdTo = queryText(query.createdTo)
  filters.dateRange = createdFrom && createdTo ? [createdFrom, createdTo] : null

  pageNum.value = queryPositiveInt(query.pageNum, 1)
  const size = queryPositiveInt(query.pageSize, DEFAULT_PAGE_SIZE)
  pageSize.value = PAGE_SIZE_OPTIONS.includes(size) ? size : DEFAULT_PAGE_SIZE

  const sort = queryText(query.sortBy)
  sortBy.value = sort === 'updatedAt' || sort === 'priority' ? sort : 'createdAt'
  sortOrder.value = queryText(query.sortOrder) === 'asc' ? 'asc' : 'desc'
}

/** 只写入非默认值，保持地址栏简洁 */
function currentQueryRecord(): Record<string, string> {
  const query: Record<string, string> = {}
  const keyword = filters.keyword.trim()
  if (keyword) {
    query.keyword = keyword
  }
  if (filters.status) {
    query.status = filters.status
  }
  if (filters.type) {
    query.type = filters.type
  }
  if (filters.priority) {
    query.priority = filters.priority
  }
  if (filters.slaStatus) {
    query.slaStatus = filters.slaStatus
  }
  if (filters.assigneeId) {
    query.assigneeId = String(filters.assigneeId)
  }
  if (filters.dateRange && filters.dateRange.length === 2) {
    query.createdFrom = filters.dateRange[0]
    query.createdTo = filters.dateRange[1]
  }
  if (pageNum.value > 1) {
    query.pageNum = String(pageNum.value)
  }
  if (pageSize.value !== DEFAULT_PAGE_SIZE) {
    query.pageSize = String(pageSize.value)
  }
  if (sortBy.value !== 'createdAt') {
    query.sortBy = sortBy.value
  }
  if (sortOrder.value !== 'desc') {
    query.sortOrder = sortOrder.value
  }
  return query
}

/** 用 replace 更新 query（不新增历史栈）；返回地址是否真的发生变化 */
async function syncQueryToRoute(): Promise<boolean> {
  const query = currentQueryRecord()
  const target = router.resolve({ path: route.path, query }).fullPath
  if (target === route.fullPath) {
    return false
  }
  await router.replace({ path: route.path, query })
  return true
}

/** query 变化由 watch 触发加载；未变化时这里直接请求 */
async function applyQuery() {
  const changed = await syncQueryToRoute()
  if (!changed) {
    await loadTickets()
  }
}

/* ============================ 列表加载 ============================ */

function buildQuery(): TicketQuery {
  const query: TicketQuery = {
    pageNum: pageNum.value,
    pageSize: pageSize.value,
    sortBy: sortBy.value,
    sortOrder: sortOrder.value,
  }
  const keyword = filters.keyword.trim()
  if (keyword) {
    query.keyword = keyword
  }
  if (filters.status) {
    query.status = filters.status
  }
  if (filters.type) {
    query.type = filters.type
  }
  if (filters.priority) {
    query.priority = filters.priority
  }
  if (filters.slaStatus) {
    query.slaStatus = filters.slaStatus
  }
  if (filters.assigneeId) {
    query.assigneeId = filters.assigneeId
  }
  if (filters.dateRange && filters.dateRange.length === 2) {
    query.createdFrom = filters.dateRange[0]
    query.createdTo = filters.dateRange[1]
  }
  return query
}

/** 请求序号：过滤条件快速切换时丢弃过期响应 */
let loadSeq = 0

async function loadTickets() {
  const seq = ++loadSeq
  loading.value = true
  loadError.value = ''
  try {
    const page = await fetchTickets(buildQuery())
    if (seq !== loadSeq) {
      return
    }
    items.value = page.list ?? []
    total.value = page.total ?? 0
    pageNum.value = page.pageNum ?? pageNum.value
    pageSize.value = page.pageSize ?? pageSize.value
  } catch (error) {
    if (seq !== loadSeq) {
      return
    }
    items.value = []
    total.value = 0
    loadError.value = errorMessageOf(error, '工单列表加载失败，请稍后重试')
  } finally {
    if (seq === loadSeq) {
      loading.value = false
    }
  }
}

function handleSearch() {
  pageNum.value = 1
  void applyQuery()
}

function handleReset() {
  filters.keyword = ''
  filters.status = ''
  filters.type = ''
  filters.priority = ''
  filters.slaStatus = ''
  filters.assigneeId = undefined
  filters.dateRange = null
  sortBy.value = 'createdAt'
  sortOrder.value = 'desc'
  pageNum.value = 1
  void applyQuery()
}

function handleSortChange(payload: { prop: string | null; order: string | null }) {
  if (!payload.prop || !payload.order) {
    sortBy.value = 'createdAt'
    sortOrder.value = 'desc'
  } else if (payload.prop === 'updatedAt') {
    sortBy.value = 'updatedAt'
  } else if (payload.prop === 'priority') {
    sortBy.value = 'priority'
  } else {
    sortBy.value = 'createdAt'
  }
  if (payload.prop && payload.order) {
    sortOrder.value = payload.order === 'ascending' ? 'asc' : 'desc'
  }
  pageNum.value = 1
  void applyQuery()
}

function handlePageChange(next: number) {
  if (next === pageNum.value) {
    return
  }
  pageNum.value = next
  void applyQuery()
}

function handleSizeChange(size: number) {
  pageSize.value = size
  pageNum.value = 1
  void applyQuery()
}

function handleRowClick(row: TicketListItemVO, column: { label?: string } | null) {
  // 操作列只响应自身按钮，避免点击单元格空白处误跳转
  if (column?.label === ACTION_COLUMN_LABEL) {
    return
  }
  void router.push(`/tickets/${row.id}`)
}

/* ============================ 可选处理人 ============================ */

const assignees = ref<AssigneeVO[]>([])
const assigneeLoading = ref(false)

function assigneeLabel(item: AssigneeVO): string {
  const department = item.departmentName || '未设置部门'
  return `${item.name}（${department}，在办 ${item.activeTicketCount}）`
}

async function loadAssignees() {
  if (!canAssign.value) {
    return
  }
  assigneeLoading.value = true
  try {
    assignees.value = await fetchAssignees()
  } catch {
    // 处理人只是筛选辅助项，失败时保持空列表，不打断列表主流程
    assignees.value = []
  } finally {
    assigneeLoading.value = false
  }
}

/* ============================ 创建工单 ============================ */

const createDialogVisible = ref(false)
const creating = ref(false)
const createFormRef = ref<FormInstance>()

const createForm = reactive({
  title: '',
  description: '',
  type: '',
  priority: '',
})

const createRules: FormRules = {
  title: [
    { required: true, message: '请输入工单标题', trigger: 'blur' },
    { min: 10, max: 200, message: '标题长度需为 10-200 个字符', trigger: 'blur' },
  ],
  type: [{ required: true, message: '请选择工单类型', trigger: 'change' }],
  description: [
    { required: true, message: '请输入问题描述', trigger: 'blur' },
    { min: 10, max: 5000, message: '描述长度需为 10-5000 个字符', trigger: 'blur' },
  ],
}

function resetCreateForm() {
  createForm.title = ''
  createForm.description = ''
  createForm.type = ''
  createForm.priority = ''
  createFormRef.value?.clearValidate()
}

function openCreateDialog() {
  if (!canCreate.value) {
    ElMessage.warning('无创建工单权限')
    return
  }
  resetCreateForm()
  createDialogVisible.value = true
}

/** 清理 create=1 标记，避免刷新页面重复弹窗；随后的 query 变化会重新加载列表 */
async function consumeCreateQuery() {
  const query = { ...route.query }
  delete query.create
  await router.replace({ path: route.path, query })
  openCreateDialog()
}

async function submitCreate() {
  if (!createFormRef.value) {
    return
  }
  const valid = await createFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  creating.value = true
  try {
    const payload: TicketCreatePayload = {
      title: createForm.title.trim(),
      description: createForm.description.trim(),
      type: createForm.type,
    }
    if (createForm.priority) {
      payload.priority = createForm.priority
    }
    const created = await createTicket(payload)
    ElMessage.success(`工单创建成功：${created.ticketNo}`)
    createDialogVisible.value = false
    resetCreateForm()
    pageNum.value = 1
    await applyQuery()
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '创建工单失败，请稍后重试'))
  } finally {
    creating.value = false
  }
}

/* ============================ 生命周期 ============================ */

watch(
  () => route.query,
  () => {
    applyRouteQuery()
    if (queryText(route.query.create) === '1') {
      void consumeCreateQuery()
      return
    }
    void loadTickets()
  },
  { immediate: true },
)

onMounted(() => {
  void loadAssignees()
})
</script>

<template>
  <PageHeader
    eyebrow="SERVICE OPERATIONS"
    title="工单管理"
    sub="统一受理、分派和跟踪企业 IT 服务请求。"
  >
    <template #actions>
      <el-button v-if="canCreate" type="primary" @click="openCreateDialog">
        <el-icon><Plus /></el-icon>
        创建工单
      </el-button>
    </template>
  </PageHeader>

  <section class="panel filter-panel">
    <el-form class="filter-form" :inline="true" @submit.prevent>
      <el-form-item label="关键字">
        <el-input
          v-model="filters.keyword"
          class="w-220"
          placeholder="工单号 / 标题"
          clearable
          @keyup.enter="handleSearch"
        />
      </el-form-item>
      <el-form-item label="状态">
        <el-select v-model="filters.status" class="w-140" placeholder="全部状态" clearable>
          <el-option
            v-for="option in TICKET_STATUS_OPTIONS"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="类型">
        <el-select v-model="filters.type" class="w-140" placeholder="全部类型" clearable>
          <el-option
            v-for="option in TICKET_TYPE_OPTIONS"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="优先级">
        <el-select v-model="filters.priority" class="w-120" placeholder="全部优先级" clearable>
          <el-option
            v-for="option in TICKET_PRIORITY_OPTIONS"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="SLA">
        <el-select v-model="filters.slaStatus" class="w-120" placeholder="全部 SLA" clearable>
          <el-option
            v-for="option in SLA_STATUS_OPTIONS"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="创建时间">
        <el-date-picker
          v-model="filters.dateRange"
          type="datetimerange"
          value-format="YYYY-MM-DD HH:mm:ss"
          range-separator="至"
          start-placeholder="开始时间"
          end-placeholder="结束时间"
          class="w-360"
        />
      </el-form-item>
      <el-form-item v-if="canAssign" label="处理人">
        <el-select
          v-model="filters.assigneeId"
          class="w-240"
          placeholder="全部处理人"
          clearable
          filterable
          :loading="assigneeLoading"
        >
          <el-option
            v-for="item in assignees"
            :key="item.id"
            :label="assigneeLabel(item)"
            :value="item.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item class="filter-actions">
        <el-button type="primary" @click="handleSearch">查询</el-button>
        <el-button @click="handleReset">重置</el-button>
      </el-form-item>
    </el-form>
  </section>

  <section class="panel">
    <header class="panel-head">
      <h3>工单列表</h3>
      <span>共 {{ total }} 条</span>
    </header>

    <div class="panel-body">
      <div v-if="loadError" class="list-error">
        <el-alert :title="loadError" type="error" :closable="false" show-icon />
        <el-button class="list-error-retry" @click="loadTickets">重试</el-button>
      </div>

      <el-table
        v-loading="loading"
        :data="items"
        row-key="id"
        class="ticket-table"
        @row-click="handleRowClick"
        @sort-change="handleSortChange"
      >
        <el-table-column prop="ticketNo" label="工单号" width="148">
          <template #default="{ row }">
            <span class="ticket-no">{{ row.ticketNo }}</span>
          </template>
        </el-table-column>
        <el-table-column label="标题" min-width="240">
          <template #default="{ row }">
            <span class="ticket-title" :title="row.title">{{ row.title }}</span>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="108">
          <template #default="{ row }">
            <EnumTag kind="ticketType" :value="row.type" />
          </template>
        </el-table-column>
        <el-table-column prop="priority" label="优先级" width="92" sortable="custom">
          <template #default="{ row }">
            <EnumTag kind="ticketPriority" :value="row.priority" />
          </template>
        </el-table-column>
        <el-table-column label="状态" width="126">
          <template #default="{ row }">
            <EnumTag kind="ticketStatus" :value="row.status" />
          </template>
        </el-table-column>
        <el-table-column label="申请人" width="110">
          <template #default="{ row }">{{ row.applicantName || '—' }}</template>
        </el-table-column>
        <el-table-column label="处理人" width="110">
          <template #default="{ row }">{{ row.assigneeName || '—' }}</template>
        </el-table-column>
        <el-table-column label="部门" width="130">
          <template #default="{ row }">{{ row.departmentName || '—' }}</template>
        </el-table-column>
        <el-table-column label="SLA" width="96">
          <template #default="{ row }">
            <EnumTag kind="slaStatus" :value="row.slaStatus" />
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="创建时间" width="168" sortable="custom">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column prop="updatedAt" label="更新时间" width="168" sortable="custom">
          <template #default="{ row }">{{ formatDateTime(row.updatedAt) }}</template>
        </el-table-column>
        <el-table-column :label="ACTION_COLUMN_LABEL" width="82" fixed="right">
          <template #default="{ row }">
            <span class="row-actions" @click.stop>
              <el-button link type="primary" @click="router.push(`/tickets/${row.id}`)">
                详情
              </el-button>
            </span>
          </template>
        </el-table-column>

        <template #empty>
          <el-empty :description="emptyText" :image-size="72" />
        </template>
      </el-table>

      <div v-if="total > 0" class="pager">
        <el-pagination
          :current-page="pageNum"
          :page-size="pageSize"
          :page-sizes="PAGE_SIZE_OPTIONS"
          :total="total"
          background
          layout="total, sizes, prev, pager, next, jumper"
          @current-change="handlePageChange"
          @size-change="handleSizeChange"
        />
      </div>
    </div>
  </section>

  <el-dialog
    v-model="createDialogVisible"
    title="创建工单"
    width="560px"
    :close-on-click-modal="false"
    @closed="resetCreateForm"
  >
    <el-form
      ref="createFormRef"
      :model="createForm"
      :rules="createRules"
      label-width="72px"
      @submit.prevent
    >
      <el-form-item label="标题" prop="title">
        <el-input
          v-model="createForm.title"
          maxlength="200"
          show-word-limit
          placeholder="简要描述遇到的问题（10-200 字）"
        />
      </el-form-item>
      <el-form-item label="类型" prop="type">
        <el-select v-model="createForm.type" placeholder="请选择工单类型" class="w-full">
          <el-option
            v-for="option in TICKET_TYPE_OPTIONS"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="优先级" prop="priority">
        <el-select
          v-model="createForm.priority"
          placeholder="默认由系统配置决定"
          clearable
          class="w-full"
        >
          <el-option
            v-for="option in TICKET_PRIORITY_OPTIONS"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="描述" prop="description">
        <el-input
          v-model="createForm.description"
          type="textarea"
          :rows="6"
          maxlength="5000"
          show-word-limit
          placeholder="请描述现象、影响范围和已尝试的处理方式（10-5000 字）"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="createDialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="creating" @click="submitCreate">提交</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.panel {
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: var(--radius);
}

.filter-panel {
  padding: 16px 17px 0;
  margin-bottom: 16px;
}

.filter-form {
  display: flex;
  flex-wrap: wrap;
  gap: 0 4px;
}

.filter-form :deep(.el-form-item) {
  margin: 0 12px 14px 0;
}

.filter-form :deep(.filter-actions) {
  margin-left: auto;
}

.w-120 {
  width: 120px;
}

.w-140 {
  width: 140px;
}

.w-220 {
  width: 220px;
}

.w-240 {
  width: 240px;
}

.w-360 {
  width: 360px;
}

.w-full {
  width: 100%;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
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
  padding: 14px 17px 6px;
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

.ticket-table {
  width: 100%;
}

.ticket-table :deep(.el-table__row) {
  cursor: pointer;
}

.ticket-no {
  color: var(--brand-dark);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.ticket-title {
  display: block;
  overflow: hidden;
  color: var(--ink);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.row-actions {
  display: inline-flex;
}

.pager {
  display: flex;
  justify-content: flex-end;
  padding: 12px 0 10px;
}

@media (max-width: 960px) {
  .filter-form :deep(.filter-actions) {
    margin-left: 0;
  }

  .w-220,
  .w-240,
  .w-360 {
    width: 100%;
  }
}
</style>
