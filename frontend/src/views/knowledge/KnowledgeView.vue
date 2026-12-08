<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { FormInstance, FormRules, UploadFile, UploadInstance, UploadRawFile } from 'element-plus'
import { Delete, Edit, Plus, Search, UploadFilled } from '@element-plus/icons-vue'

import EnumTag from '@/components/common/EnumTag.vue'
import PageHeader from '@/components/common/PageHeader.vue'
import { errorMessageOf } from '@/api/error'
import {
  createCategory,
  deleteCategory,
  deleteDocument,
  fetchCategoryTree,
  fetchDocument,
  fetchDocuments,
  reparseDocument,
  searchKnowledge,
  setDocumentEnabled,
  updateCategory,
  updateDocument,
  uploadDocument,
} from '@/api/knowledge'
import type {
  KnowledgeCategoryNodeVO,
  KnowledgeDocumentDetailVO,
  KnowledgeDocumentListItemVO,
  KnowledgeDocumentQuery,
  KnowledgeSearchItemVO,
} from '@/api/types'
import { PARSE_STATUS_OPTIONS, PERMISSIONS } from '@/constants/enums'
import { useAuthStore } from '@/stores/auth'
import { formatDateTime, formatFileSize } from '@/utils/format'

const PAGE_SIZE_OPTIONS = [10, 20, 50]
const DEFAULT_PAGE_SIZE = 20
/** 解析轮询：每 2 秒一次，最多 30 次（约 60 秒） */
const POLL_INTERVAL = 2000
const POLL_MAX_TIMES = 30
/** 上传白名单与大小上限：与后端保持一致，前端仅做提前拦截 */
const ALLOWED_EXTENSIONS = ['pdf', 'docx', 'txt', 'md']
const MAX_FILE_SIZE = 20 * 1024 * 1024
/** 检索片段超过该长度时提供展开/收起 */
const SNIPPET_EXPAND_LENGTH = 120
/** 根节点伪 ID：仅前端使用，不代表真实分类 */
const ALL_CATEGORY_ID = 0

const TREE_PROPS = { label: 'name', children: 'children' }

const CATEGORY_STATUS_OPTIONS = [
  { value: 1, label: '启用' },
  { value: 0, label: '停用' },
]

const ENABLED_FILTER_OPTIONS = [
  { value: '1', label: '启用' },
  { value: '0', label: '停用' },
]

const auth = useAuthStore()

const canManageDocument = computed(() => auth.has(PERMISSIONS.knowledgeDocumentManage))
const canManageCategory = computed(() => auth.has(PERMISSIONS.knowledgeCategoryManage))
const canSearch = computed(() => auth.has(PERMISSIONS.knowledgeSearch))

/* ============================ 分类树 ============================ */

const categories = ref<KnowledgeCategoryNodeVO[]>([])
const categoryLoading = ref(false)
const categoryError = ref('')

/** 分类 id → 分类节点：用于名称展示与存在性校验 */
const categoryMap = computed(() => {
  const map = new Map<number, KnowledgeCategoryNodeVO>()
  const walk = (nodes: KnowledgeCategoryNodeVO[]) => {
    nodes.forEach((node) => {
      map.set(node.id, node)
      if (node.children?.length) {
        walk(node.children)
      }
    })
  }
  walk(categories.value)
  return map
})

/** 树数据：前置一个「全部分类」根节点，点击即清空分类筛选 */
const treeData = computed<KnowledgeCategoryNodeVO[]>(() => [
  {
    id: ALL_CATEGORY_ID,
    parentId: ALL_CATEGORY_ID,
    name: '全部分类',
    code: 'ALL',
    sort: 0,
    status: 1,
    children: categories.value,
  },
])

const selectedCategoryId = ref<number | null>(null)

const selectedCategoryName = computed(() =>
  selectedCategoryId.value === null ? '' : categoryMap.value.get(selectedCategoryId.value)?.name ?? '',
)

function categoryNameOf(categoryId: number | null | undefined): string {
  if (categoryId === null || categoryId === undefined || categoryId === ALL_CATEGORY_ID) {
    return '—'
  }
  return categoryMap.value.get(categoryId)?.name ?? `#${categoryId}`
}

function isSelectedCategory(data: KnowledgeCategoryNodeVO): boolean {
  if (data.id === ALL_CATEGORY_ID) {
    return selectedCategoryId.value === null
  }
  return selectedCategoryId.value === data.id
}

async function loadCategories() {
  categoryLoading.value = true
  categoryError.value = ''
  try {
    categories.value = (await fetchCategoryTree()) ?? []
    // 选中的分类可能已被删除或停用，刷新后需要校正
    if (selectedCategoryId.value !== null && !categoryMap.value.has(selectedCategoryId.value)) {
      selectedCategoryId.value = null
    }
  } catch (error) {
    categories.value = []
    categoryError.value = errorMessageOf(error, '分类树加载失败，请稍后重试')
  } finally {
    categoryLoading.value = false
  }
}

function handleCategoryClick(data: KnowledgeCategoryNodeVO) {
  const next = data.id === ALL_CATEGORY_ID ? null : data.id
  if (next === selectedCategoryId.value) {
    return
  }
  selectedCategoryId.value = next
}

function clearCategoryFilter() {
  selectedCategoryId.value = null
}

/* ============================ 分类维护弹窗 ============================ */

type CategoryMode = 'create' | 'edit'

const categoryDialogVisible = ref(false)
const categorySubmitting = ref(false)
const categoryMode = ref<CategoryMode>('create')
const categoryEditingId = ref<number | null>(null)
const categoryParentId = ref(ALL_CATEGORY_ID)
const categoryFormRef = ref<FormInstance>()

const categoryForm = reactive({
  name: '',
  code: '',
  sort: 0,
  status: 1,
})

const categoryRules: FormRules = {
  name: [
    { required: true, message: '请输入分类名称', trigger: 'blur' },
    { max: 64, message: '分类名称不超过 64 个字符', trigger: 'blur' },
  ],
  code: [
    { required: true, message: '请输入分类编码', trigger: 'blur' },
    { max: 64, message: '分类编码不超过 64 个字符', trigger: 'blur' },
  ],
}

const categoryDialogTitle = computed(() => {
  if (categoryMode.value === 'edit') {
    return '编辑分类'
  }
  return categoryParentId.value === ALL_CATEGORY_ID ? '新增根分类' : '新增子分类'
})

/** 父分类只读展示：根分类显示「根分类」，子分类显示父级名称 */
const categoryParentLabel = computed(() => {
  if (categoryParentId.value === ALL_CATEGORY_ID) {
    return '根分类'
  }
  return categoryMap.value.get(categoryParentId.value)?.name ?? `#${categoryParentId.value}`
})

function resetCategoryForm() {
  categoryForm.name = ''
  categoryForm.code = ''
  categoryForm.sort = 0
  categoryForm.status = 1
  categoryEditingId.value = null
  categoryFormRef.value?.clearValidate()
}

function openCreateRoot() {
  categoryMode.value = 'create'
  categoryParentId.value = ALL_CATEGORY_ID
  resetCategoryForm()
  categoryDialogVisible.value = true
}

function openCreateChild(parent: KnowledgeCategoryNodeVO) {
  categoryMode.value = 'create'
  categoryParentId.value = parent.id
  resetCategoryForm()
  categoryDialogVisible.value = true
}

function openEditCategory(node: KnowledgeCategoryNodeVO) {
  categoryMode.value = 'edit'
  categoryEditingId.value = node.id
  categoryParentId.value = node.parentId ?? ALL_CATEGORY_ID
  categoryForm.name = node.name
  categoryForm.code = node.code
  categoryForm.sort = node.sort ?? 0
  categoryForm.status = node.status ?? 1
  categoryFormRef.value?.clearValidate()
  categoryDialogVisible.value = true
}

async function submitCategory() {
  if (!categoryFormRef.value || categorySubmitting.value) {
    return
  }
  const valid = await categoryFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  categorySubmitting.value = true
  const payload = {
    name: categoryForm.name.trim(),
    code: categoryForm.code.trim(),
    parentId: categoryParentId.value,
    sort: categoryForm.sort ?? 0,
    status: categoryForm.status,
  }
  try {
    if (categoryMode.value === 'edit' && categoryEditingId.value !== null) {
      await updateCategory(categoryEditingId.value, payload)
      ElMessage.success('分类已更新')
    } else {
      await createCategory(payload)
      ElMessage.success('分类已创建')
    }
    categoryDialogVisible.value = false
    await Promise.all([loadCategories(), loadDocuments()])
  } catch (error) {
    // 失败（如编码重复 42201）时展示后端 message，不修改本地树
    ElMessage.error(errorMessageOf(error, '保存分类失败，请稍后重试'))
  } finally {
    categorySubmitting.value = false
  }
}

async function handleDeleteCategory(node: KnowledgeCategoryNodeVO) {
  try {
    await ElMessageBox.confirm(
      `删除分类「${node.name}」后不可恢复，其下的文档与子分类可能受影响。确定继续？`,
      '删除分类',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteCategory(node.id)
    ElMessage.success('分类已删除')
    await Promise.all([loadCategories(), loadDocuments()])
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '删除分类失败，请稍后重试'))
  }
}

/* ============================ 文档列表 ============================ */

interface DocumentFilterState {
  keyword: string
  parseStatus: string
  /** '' 表示不限；'1' 启用 / '0' 停用 */
  enabled: string
}

const filters = reactive<DocumentFilterState>({
  keyword: '',
  parseStatus: '',
  enabled: '',
})

const documents = ref<KnowledgeDocumentListItemVO[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(DEFAULT_PAGE_SIZE)
const loading = ref(false)
const loadError = ref('')

/** 请求序号：快速切换筛选时丢弃过期响应 */
let loadSeq = 0

const hasActiveFilter = computed(
  () =>
    Boolean(filters.keyword.trim())
    || Boolean(filters.parseStatus)
    || Boolean(filters.enabled)
    || selectedCategoryId.value !== null,
)

const emptyText = computed(() =>
  hasActiveFilter.value ? '没有符合筛选条件的文档' : '暂无知识文档，请先上传',
)

function buildQuery(): KnowledgeDocumentQuery {
  const query: KnowledgeDocumentQuery = {
    pageNum: pageNum.value,
    pageSize: pageSize.value,
  }
  const keyword = filters.keyword.trim()
  if (keyword) {
    query.keyword = keyword
  }
  if (selectedCategoryId.value !== null) {
    query.categoryId = selectedCategoryId.value
  }
  if (filters.parseStatus) {
    query.parseStatus = filters.parseStatus
  }
  if (filters.enabled) {
    query.enabled = filters.enabled === '1'
  }
  return query
}

async function loadDocuments() {
  const seq = ++loadSeq
  loading.value = true
  loadError.value = ''
  try {
    const page = await fetchDocuments(buildQuery())
    if (seq !== loadSeq) {
      return
    }
    documents.value = page.list ?? []
    total.value = page.total ?? 0
    pageNum.value = page.pageNum ?? pageNum.value
    pageSize.value = page.pageSize ?? pageSize.value
  } catch (error) {
    if (seq !== loadSeq) {
      return
    }
    documents.value = []
    total.value = 0
    loadError.value = errorMessageOf(error, '文档列表加载失败，请稍后重试')
  } finally {
    if (seq === loadSeq) {
      loading.value = false
    }
  }
}

function handleSearch() {
  pageNum.value = 1
  void loadDocuments()
}

function handleReset() {
  // 分类变化由 watch 触发加载，避免重复请求
  const categoryChanged = selectedCategoryId.value !== null
  filters.keyword = ''
  filters.parseStatus = ''
  filters.enabled = ''
  selectedCategoryId.value = null
  pageNum.value = 1
  if (!categoryChanged) {
    void loadDocuments()
  }
}

function handlePageChange(next: number) {
  if (next === pageNum.value) {
    return
  }
  pageNum.value = next
  void loadDocuments()
}

function handleSizeChange(size: number) {
  pageSize.value = size
  pageNum.value = 1
  void loadDocuments()
}

/** 删除后若当前页已空，回退一页，避免停留在空页 */
async function reloadAfterDelete() {
  if (documents.value.length === 1 && pageNum.value > 1) {
    pageNum.value -= 1
  }
  await loadDocuments()
}

function docTypeLabel(docType: string): string {
  const text = (docType ?? '').replace(/^\./, '').trim()
  return text ? text.toUpperCase() : '—'
}

/** 切片数：后端未解析完成时可能为 null */
function chunkText(value: number | null | undefined): string {
  return typeof value === 'number' && Number.isFinite(value) ? String(value) : '—'
}

/** el-table 插槽的 row 类型为 DefaultRow，这里显式收窄为文档行类型 */
function asDoc(row: Record<PropertyKey, any>): KnowledgeDocumentListItemVO {
  return row as KnowledgeDocumentListItemVO
}

/* ============================ 解析状态轮询 ============================ */

/** 正在轮询的文档 id：用于表格中显示「解析中」标签 */
const pollingIds = ref<number[]>([])
const pollTimers = new Map<number, ReturnType<typeof setTimeout>>()
const pollCounts = new Map<number, number>()

function isPolling(id: number): boolean {
  return pollingIds.value.includes(id)
}

function stopPolling(id: number) {
  const timer = pollTimers.get(id)
  if (timer !== undefined) {
    clearTimeout(timer)
    pollTimers.delete(id)
  }
  pollCounts.delete(id)
  pollingIds.value = pollingIds.value.filter((item) => item !== id)
}

function stopAllPolling() {
  Array.from(pollTimers.keys()).forEach((id) => stopPolling(id))
  pollingIds.value = []
  pollCounts.clear()
}

function schedulePollTick(id: number) {
  const timer = setTimeout(() => {
    void pollDocumentOnce(id)
  }, POLL_INTERVAL)
  pollTimers.set(id, timer)
}

/** 单次轮询：PARSED / FAILED 或超过上限后停止并刷新列表 */
async function pollDocumentOnce(id: number) {
  pollTimers.delete(id)
  if (!pollingIds.value.includes(id)) {
    return
  }
  const count = (pollCounts.get(id) ?? 0) + 1
  pollCounts.set(id, count)

  let parseStatus = ''
  let parseError = ''
  try {
    const detail = await fetchDocument(id)
    parseStatus = detail.parseStatus
    parseError = detail.parseError ?? ''
  } catch {
    // 单次详情查询失败不终止轮询，交由次数上限兜底
    parseStatus = ''
  }

  if (parseStatus === 'PARSED' || parseStatus === 'FAILED') {
    stopPolling(id)
    await loadDocuments()
    if (parseStatus === 'FAILED') {
      ElMessage.error(parseError || '文档解析失败，请检查文件内容后重新解析')
    } else {
      ElMessage.success('文档解析完成')
    }
    return
  }

  if (count >= POLL_MAX_TIMES) {
    stopPolling(id)
    await loadDocuments()
    ElMessage.warning('解析时间较长，可稍后刷新')
    return
  }

  schedulePollTick(id)
}

function startPolling(id: number) {
  stopPolling(id)
  pollingIds.value = [...pollingIds.value, id]
  pollCounts.set(id, 0)
  schedulePollTick(id)
}

onBeforeUnmount(() => {
  stopAllPolling()
})

/* ============================ 上传文档 ============================ */

const uploadDialogVisible = ref(false)
const uploading = ref(false)
const uploadFormRef = ref<FormInstance>()
const uploadRef = ref<UploadInstance>()
const uploadRawFile = ref<UploadRawFile | null>(null)

const uploadForm = reactive({
  title: '',
  categoryId: undefined as number | undefined,
})

const uploadRules: FormRules = {
  title: [
    { required: true, message: '请输入文档标题', trigger: 'blur' },
    { max: 200, message: '标题不超过 200 个字符', trigger: 'blur' },
  ],
}

function extensionOf(fileName: string): string {
  const index = fileName.lastIndexOf('.')
  return index >= 0 ? fileName.slice(index + 1).toLowerCase() : ''
}

function stripExtension(fileName: string): string {
  const index = fileName.lastIndexOf('.')
  return index > 0 ? fileName.slice(0, index) : fileName
}

function resetUploadFile() {
  uploadRawFile.value = null
  uploadRef.value?.clearFiles()
}

function resetUploadForm() {
  uploadForm.title = ''
  uploadForm.categoryId = undefined
  resetUploadFile()
  uploadFormRef.value?.clearValidate()
}

function openUploadDialog() {
  if (!canManageDocument.value) {
    ElMessage.warning('无文档管理权限')
    return
  }
  resetUploadForm()
  uploadDialogVisible.value = true
}

function handleFileChange(file: UploadFile) {
  const raw = file.raw
  if (!raw) {
    return
  }
  if (!ALLOWED_EXTENSIONS.includes(extensionOf(raw.name))) {
    ElMessage.error('仅支持 PDF、DOCX、TXT、Markdown 文件')
    resetUploadFile()
    return
  }
  if (raw.size > MAX_FILE_SIZE) {
    ElMessage.error('文件大小不能超过 20 MB')
    resetUploadFile()
    return
  }
  uploadRawFile.value = raw
  if (!uploadForm.title.trim()) {
    uploadForm.title = stripExtension(raw.name).slice(0, 200)
  }
}

function handleFileRemove() {
  uploadRawFile.value = null
}

function handleFileExceed() {
  ElMessage.warning('仅支持上传 1 个文件，请先移除已选文件')
}

async function submitUpload() {
  if (!uploadFormRef.value || uploading.value) {
    return
  }
  const valid = await uploadFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  const raw = uploadRawFile.value
  if (!raw) {
    ElMessage.warning('请选择要上传的文件')
    return
  }
  // 提交前再次校验，避免绕过选择阶段的拦截
  if (!ALLOWED_EXTENSIONS.includes(extensionOf(raw.name))) {
    ElMessage.error('仅支持 PDF、DOCX、TXT、Markdown 文件')
    return
  }
  if (raw.size > MAX_FILE_SIZE) {
    ElMessage.error('文件大小不能超过 20 MB')
    return
  }

  // 再次上传时清理旧定时器，避免多份轮询同时存在
  stopAllPolling()

  const formData = new FormData()
  formData.append('file', raw, raw.name)
  formData.append('title', uploadForm.title.trim())
  // 清空分类树下拉时可能得到空字符串，只提交有效数字 id
  if (typeof uploadForm.categoryId === 'number') {
    formData.append('categoryId', String(uploadForm.categoryId))
  }

  uploading.value = true
  try {
    const result = await uploadDocument(formData)
    ElMessage.success('已提交解析')
    uploadDialogVisible.value = false
    resetUploadForm()
    await loadDocuments()
    startPolling(result.id)
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '上传失败，请稍后重试'))
  } finally {
    uploading.value = false
  }
}

/* ============================ 文档详情 ============================ */

const detailVisible = ref(false)
const detailLoading = ref(false)
const detailError = ref('')
const detail = ref<KnowledgeDocumentDetailVO | null>(null)

async function loadDetail(id: number) {
  detailLoading.value = true
  detailError.value = ''
  try {
    detail.value = await fetchDocument(id)
  } catch (error) {
    detail.value = null
    detailError.value = errorMessageOf(error, '文档详情加载失败，请稍后重试')
  } finally {
    detailLoading.value = false
  }
}

function openDetail(row: KnowledgeDocumentListItemVO) {
  detail.value = null
  detailVisible.value = true
  void loadDetail(row.id)
}

/* ============================ 文档编辑 ============================ */

const editDialogVisible = ref(false)
const editSubmitting = ref(false)
const editFormRef = ref<FormInstance>()
const editDocumentId = ref<number | null>(null)

const editForm = reactive({
  title: '',
  categoryId: undefined as number | undefined,
})

const editRules: FormRules = {
  title: [
    { required: true, message: '请输入文档标题', trigger: 'blur' },
    { max: 200, message: '标题不超过 200 个字符', trigger: 'blur' },
  ],
}

function openEditDocument(row: KnowledgeDocumentListItemVO) {
  editDocumentId.value = row.id
  editForm.title = row.title
  editForm.categoryId = row.categoryId || undefined
  editFormRef.value?.clearValidate()
  editDialogVisible.value = true
}

async function submitEdit() {
  if (!editFormRef.value || editSubmitting.value || editDocumentId.value === null) {
    return
  }
  const valid = await editFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  editSubmitting.value = true
  try {
    const payload: { title: string; categoryId?: number } = { title: editForm.title.trim() }
    if (typeof editForm.categoryId === 'number') {
      payload.categoryId = editForm.categoryId
    }
    await updateDocument(editDocumentId.value, payload)
    ElMessage.success('文档已更新')
    editDialogVisible.value = false
    await loadDocuments()
    if (detail.value?.id === editDocumentId.value) {
      await loadDetail(editDocumentId.value)
    }
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '更新文档失败，请稍后重试'))
  } finally {
    editSubmitting.value = false
  }
}

/* ============================ 启停 / 重新解析 / 删除 ============================ */

/** 正在执行写操作的文档 id：用于按钮禁用与防重复提交 */
const busyDocIds = ref<number[]>([])

function isDocBusy(id: number): boolean {
  return busyDocIds.value.includes(id)
}

async function withDocBusy(id: number, task: () => Promise<void>) {
  if (busyDocIds.value.includes(id)) {
    return
  }
  busyDocIds.value = [...busyDocIds.value, id]
  try {
    await task()
  } finally {
    busyDocIds.value = busyDocIds.value.filter((item) => item !== id)
  }
}

async function handleToggleEnabled(row: KnowledgeDocumentListItemVO, value: string | number | boolean) {
  const next = Boolean(value)
  if (next === (row.enabled === 1)) {
    return
  }
  try {
    await ElMessageBox.confirm(
      next
        ? `确定启用文档「${row.title}」？启用后将重新参与 AI 知识检索。`
        : `确定停用文档「${row.title}」？停用后不再被 AI 检索引用。`,
      next ? '启用文档' : '停用文档',
      { type: 'warning', confirmButtonText: '确定', cancelButtonText: '取消' },
    )
  } catch {
    return
  }

  const previous = row.enabled
  // 乐观更新：失败时回滚开关
  row.enabled = next ? 1 : 0
  await withDocBusy(row.id, async () => {
    try {
      await setDocumentEnabled(row.id, next)
      ElMessage.success(next ? '文档已启用' : '文档已停用')
      await loadDocuments()
    } catch (error) {
      row.enabled = previous
      ElMessage.error(errorMessageOf(error, '修改启用状态失败，请稍后重试'))
    }
  })
}

async function handleReparse(row: KnowledgeDocumentListItemVO) {
  try {
    await ElMessageBox.confirm(
      `重新解析文档「${row.title}」会把版本号 +1，并重新切片、生成向量，期间检索结果可能短暂缺失。确定继续？`,
      '重新解析',
      { type: 'warning', confirmButtonText: '重新解析', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  await withDocBusy(row.id, async () => {
    try {
      await reparseDocument(row.id)
      ElMessage.success('已提交重新解析')
      await loadDocuments()
      startPolling(row.id)
    } catch (error) {
      ElMessage.error(errorMessageOf(error, '提交重新解析失败，请稍后重试'))
    }
  })
}

async function handleDeleteDocument(row: KnowledgeDocumentListItemVO) {
  try {
    await ElMessageBox.confirm(
      `删除文档「${row.title}」会同时清理其切片与向量数据，且不可恢复。确定继续？`,
      '删除文档',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  await withDocBusy(row.id, async () => {
    try {
      await deleteDocument(row.id)
      // 删除后该文档已不存在，立即停止其轮询
      stopPolling(row.id)
      ElMessage.success('文档已删除')
      if (detail.value?.id === row.id) {
        detailVisible.value = false
      }
      await reloadAfterDelete()
    } catch (error) {
      ElMessage.error(errorMessageOf(error, '删除文档失败，请稍后重试'))
    }
  })
}

/* ============================ 检索调试 ============================ */

const searchForm = reactive({
  query: '',
  topK: 5,
  categoryIds: [] as number[],
  scoreThreshold: 0.3,
})

const searchResults = ref<KnowledgeSearchItemVO[]>([])
const searching = ref(false)
const searched = ref(false)
const searchError = ref('')
const expandedKeys = ref<string[]>([])

const scoreThresholdText = computed(() => searchForm.scoreThreshold.toFixed(2))

function hitKey(item: KnowledgeSearchItemVO): string {
  return `${item.documentId}-${item.chunkIndex}`
}

function isSnippetExpanded(item: KnowledgeSearchItemVO): boolean {
  return expandedKeys.value.includes(hitKey(item))
}

function toggleSnippet(item: KnowledgeSearchItemVO) {
  const key = hitKey(item)
  expandedKeys.value = isSnippetExpanded(item)
    ? expandedKeys.value.filter((item2) => item2 !== key)
    : [...expandedKeys.value, key]
}

function needsExpand(snippet: string): boolean {
  return (snippet ?? '').length > SNIPPET_EXPAND_LENGTH
}

async function submitSearch() {
  if (searching.value) {
    return
  }
  const query = searchForm.query.trim()
  if (!query) {
    ElMessage.warning('请输入检索内容')
    return
  }
  searching.value = true
  searchError.value = ''
  try {
    const result = await searchKnowledge({
      query,
      topK: searchForm.topK,
      categoryIds: searchForm.categoryIds.length > 0 ? [...searchForm.categoryIds] : undefined,
      scoreThreshold: Number(searchForm.scoreThreshold.toFixed(2)),
    })
    searchResults.value = result.list ?? []
    searched.value = true
    expandedKeys.value = []
  } catch (error) {
    searchResults.value = []
    searched.value = true
    searchError.value = errorMessageOf(error, '检索失败，请稍后重试')
  } finally {
    searching.value = false
  }
}

/* ============================ 生命周期 ============================ */

watch(selectedCategoryId, () => {
  pageNum.value = 1
  void loadDocuments()
})

onMounted(() => {
  void loadCategories()
  void loadDocuments()
})
</script>

<template>
  <PageHeader
    eyebrow="KNOWLEDGE BASE"
    title="知识库"
    sub="上传与维护 IT 知识文档，供 AI 助手检索引用。"
  >
    <template #actions>
      <el-button v-if="canManageDocument" type="primary" @click="openUploadDialog">
        <el-icon><UploadFilled /></el-icon>
        上传文档
      </el-button>
    </template>
  </PageHeader>

  <div class="kb-layout">
    <section class="panel tree-panel">
      <header class="panel-head">
        <h3>知识分类</h3>
        <el-button
          v-if="canManageCategory"
          link
          type="primary"
          size="small"
          @click="openCreateRoot"
        >
          <el-icon><Plus /></el-icon>
          新增根分类
        </el-button>
      </header>

      <div v-loading="categoryLoading" class="tree-body">
        <div v-if="categoryError" class="tree-error">
          <p>{{ categoryError }}</p>
          <el-button link type="primary" size="small" @click="loadCategories">重试</el-button>
        </div>

        <el-tree
          v-else
          :data="treeData"
          node-key="id"
          :props="TREE_PROPS"
          :expand-on-click-node="false"
          default-expand-all
          @node-click="handleCategoryClick"
        >
          <template #default="{ data }">
            <span class="tree-node" :class="{ 'is-selected': isSelectedCategory(data) }">
              <span class="tree-node-name" :title="data.name">{{ data.name }}</span>
              <span
                v-if="canManageCategory && data.id !== ALL_CATEGORY_ID"
                class="tree-node-actions"
                @click.stop
              >
                <el-button link size="small" title="新增子分类" @click="openCreateChild(data)">
                  <el-icon><Plus /></el-icon>
                </el-button>
                <el-button link size="small" title="编辑" @click="openEditCategory(data)">
                  <el-icon><Edit /></el-icon>
                </el-button>
                <el-button link size="small" title="删除" @click="handleDeleteCategory(data)">
                  <el-icon><Delete /></el-icon>
                </el-button>
              </span>
            </span>
          </template>
        </el-tree>
      </div>
    </section>

    <section class="panel">
      <header class="panel-head">
        <h3>文档列表</h3>
        <span>共 {{ total }} 条</span>
      </header>

      <div class="filter-body">
        <el-form class="filter-form" :inline="true" @submit.prevent>
          <el-form-item label="关键字">
            <el-input
              v-model="filters.keyword"
              class="w-200"
              placeholder="标题 / 文件名"
              clearable
              @keyup.enter="handleSearch"
            />
          </el-form-item>
          <el-form-item label="所属分类">
            <span class="category-current">{{ selectedCategoryName || '全部分类' }}</span>
            <el-button
              v-if="selectedCategoryId !== null"
              link
              type="primary"
              size="small"
              @click="clearCategoryFilter"
            >
              清除
            </el-button>
          </el-form-item>
          <el-form-item label="解析状态">
            <el-select v-model="filters.parseStatus" class="w-130" placeholder="全部状态" clearable>
              <el-option
                v-for="option in PARSE_STATUS_OPTIONS"
                :key="option.value"
                :label="option.label"
                :value="option.value"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="启用状态">
            <el-select v-model="filters.enabled" class="w-110" placeholder="全部" clearable>
              <el-option
                v-for="option in ENABLED_FILTER_OPTIONS"
                :key="option.value"
                :label="option.label"
                :value="option.value"
              />
            </el-select>
          </el-form-item>
          <el-form-item class="filter-actions">
            <el-button type="primary" @click="handleSearch">查询</el-button>
            <el-button @click="handleReset">重置</el-button>
          </el-form-item>
        </el-form>
      </div>

      <div class="panel-body">
        <div v-if="loadError" class="list-error">
          <el-alert :title="loadError" type="error" :closable="false" show-icon />
          <el-button class="list-error-retry" @click="loadDocuments">重试</el-button>
        </div>

        <el-table v-loading="loading" :data="documents" row-key="id" class="doc-table">
          <el-table-column label="标题" min-width="200">
            <template #default="{ row }">
              <span class="doc-title" :title="row.originalName">{{ row.title }}</span>
            </template>
          </el-table-column>
          <el-table-column label="分类" width="126">
            <template #default="{ row }">{{ categoryNameOf(row.categoryId) }}</template>
          </el-table-column>
          <el-table-column label="类型" width="78">
            <template #default="{ row }">{{ docTypeLabel(row.docType) }}</template>
          </el-table-column>
          <el-table-column label="大小" width="96">
            <template #default="{ row }">{{ formatFileSize(row.fileSize) }}</template>
          </el-table-column>
          <el-table-column label="解析状态" width="112">
            <template #default="{ row }">
              <el-tag v-if="isPolling(row.id)" type="warning" size="small" disable-transitions>
                解析中
              </el-tag>
              <EnumTag v-else kind="parseStatus" :value="row.parseStatus" />
            </template>
          </el-table-column>
          <el-table-column label="切片数" width="86">
            <template #default="{ row }">{{ chunkText(row.chunkCount) }}</template>
          </el-table-column>
          <el-table-column label="启用" width="76">
            <template #default="{ row }">
              <el-switch
                v-if="canManageDocument"
                :model-value="row.enabled === 1"
                :loading="isDocBusy(row.id)"
                :disabled="isDocBusy(row.id)"
                @change="(value) => handleToggleEnabled(asDoc(row), value)"
              />
              <span v-else class="enabled-text">{{ row.enabled === 1 ? '启用' : '停用' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="版本" width="70">
            <template #default="{ row }">v{{ row.version }}</template>
          </el-table-column>
          <el-table-column label="上传时间" width="160">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="212" fixed="right">
            <template #default="{ row }">
              <span class="row-actions">
                <el-button link type="primary" size="small" @click="openDetail(asDoc(row))">
                  详情
                </el-button>
                <template v-if="canManageDocument">
                  <el-button
                    link
                    type="primary"
                    size="small"
                    :disabled="isDocBusy(row.id)"
                    @click="openEditDocument(asDoc(row))"
                  >
                    编辑
                  </el-button>
                  <el-button
                    link
                    type="primary"
                    size="small"
                    :disabled="isDocBusy(row.id)"
                    @click="handleReparse(asDoc(row))"
                  >
                    重新解析
                  </el-button>
                  <el-button
                    link
                    type="danger"
                    size="small"
                    :disabled="isDocBusy(row.id)"
                    @click="handleDeleteDocument(asDoc(row))"
                  >
                    删除
                  </el-button>
                </template>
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
            layout="total, sizes, prev, pager, next"
            @current-change="handlePageChange"
            @size-change="handleSizeChange"
          />
        </div>
      </div>
    </section>
  </div>

  <section v-if="canSearch" class="panel search-panel">
    <header class="panel-head">
      <h3>检索调试</h3>
      <span>直接调用检索接口，验证切片与向量入库效果</span>
    </header>

    <div class="panel-body search-body">
      <el-form label-width="96px" class="search-form" @submit.prevent>
        <el-form-item label="检索内容" required>
          <el-input
            v-model="searchForm.query"
            type="textarea"
            :rows="2"
            maxlength="500"
            show-word-limit
            placeholder="例如：VPN 连接失败如何处理"
          />
        </el-form-item>
        <el-form-item label="返回条数">
          <el-input-number v-model="searchForm.topK" :min="1" :max="20" :step="1" />
        </el-form-item>
        <el-form-item label="限定分类">
          <el-tree-select
            v-model="searchForm.categoryIds"
            class="w-full"
            :data="categories"
            node-key="id"
            :props="TREE_PROPS"
            multiple
            check-strictly
            clearable
            collapse-tags
            collapse-tags-tooltip
            placeholder="不限定分类"
          />
        </el-form-item>
        <el-form-item label="相似度阈值">
          <div class="slider-row">
            <el-slider v-model="searchForm.scoreThreshold" :min="0" :max="1" :step="0.05" />
            <span class="slider-value">{{ scoreThresholdText }}</span>
          </div>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="searching" @click="submitSearch">
            <el-icon><Search /></el-icon>
            检索
          </el-button>
        </el-form-item>
      </el-form>

      <div v-if="searchError" class="list-error">
        <el-alert :title="searchError" type="error" :closable="false" show-icon />
        <el-button class="list-error-retry" @click="submitSearch">重试</el-button>
      </div>

      <div v-if="!searched && !searchError" class="search-hint">
        输入问题后点击「检索」，结果按得分倒序展示。
      </div>

      <el-empty
        v-else-if="!searching && !searchError && searchResults.length === 0"
        description="未检索到相关内容"
        :image-size="72"
      />

      <div v-else class="hit-list">
        <article
          v-for="item in searchResults"
          :key="hitKey(item)"
          class="hit-item"
        >
          <header class="hit-head">
            <span class="hit-score">{{ item.score.toFixed(3) }}</span>
            <b class="hit-title">{{ item.documentTitle }}</b>
            <span class="hit-chunk">切片 #{{ item.chunkIndex }}</span>
          </header>
          <p class="hit-snippet" :class="{ 'is-expanded': isSnippetExpanded(item) }">
            {{ item.snippet }}
          </p>
          <el-button
            v-if="needsExpand(item.snippet)"
            link
            type="primary"
            size="small"
            @click="toggleSnippet(item)"
          >
            {{ isSnippetExpanded(item) ? '收起' : '展开' }}
          </el-button>
        </article>
      </div>
    </div>
  </section>

  <el-dialog
    v-model="categoryDialogVisible"
    :title="categoryDialogTitle"
    width="460px"
    :close-on-click-modal="false"
    @closed="resetCategoryForm"
  >
    <el-form
      ref="categoryFormRef"
      :model="categoryForm"
      :rules="categoryRules"
      label-width="76px"
      @submit.prevent
    >
      <el-form-item label="名称" prop="name">
        <el-input v-model="categoryForm.name" maxlength="64" placeholder="例如：网络与 VPN" />
      </el-form-item>
      <el-form-item label="编码" prop="code">
        <el-input v-model="categoryForm.code" maxlength="64" placeholder="例如：network" />
      </el-form-item>
      <el-form-item label="父分类">
        <span class="form-static">{{ categoryParentLabel }}</span>
      </el-form-item>
      <el-form-item label="排序">
        <el-input-number v-model="categoryForm.sort" :min="0" :step="1" />
      </el-form-item>
      <el-form-item label="状态">
        <el-radio-group v-model="categoryForm.status">
          <el-radio
            v-for="option in CATEGORY_STATUS_OPTIONS"
            :key="option.value"
            :value="option.value"
          >
            {{ option.label }}
          </el-radio>
        </el-radio-group>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="categoryDialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="categorySubmitting" @click="submitCategory">保存</el-button>
    </template>
  </el-dialog>

  <el-dialog
    v-model="uploadDialogVisible"
    title="上传文档"
    width="520px"
    :close-on-click-modal="false"
    @closed="resetUploadForm"
  >
    <el-form
      ref="uploadFormRef"
      :model="uploadForm"
      :rules="uploadRules"
      label-width="76px"
      @submit.prevent
    >
      <el-form-item label="标题" prop="title">
        <el-input
          v-model="uploadForm.title"
          maxlength="200"
          show-word-limit
          placeholder="留空时将使用文件名"
        />
      </el-form-item>
      <el-form-item label="分类">
        <el-tree-select
          v-model="uploadForm.categoryId"
          class="w-full"
          :data="categories"
          node-key="id"
          :props="TREE_PROPS"
          check-strictly
          clearable
          placeholder="不指定分类"
        />
      </el-form-item>
      <el-form-item label="文件">
        <el-upload
          ref="uploadRef"
          class="uploader"
          :auto-upload="false"
          :limit="1"
          accept=".pdf,.docx,.txt,.md"
          :on-change="handleFileChange"
          :on-remove="handleFileRemove"
          :on-exceed="handleFileExceed"
        >
          <el-button>选择文件</el-button>
          <template #tip>
            <p class="upload-tip">支持 PDF、DOCX、TXT、Markdown，单个文件不超过 20 MB。</p>
          </template>
        </el-upload>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="uploadDialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="uploading" @click="submitUpload">上传并解析</el-button>
    </template>
  </el-dialog>

  <el-dialog
    v-model="editDialogVisible"
    title="编辑文档"
    width="460px"
    :close-on-click-modal="false"
  >
    <el-form
      ref="editFormRef"
      :model="editForm"
      :rules="editRules"
      label-width="76px"
      @submit.prevent
    >
      <el-form-item label="标题" prop="title">
        <el-input v-model="editForm.title" maxlength="200" show-word-limit />
      </el-form-item>
      <el-form-item label="分类">
        <el-tree-select
          v-model="editForm.categoryId"
          class="w-full"
          :data="categories"
          node-key="id"
          :props="TREE_PROPS"
          check-strictly
          clearable
          placeholder="不指定分类"
        />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="editDialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="editSubmitting" @click="submitEdit">保存</el-button>
    </template>
  </el-dialog>

  <el-drawer v-model="detailVisible" title="文档详情" size="520px" direction="rtl">
    <div v-loading="detailLoading" class="detail-body">
      <div v-if="detailError" class="list-error">
        <el-alert :title="detailError" type="error" :closable="false" show-icon />
        <el-button
          v-if="detail"
          class="list-error-retry"
          @click="loadDetail(detail.id)"
        >
          重试
        </el-button>
      </div>

      <template v-if="detail">
        <el-descriptions :column="1" border>
          <el-descriptions-item label="标题">{{ detail.title }}</el-descriptions-item>
          <el-descriptions-item label="原始文件名">
            {{ detail.originalName || '—' }}
          </el-descriptions-item>
          <el-descriptions-item label="分类">
            {{ categoryNameOf(detail.categoryId) }}
          </el-descriptions-item>
          <el-descriptions-item label="文件类型">
            {{ docTypeLabel(detail.docType) }}
          </el-descriptions-item>
          <el-descriptions-item label="文件大小">
            {{ formatFileSize(detail.fileSize) }}
          </el-descriptions-item>
          <el-descriptions-item label="解析状态">
            <EnumTag kind="parseStatus" :value="detail.parseStatus" />
          </el-descriptions-item>
          <el-descriptions-item label="切片数">
            {{ chunkText(detail.chunkCount) }}
          </el-descriptions-item>
          <el-descriptions-item label="启用状态">
            {{ detail.enabled === 1 ? '启用' : '停用' }}
          </el-descriptions-item>
          <el-descriptions-item label="版本">v{{ detail.version }}</el-descriptions-item>
          <el-descriptions-item label="上传人 ID">
            {{ detail.uploadedBy || '—' }}
          </el-descriptions-item>
          <el-descriptions-item label="上传时间">
            {{ formatDateTime(detail.createdAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="更新时间">
            {{ formatDateTime(detail.updatedAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="解析完成时间">
            {{ formatDateTime(detail.parsedAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="解析错误">
            <span class="detail-error">{{ detail.parseError || '—' }}</span>
          </el-descriptions-item>
        </el-descriptions>
      </template>

      <el-empty v-else-if="!detailLoading && !detailError" description="暂无详情数据" />
    </div>

    <template #footer>
      <el-button @click="detailVisible = false">关闭</el-button>
    </template>
  </el-drawer>
</template>

<style scoped>
.panel {
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: var(--radius);
}

.kb-layout {
  display: grid;
  grid-template-columns: 240px minmax(0, 1fr);
  gap: 16px;
  align-items: start;
  margin-bottom: 16px;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 13px 16px;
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

.tree-panel {
  min-height: 320px;
}

.tree-body {
  padding: 10px 8px 14px;
  min-height: 200px;
}

.tree-error {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px;
  color: var(--danger);
  font-size: 12px;
}

.tree-node {
  display: flex;
  flex: 1;
  align-items: center;
  gap: 6px;
  min-width: 0;
  padding-right: 2px;
}

.tree-node-name {
  overflow: hidden;
  flex: 1;
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tree-node.is-selected .tree-node-name {
  color: var(--brand-dark);
  font-weight: 650;
}

.tree-node-actions {
  display: none;
  align-items: center;
  flex-shrink: 0;
}

.tree-node:hover .tree-node-actions {
  display: inline-flex;
}

.tree-node-actions :deep(.el-button) {
  padding: 0 2px;
  margin-left: 0;
  color: var(--muted);
}

.tree-node-actions :deep(.el-button:hover) {
  color: var(--brand);
}

.filter-body {
  padding: 14px 16px 2px;
}

.filter-form {
  display: flex;
  flex-wrap: wrap;
}

.filter-form :deep(.el-form-item) {
  margin: 0 12px 12px 0;
}

.filter-form :deep(.filter-actions) {
  margin-left: auto;
}

.w-200 {
  width: 200px;
}

.w-130 {
  width: 130px;
}

.w-110 {
  width: 110px;
}

.w-full {
  width: 100%;
}

.category-current {
  color: var(--brand-dark);
  font-size: 12px;
}

.panel-body {
  padding: 4px 16px 6px;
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

.doc-table {
  width: 100%;
}

.doc-title {
  display: block;
  overflow: hidden;
  color: var(--ink);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.enabled-text {
  color: var(--muted);
  font-size: 12px;
}

.row-actions {
  display: inline-flex;
  align-items: center;
}

.pager {
  display: flex;
  justify-content: flex-end;
  padding: 12px 0 10px;
}

.search-body {
  padding: 16px;
}

.search-form {
  max-width: 720px;
}

.slider-row {
  display: flex;
  align-items: center;
  gap: 14px;
  width: 100%;
}

.slider-row :deep(.el-slider) {
  flex: 1;
}

.slider-value {
  flex-shrink: 0;
  width: 40px;
  color: var(--brand-dark);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
  text-align: right;
}

.search-hint {
  padding: 14px 0;
  color: var(--muted);
  font-size: 12px;
}

.hit-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-top: 4px;
}

.hit-item {
  padding: 12px 14px;
  background: var(--soft);
  border: 1px solid var(--line);
  border-radius: 8px;
}

.hit-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 6px;
}

.hit-score {
  padding: 1px 7px;
  background: var(--brand-soft);
  border-radius: 5px;
  color: var(--brand-dark);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}

.hit-title {
  overflow: hidden;
  flex: 1;
  font-size: 12px;
  font-weight: 650;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.hit-chunk {
  flex-shrink: 0;
  color: var(--muted);
  font-size: 10px;
}

.hit-snippet {
  display: -webkit-box;
  overflow: hidden;
  color: #47515c;
  font-size: 12px;
  white-space: pre-wrap;
  word-break: break-word;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.hit-snippet.is-expanded {
  display: block;
  overflow: visible;
  -webkit-line-clamp: unset;
}

.form-static {
  color: var(--ink);
  font-size: 12px;
}

.uploader {
  width: 100%;
}

.upload-tip {
  color: var(--muted);
  font-size: 11px;
}

.detail-body {
  min-height: 200px;
}

.detail-error {
  color: var(--danger);
  font-size: 12px;
  word-break: break-word;
}

@media (max-width: 960px) {
  .kb-layout {
    grid-template-columns: minmax(0, 1fr);
  }

  .filter-form :deep(.filter-actions) {
    margin-left: 0;
  }

  .w-200,
  .w-130,
  .w-110 {
    width: 100%;
  }
}
</style>
