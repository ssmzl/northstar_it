<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { ArrowLeft, Download, Upload } from '@element-plus/icons-vue'

import EnumTag from '@/components/common/EnumTag.vue'
import MarkdownText from '@/components/common/MarkdownText.vue'
import { errorMessageOf, isApiError } from '@/api/error'
import { saveBlob } from '@/api/http'
import {
  addTicketComment,
  adoptTicketSuggestion,
  analyzeTicket,
  assignTicket,
  cancelTicket,
  claimTicket,
  closeTicket,
  confirmTicket,
  deleteTicketAttachment,
  deleteTicketComment,
  downloadTicketAttachment,
  fetchAssignees,
  fetchTicket,
  fetchTicketComments,
  fetchTicketHistory,
  fetchTicketSuggestions,
  reopenTicket,
  rejectTicket,
  resolveTicket,
  startTicket,
  updateTicket,
  uploadTicketAttachment,
} from '@/api/tickets'
import type {
  AssigneeVO,
  SuggestionVO,
  TicketAttachmentItem,
  TicketCommentVO,
  TicketDetailVO,
  TicketHistoryVO,
  TicketUpdatePayload,
} from '@/api/types'
import {
  PERMISSIONS,
  TICKET_ACTION_LABELS,
  TICKET_PRIORITY_OPTIONS,
  TICKET_STATUS_OPTIONS,
  TICKET_TYPE_OPTIONS,
  labelOf,
} from '@/constants/enums'
import { useAuthStore } from '@/stores/auth'
import { formatDateTime, formatPercent } from '@/utils/format'

/** 动作区按钮顺序：受理 / 领取 / 分派 / 提交方案 / 确认解决 / 重新打开 / 驳回 / 关闭 / 撤销 */
const ACTION_ORDER = [
  'START',
  'CLAIM',
  'ASSIGN',
  'RESOLVE',
  'CONFIRM',
  'REOPEN',
  'REJECT',
  'CLOSE',
  'CANCEL',
] as const

type ActionCode = (typeof ACTION_ORDER)[number]

/** 需要弹窗收集参数的动作 */
type DialogAction = 'ASSIGN' | 'RESOLVE' | 'CONFIRM' | 'REOPEN' | 'REJECT' | 'CLOSE' | 'CANCEL'

const DIALOG_TITLES: Record<DialogAction, string> = {
  ASSIGN: '分派工单',
  RESOLVE: '提交解决方案',
  CONFIRM: '确认解决',
  REOPEN: '重新打开工单',
  REJECT: '驳回工单',
  CLOSE: '关闭工单',
  CANCEL: '撤销工单',
}

const COMMENT_PAGE_SIZE = 10
const COMMENT_MAX_LENGTH = 2000
const AI_POLL_INTERVAL = 2000
const AI_POLL_MAX = 15
/** 乐观锁冲突：工单已被他人更新 */
const CODE_STATE_CONFLICT = 40901

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const ticketId = computed(() => Number(route.params.id))

/* ============================ 权限（仅控制展示） ============================ */

const canInternal = computed(() => auth.has(PERMISSIONS.ticketCommentInternal))
const canAnalyze = computed(() => auth.has(PERMISSIONS.ticketAiAnalyze))
const canAdopt = computed(() => auth.has(PERMISSIONS.ticketAiAdopt))
const canUpdateBasic = computed(() => auth.has(PERMISSIONS.ticketUpdate))
const canUpdatePriority = computed(() => auth.has(PERMISSIONS.ticketPriorityUpdate))

/* ============================ 工单详情 ============================ */

const detail = ref<TicketDetailVO | null>(null)
const detailLoading = ref(false)
const detailError = ref('')

const allowedActions = computed<string[]>(() => detail.value?.allowedActions ?? [])
const visibleActions = computed<ActionCode[]>(() => {
  const allowed = new Set(allowedActions.value)
  return ACTION_ORDER.filter((action) => allowed.has(action))
})
const canEdit = computed(() => allowedActions.value.includes('EDIT'))

/** 正在提交的动作：用于按钮 loading 与防重复提交 */
const pendingAction = ref<string>('')
const actionBusy = computed(() => pendingAction.value !== '')

async function loadDetail() {
  if (!Number.isFinite(ticketId.value)) {
    detailError.value = '工单编号无效'
    return
  }
  detailLoading.value = true
  detailError.value = ''
  try {
    detail.value = await fetchTicket(ticketId.value)
  } catch (error) {
    detail.value = null
    detailError.value = errorMessageOf(error, '工单加载失败')
  } finally {
    detailLoading.value = false
  }
}

/* ============================ 操作历史 ============================ */

const history = ref<TicketHistoryVO[]>([])
const historyTotal = ref(0)
const historyLoading = ref(false)
const historyError = ref('')

async function loadHistory() {
  if (!Number.isFinite(ticketId.value)) {
    return
  }
  historyLoading.value = true
  historyError.value = ''
  try {
    const page = await fetchTicketHistory(ticketId.value, {
      pageNum: 1,
      pageSize: 50,
      sortOrder: 'asc',
    })
    history.value = page.list
    historyTotal.value = page.total
  } catch (error) {
    history.value = []
    historyTotal.value = 0
    historyError.value = errorMessageOf(error, '操作历史加载失败')
  } finally {
    historyLoading.value = false
  }
}

/* ============================ 评论 ============================ */

const comments = ref<TicketCommentVO[]>([])
const commentsTotal = ref(0)
const commentPage = ref(1)
const commentsLoading = ref(false)
const commentsError = ref('')
const includeInternal = ref(false)

const commentInput = ref('')
const commentInternal = ref(false)
const commentSubmitting = ref(false)
const deletingCommentId = ref<number | null>(null)

async function loadComments() {
  if (!Number.isFinite(ticketId.value)) {
    return
  }
  commentsLoading.value = true
  commentsError.value = ''
  try {
    const page = await fetchTicketComments(ticketId.value, {
      includeInternal: canInternal.value ? includeInternal.value : false,
      pageNum: commentPage.value,
      pageSize: COMMENT_PAGE_SIZE,
    })
    comments.value = page.list
    commentsTotal.value = page.total
  } catch (error) {
    comments.value = []
    commentsTotal.value = 0
    commentsError.value = errorMessageOf(error, '评论加载失败')
  } finally {
    commentsLoading.value = false
  }
}

function reloadComments() {
  commentPage.value = 1
  void loadComments()
}

function handleCommentPageChange(page: number) {
  commentPage.value = page
  void loadComments()
}

async function submitComment() {
  const content = commentInput.value.trim()
  if (!content) {
    ElMessage.warning('请输入评论内容')
    return
  }
  if (content.length > COMMENT_MAX_LENGTH) {
    ElMessage.warning(`评论内容不能超过 ${COMMENT_MAX_LENGTH} 字`)
    return
  }
  commentSubmitting.value = true
  try {
    await addTicketComment(ticketId.value, {
      content,
      internal: canInternal.value ? commentInternal.value : false,
    })
    commentInput.value = ''
    commentInternal.value = false
    ElMessage.success('评论已发表')
    // 评论按创建顺序升序分页，发表后跳到最后一页查看最新评论
    commentPage.value = Math.max(1, Math.ceil((commentsTotal.value + 1) / COMMENT_PAGE_SIZE))
    await Promise.all([loadComments(), loadHistory()])
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '评论发表失败'))
  } finally {
    commentSubmitting.value = false
  }
}

function canDeleteComment(item: TicketCommentVO): boolean {
  return item.userId === auth.user?.id || auth.has(PERMISSIONS.ticketClose)
}

async function removeComment(item: TicketCommentVO) {
  try {
    await ElMessageBox.confirm('删除后不可恢复，确认删除该评论？', '删除评论', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    // 用户取消删除
    return
  }
  deletingCommentId.value = item.id
  try {
    await deleteTicketComment(item.id)
    ElMessage.success('评论已删除')
    await Promise.all([loadComments(), loadHistory()])
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '删除评论失败'))
  } finally {
    deletingCommentId.value = null
  }
}

/* ============================ AI 建议 ============================ */

const suggestions = ref<SuggestionVO[]>([])
const suggestionsLoading = ref(false)
const suggestionsError = ref('')
const aiAnalyzing = ref(false)
const adoptingSuggestionId = ref<number | null>(null)

let aiPollTimer: number | null = null
let aiPollCount = 0

/** 清理轮询：切换工单与组件卸载时都必须调用 */
function clearAiPolling() {
  if (aiPollTimer !== null) {
    window.clearTimeout(aiPollTimer)
    aiPollTimer = null
  }
  aiPollCount = 0
}

/** silent = true 用于轮询，避免每 2 秒触发一次骨架/加载态 */
async function loadSuggestions(silent = false): Promise<SuggestionVO[]> {
  if (!Number.isFinite(ticketId.value)) {
    return []
  }
  if (!silent) {
    suggestionsLoading.value = true
    suggestionsError.value = ''
  }
  try {
    const list = await fetchTicketSuggestions(ticketId.value)
    suggestions.value = list
    suggestionsError.value = ''
    return list
  } catch (error) {
    if (!silent) {
      suggestions.value = []
      suggestionsError.value = errorMessageOf(error, 'AI 建议加载失败')
    }
    return []
  } finally {
    if (!silent) {
      suggestionsLoading.value = false
    }
  }
}

function scheduleAiPoll() {
  aiPollTimer = window.setTimeout(async () => {
    aiPollTimer = null
    aiPollCount += 1
    const list = await loadSuggestions(true)
    if (!aiAnalyzing.value) {
      // 已切换工单或已卸载，停止轮询
      return
    }
    if (list.length > 0) {
      aiAnalyzing.value = false
      clearAiPolling()
      ElMessage.success('AI 分析已完成')
      return
    }
    if (aiPollCount >= AI_POLL_MAX) {
      aiAnalyzing.value = false
      clearAiPolling()
      ElMessage.warning('AI 分析超时，请稍后刷新查看结果')
      return
    }
    scheduleAiPoll()
  }, AI_POLL_INTERVAL)
}

async function runAnalyze() {
  if (aiAnalyzing.value) {
    return
  }
  aiAnalyzing.value = true
  try {
    const task = await analyzeTicket(ticketId.value)
    ElMessage.success(`AI 分析已提交（任务号 ${task.taskNo}）`)
    clearAiPolling()
    scheduleAiPoll()
  } catch (error) {
    aiAnalyzing.value = false
    ElMessage.error(errorMessageOf(error, 'AI 分析提交失败'))
  }
}

async function adoptSuggestion(item: SuggestionVO) {
  if (item.adopted) {
    return
  }
  try {
    await ElMessageBox.confirm('采纳后由服务端写回工单或处理记录，确认采纳该建议？', '采纳 AI 建议', {
      type: 'warning',
      confirmButtonText: '采纳',
      cancelButtonText: '取消',
    })
  } catch {
    // 用户取消采纳
    return
  }
  adoptingSuggestionId.value = item.id
  try {
    await adoptTicketSuggestion(ticketId.value, item.id)
    ElMessage.success('已采纳该建议')
    await refreshAll()
  } catch (error) {
    await handleWriteError(error)
  } finally {
    adoptingSuggestionId.value = null
  }
}

function suggestionField(item: SuggestionVO, key: string): string {
  const content = item.content as Record<string, unknown> | null | undefined
  if (!content) {
    return ''
  }
  const value = content[key]
  return typeof value === 'string' ? value : ''
}

function diagnosisText(item: SuggestionVO): string {
  const candidates = ['summary', 'advice', 'reason']
  for (const key of candidates) {
    const text = suggestionField(item, key).trim()
    if (text) {
      return text
    }
  }
  return 'AI 未返回诊断说明'
}

function typeLabel(value: string): string {
  return labelOf(TICKET_TYPE_OPTIONS, value)
}

function priorityLabel(value: string): string {
  return labelOf(TICKET_PRIORITY_OPTIONS, value)
}

function statusLabel(value: string): string {
  return labelOf(TICKET_STATUS_OPTIONS, value)
}

function confidenceText(value: number): string {
  if (typeof value !== 'number' || Number.isNaN(value)) {
    return '—'
  }
  return `${value.toFixed(3)}（${formatPercent(value, 1)}）`
}

/* ============================ 状态动作 ============================ */

function actionLabel(action: string): string {
  return TICKET_ACTION_LABELS[action] ?? action
}

function actionButtonType(action: ActionCode, index: number): 'primary' | 'danger' | 'default' {
  if (action === 'REJECT' || action === 'CANCEL') {
    return 'danger'
  }
  if (index === 0 || action === 'RESOLVE' || action === 'CONFIRM') {
    return 'primary'
  }
  return 'default'
}

function handleActionClick(action: ActionCode) {
  if (action === 'CLAIM' || action === 'START') {
    void confirmSimpleAction(action)
    return
  }
  openActionDialog(action)
}

async function confirmSimpleAction(action: 'CLAIM' | 'START') {
  const label = actionLabel(action)
  const tip = action === 'CLAIM' ? '领取后将由你负责处理该工单。' : '受理后工单进入处理中。'
  try {
    await ElMessageBox.confirm(`确定要${label}该工单吗？${tip}`, `${label}确认`, {
      type: 'warning',
      confirmButtonText: label,
      cancelButtonText: '取消',
    })
  } catch {
    // 用户取消
    return
  }
  pendingAction.value = action
  try {
    const expectedVersion = detail.value?.version
    const latest =
      action === 'CLAIM'
        ? await claimTicket(ticketId.value, { expectedVersion })
        : await startTicket(ticketId.value, { expectedVersion })
    detail.value = latest
    ElMessage.success(`${label}成功`)
    await refreshBlocks()
  } catch (error) {
    await handleWriteError(error)
  } finally {
    pendingAction.value = ''
  }
}

/* ============================ 动作弹窗 ============================ */

const dialogVisible = ref(false)
const dialogKind = ref<DialogAction>('ASSIGN')
const actionFormRef = ref<FormInstance>()
const assignees = ref<AssigneeVO[]>([])
const assigneesLoading = ref(false)

const actionForm = reactive({
  assigneeId: undefined as number | undefined,
  remark: '',
  solution: '',
  comment: '',
  reason: '',
})

const ASSIGN_RULES: FormRules = {
  assigneeId: [{ required: true, message: '请选择处理人', trigger: 'change' }],
  remark: [{ max: 500, message: '备注不能超过 500 字', trigger: 'blur' }],
}

const RESOLVE_RULES: FormRules = {
  solution: [
    { required: true, message: '请填写解决方案', trigger: 'blur' },
    {
      trigger: 'blur',
      validator: (_rule, value, callback) => {
        const text = typeof value === 'string' ? value.trim() : ''
        if (text.length < 10 || text.length > 5000) {
          callback(new Error('解决方案长度需在 10-5000 字之间'))
          return
        }
        callback()
      },
    },
  ],
}

const CONFIRM_RULES: FormRules = {
  comment: [{ max: 500, message: '备注不能超过 500 字', trigger: 'blur' }],
}

const CLOSE_RULES: FormRules = {
  remark: [{ max: 500, message: '备注不能超过 500 字', trigger: 'blur' }],
}

const REASON_RULES: FormRules = {
  reason: [
    { required: true, message: '请填写原因', trigger: 'blur' },
    { max: 500, message: '原因不能超过 500 字', trigger: 'blur' },
  ],
}

const actionRules = computed<FormRules>(() => {
  switch (dialogKind.value) {
    case 'ASSIGN':
      return ASSIGN_RULES
    case 'RESOLVE':
      return RESOLVE_RULES
    case 'CONFIRM':
      return CONFIRM_RULES
    case 'CLOSE':
      return CLOSE_RULES
    default:
      return REASON_RULES
  }
})

const dialogTitle = computed(() => DIALOG_TITLES[dialogKind.value])

function resetActionForm() {
  actionForm.assigneeId = undefined
  actionForm.remark = ''
  actionForm.solution = ''
  actionForm.comment = ''
  actionForm.reason = ''
  actionFormRef.value?.clearValidate()
}

async function loadAssignees() {
  assigneesLoading.value = true
  try {
    assignees.value = await fetchAssignees()
  } catch (error) {
    assignees.value = []
    ElMessage.error(errorMessageOf(error, '处理人列表加载失败'))
  } finally {
    assigneesLoading.value = false
  }
}

function openActionDialog(kind: DialogAction) {
  resetActionForm()
  dialogKind.value = kind
  dialogVisible.value = true
  if (kind === 'ASSIGN') {
    void loadAssignees()
  }
}

function trimOrUndefined(value: string): string | undefined {
  const text = value.trim()
  return text.length > 0 ? text : undefined
}

/** 统一按弹窗类型组装请求，全部携带 expectedVersion */
function requestAction(kind: DialogAction): Promise<TicketDetailVO> {
  const id = ticketId.value
  const expectedVersion = detail.value?.version
  switch (kind) {
    case 'ASSIGN': {
      const assigneeId = actionForm.assigneeId
      if (typeof assigneeId !== 'number') {
        return Promise.reject(new Error('请选择处理人'))
      }
      return assignTicket(id, {
        assigneeId,
        remark: trimOrUndefined(actionForm.remark),
        expectedVersion,
      })
    }
    case 'RESOLVE':
      return resolveTicket(id, { solution: actionForm.solution.trim(), expectedVersion })
    case 'CONFIRM':
      return confirmTicket(id, { comment: trimOrUndefined(actionForm.comment), expectedVersion })
    case 'REOPEN':
      return reopenTicket(id, { reason: actionForm.reason.trim(), expectedVersion })
    case 'REJECT':
      return rejectTicket(id, { reason: actionForm.reason.trim(), expectedVersion })
    case 'CLOSE':
      return closeTicket(id, { remark: trimOrUndefined(actionForm.remark), expectedVersion })
    case 'CANCEL':
      return cancelTicket(id, { reason: actionForm.reason.trim(), expectedVersion })
  }
}

async function submitAction() {
  if (!actionFormRef.value || !detail.value) {
    return
  }
  const valid = await actionFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  const kind = dialogKind.value
  pendingAction.value = kind
  try {
    const latest = await requestAction(kind)
    detail.value = latest
    dialogVisible.value = false
    ElMessage.success(`${actionLabel(kind)}成功`)
    await refreshBlocks()
  } catch (error) {
    await handleWriteError(error)
  } finally {
    pendingAction.value = ''
  }
}

/* ============================ 编辑工单 ============================ */

const editVisible = ref(false)
const editFormRef = ref<FormInstance>()
const editForm = reactive({
  title: '',
  description: '',
  type: '',
  priority: '',
  issueCategory: '',
})

const BASIC_EDIT_RULES: FormRules = {
  title: [
    { required: true, message: '请输入标题', trigger: 'blur' },
    { min: 10, max: 200, message: '标题长度需在 10-200 字之间', trigger: 'blur' },
  ],
  description: [
    { required: true, message: '请输入问题描述', trigger: 'blur' },
    { min: 10, max: 5000, message: '问题描述长度需在 10-5000 字之间', trigger: 'blur' },
  ],
  type: [{ required: true, message: '请选择工单类型', trigger: 'change' }],
}

const PRIORITY_EDIT_RULES: FormRules = {
  priority: [{ required: true, message: '请选择优先级', trigger: 'change' }],
  issueCategory: [{ max: 64, message: '问题分类不能超过 64 字', trigger: 'blur' }],
}

const editRules = computed<FormRules>(() => {
  if (canUpdateBasic.value) {
    return BASIC_EDIT_RULES
  }
  return PRIORITY_EDIT_RULES
})

function resetEditForm() {
  editForm.title = ''
  editForm.description = ''
  editForm.type = ''
  editForm.priority = ''
  editForm.issueCategory = ''
  editFormRef.value?.clearValidate()
}

function openEditDialog() {
  const current = detail.value
  if (!current) {
    return
  }
  resetEditForm()
  editForm.title = current.title
  editForm.description = current.description
  editForm.type = current.type
  editForm.priority = current.priority
  editForm.issueCategory = current.issueCategory ?? ''
  editVisible.value = true
}

async function submitEdit() {
  const current = detail.value
  if (!editFormRef.value || !current) {
    return
  }
  const valid = await editFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  pendingAction.value = 'EDIT'
  try {
    const payload: TicketUpdatePayload = { expectedVersion: current.version }
    if (canUpdateBasic.value) {
      payload.title = editForm.title.trim()
      payload.description = editForm.description.trim()
      payload.type = editForm.type
    }
    if (canUpdatePriority.value) {
      payload.priority = editForm.priority
      payload.issueCategory = editForm.issueCategory.trim()
    }
    await updateTicket(ticketId.value, payload)
    editVisible.value = false
    ElMessage.success('工单已更新')
    await refreshAll()
  } catch (error) {
    await handleWriteError(error)
  } finally {
    pendingAction.value = ''
  }
}

/* ============================ 附件 ============================ */

const MAX_ATTACHMENT_BYTES = 10 * 1024 * 1024
const ATTACHMENT_ACCEPT = '.pdf,.docx,.xlsx,.pptx,.zip,.png,.jpg,.jpeg,.gif,.txt,.md,.csv,.log'

const attachmentInput = ref<HTMLInputElement | null>(null)
const attachmentUploading = ref(false)
const attachmentBusyId = ref<number | null>(null)

const attachments = computed(() => detail.value?.attachments ?? [])
/** 上传入口由服务端 allowedActions 决定，前端不自行推断 */
const canUploadAttachment = computed(() => allowedActions.value.includes('UPLOAD_ATTACHMENT'))

function pickAttachment() {
  if (attachmentUploading.value) {
    return
  }
  attachmentInput.value?.click()
}

async function onAttachmentSelected(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  // 允许重复选择同一个文件，必须先清空 value
  input.value = ''
  if (!file) {
    return
  }
  if (file.size > MAX_ATTACHMENT_BYTES) {
    ElMessage.warning('单个附件不能超过 10MB')
    return
  }
  attachmentUploading.value = true
  try {
    await uploadTicketAttachment(ticketId.value, file)
    ElMessage.success('附件已上传')
    await loadDetail()
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '附件上传失败'))
  } finally {
    attachmentUploading.value = false
  }
}

async function downloadAttachment(item: TicketAttachmentItem) {
  if (attachmentBusyId.value !== null) {
    return
  }
  attachmentBusyId.value = item.id
  try {
    const file = await downloadTicketAttachment(item.id)
    saveBlob(file.blob, file.fileName)
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '附件下载失败'))
  } finally {
    attachmentBusyId.value = null
  }
}

async function removeAttachment(item: TicketAttachmentItem) {
  try {
    await ElMessageBox.confirm(`确认删除附件「${item.fileName}」吗？`, '删除附件', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  attachmentBusyId.value = item.id
  try {
    await deleteTicketAttachment(item.id)
    ElMessage.success('附件已删除')
    await loadDetail()
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '附件删除失败'))
  } finally {
    attachmentBusyId.value = null
  }
}

function formatFileSize(bytes: number): string {
  if (!bytes || bytes <= 0) {
    return '—'
  }
  if (bytes < 1024) {
    return `${bytes} B`
  }
  if (bytes < 1024 * 1024) {
    return `${(bytes / 1024).toFixed(1)} KB`
  }
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

/* ============================ 通用刷新与错误 ============================ */

async function refreshBlocks() {
  await Promise.all([loadHistory(), loadComments(), loadSuggestions(true)])
}

async function refreshAll() {
  await Promise.all([loadDetail(), loadHistory(), loadComments(), loadSuggestions(true)])
}

/** 写操作失败：40901 提示并重新拉取最新详情，其余直接展示后端 message */
async function handleWriteError(error: unknown) {
  if (isApiError(error) && error.code === CODE_STATE_CONFLICT) {
    ElMessage.error('工单已被他人更新，正在重新加载最新数据')
    await refreshAll()
    return
  }
  ElMessage.error(errorMessageOf(error))
}

/* ============================ 生命周期 ============================ */

function goBack() {
  void router.push('/tickets')
}

async function bootstrap() {
  clearAiPolling()
  aiAnalyzing.value = false
  detail.value = null
  detailError.value = ''
  history.value = []
  historyTotal.value = 0
  historyError.value = ''
  comments.value = []
  commentsTotal.value = 0
  commentsError.value = ''
  commentPage.value = 1
  suggestions.value = []
  suggestionsError.value = ''
  editVisible.value = false
  dialogVisible.value = false
  pendingAction.value = ''
  await Promise.all([loadDetail(), loadHistory(), loadComments(), loadSuggestions()])
}

watch(ticketId, () => void bootstrap(), { immediate: true })

onBeforeUnmount(clearAiPolling)
</script>

<template>
  <div v-loading="detailLoading" class="ticket-detail">
    <el-result
      v-if="detailError"
      icon="warning"
      title="工单加载失败"
      :sub-title="detailError"
    >
      <template #extra>
        <div class="result-actions">
          <el-button @click="goBack">返回列表</el-button>
          <el-button type="primary" @click="loadDetail">重新加载</el-button>
        </div>
      </template>
    </el-result>

    <template v-else-if="detail">
      <section class="ticket-head">
        <div class="head-top">
          <el-button class="back" text @click="goBack">
            <el-icon><ArrowLeft /></el-icon>
            返回列表
          </el-button>
          <span class="ticket-no">{{ detail.ticketNo }}</span>
          <EnumTag kind="ticketStatus" :value="detail.status" />
          <EnumTag kind="ticketPriority" :value="detail.priority" />
          <EnumTag kind="ticketType" :value="detail.type" />
        </div>
        <h1>{{ detail.title }}</h1>
        <dl class="meta-grid">
          <div class="meta-item">
            <dt>申请人</dt>
            <dd>{{ detail.applicant?.name || '—' }}</dd>
          </div>
          <div class="meta-item">
            <dt>所属部门</dt>
            <dd>{{ detail.applicant?.departmentName || '—' }}</dd>
          </div>
          <div class="meta-item">
            <dt>处理人</dt>
            <dd>{{ detail.assignee?.name || '未分派' }}</dd>
          </div>
          <div class="meta-item">
            <dt>创建时间</dt>
            <dd>{{ formatDateTime(detail.createdAt) }}</dd>
          </div>
          <div class="meta-item">
            <dt>SLA 截止时间</dt>
            <dd>{{ formatDateTime(detail.resolveDueAt) }}</dd>
          </div>
          <div class="meta-item">
            <dt>SLA 状态</dt>
            <dd><EnumTag kind="slaStatus" :value="detail.slaStatus" /></dd>
          </div>
          <div class="meta-item">
            <dt>重开次数</dt>
            <dd>{{ detail.reopenCount }}</dd>
          </div>
        </dl>
      </section>

      <section class="action-bar">
        <span class="action-label">可执行动作</span>
        <div class="action-buttons">
          <el-button
            v-for="(action, index) in visibleActions"
            :key="action"
            :type="actionButtonType(action, index)"
            :loading="pendingAction === action"
            :disabled="actionBusy && pendingAction !== action"
            @click="handleActionClick(action)"
          >
            {{ actionLabel(action) }}
          </el-button>
          <el-button
            v-if="canEdit"
            :loading="pendingAction === 'EDIT'"
            :disabled="actionBusy && pendingAction !== 'EDIT'"
            @click="openEditDialog"
          >
            编辑
          </el-button>
          <span v-if="visibleActions.length === 0 && !canEdit" class="action-empty">
            当前状态下没有可执行动作
          </span>
        </div>
      </section>

      <div class="detail-grid">
        <div class="col-main">
          <section class="panel">
            <header class="panel-head">
              <h3>问题描述</h3>
              <span>{{ formatDateTime(detail.createdAt) }}</span>
            </header>
            <div class="panel-body">
              <p class="description">{{ detail.description || '—' }}</p>
              <div v-if="detail.issueCategory" class="category">
                <span class="category-label">问题分类</span>
                <el-tag size="small" disable-transitions>{{ detail.issueCategory }}</el-tag>
              </div>
            </div>
          </section>

          <section class="panel">
            <header class="panel-head">
              <h3>附件 <span class="count">{{ attachments.length }}</span></h3>
              <el-button
                v-if="canUploadAttachment"
                size="small"
                :loading="attachmentUploading"
                @click="pickAttachment"
              >
                <el-icon><Upload /></el-icon>
                上传附件
              </el-button>
              <input
                ref="attachmentInput"
                type="file"
                class="hidden-input"
                :accept="ATTACHMENT_ACCEPT"
                @change="onAttachmentSelected"
              />
            </header>
            <div class="panel-body">
              <el-empty
                v-if="attachments.length === 0"
                description="暂无附件"
                :image-size="56"
              />
              <ul v-else class="attachment-list">
                <li v-for="item in attachments" :key="item.id" class="attachment-item">
                  <div class="attachment-main">
                    <span class="attachment-name" :title="item.fileName">{{ item.fileName }}</span>
                    <span class="attachment-meta">
                      {{ formatFileSize(item.fileSize) }}
                      · {{ item.uploaderName || '未知上传人' }}
                      · {{ formatDateTime(item.createdAt) }}
                    </span>
                  </div>
                  <div class="attachment-actions">
                    <el-button
                      link
                      type="primary"
                      :loading="attachmentBusyId === item.id"
                      @click="downloadAttachment(item)"
                    >
                      <el-icon><Download /></el-icon>
                      下载
                    </el-button>
                    <el-button
                      v-if="item.canDelete"
                      link
                      type="danger"
                      :disabled="attachmentBusyId === item.id"
                      @click="removeAttachment(item)"
                    >
                      删除
                    </el-button>
                  </div>
                </li>
              </ul>
              <p v-if="canUploadAttachment" class="attachment-tip">
                支持 PDF/Office/ZIP/图片/文本，单个不超过 10MB。
              </p>
            </div>
          </section>

          <section class="panel">
            <header class="panel-head">
              <h3>评论 <span class="count">{{ commentsTotal }}</span></h3>
              <el-checkbox
                v-if="canInternal"
                v-model="includeInternal"
                size="small"
                @change="reloadComments"
              >
                显示内部评论
              </el-checkbox>
            </header>
            <div class="panel-body">
              <p v-if="commentsError" class="block-error">{{ commentsError }}</p>
              <div v-loading="commentsLoading" class="comment-list">
                <el-empty
                  v-if="!commentsLoading && comments.length === 0"
                  description="暂无评论"
                  :image-size="56"
                />
                <article v-for="item in comments" :key="item.id" class="comment">
                  <header class="comment-head">
                    <b>{{ item.userName }}</b>
                    <span class="time">{{ formatDateTime(item.createdAt) }}</span>
                    <el-tag v-if="item.internal === 1" type="warning" size="small" disable-transitions>
                      内部
                    </el-tag>
                    <span class="spacer" />
                    <el-button
                      v-if="canDeleteComment(item)"
                      link
                      type="danger"
                      size="small"
                      :loading="deletingCommentId === item.id"
                      @click="removeComment(item)"
                    >
                      删除
                    </el-button>
                  </header>
                  <p>{{ item.content }}</p>
                </article>
              </div>

              <div v-if="commentsTotal > COMMENT_PAGE_SIZE" class="panel-pager">
                <el-pagination
                  layout="prev, pager, next"
                  :total="commentsTotal"
                  :page-size="COMMENT_PAGE_SIZE"
                  :current-page="commentPage"
                  @current-change="handleCommentPageChange"
                />
              </div>

              <div class="comment-form">
                <el-input
                  v-model="commentInput"
                  type="textarea"
                  :rows="3"
                  :maxlength="COMMENT_MAX_LENGTH"
                  show-word-limit
                  placeholder="补充信息或回复处理人…"
                />
                <div class="comment-actions">
                  <el-checkbox v-if="canInternal" v-model="commentInternal" size="small">
                    内部评论（仅处理人可见）
                  </el-checkbox>
                  <span v-else class="form-tip">评论对申请人与处理人可见</span>
                  <el-button
                    type="primary"
                    :loading="commentSubmitting"
                    :disabled="commentSubmitting || !commentInput.trim()"
                    @click="submitComment"
                  >
                    发表
                  </el-button>
                </div>
              </div>
            </div>
          </section>
        </div>

        <div class="col-side">
          <section class="panel">
            <header class="panel-head">
              <h3>AI 建议</h3>
              <el-button
                v-if="canAnalyze"
                link
                type="primary"
                size="small"
                :loading="aiAnalyzing"
                :disabled="aiAnalyzing"
                @click="runAnalyze"
              >
                {{ aiAnalyzing ? '分析中…' : 'AI 分析' }}
              </el-button>
            </header>
            <div v-loading="suggestionsLoading" class="panel-body">
              <p v-if="suggestionsError" class="block-error">{{ suggestionsError }}</p>
              <el-empty
                v-if="suggestions.length === 0"
                :image-size="52"
                :description="
                  aiAnalyzing ? 'AI 分析中，请稍候…' : '暂无 AI 建议，可点击“AI 分析”生成'
                "
              />
              <article v-for="item in suggestions" :key="item.id" class="suggestion">
                <header class="suggestion-head">
                  <EnumTag kind="suggestionType" :value="item.type" />
                  <el-tag v-if="item.adopted" type="success" size="small" disable-transitions>
                    已采纳
                  </el-tag>
                  <span class="confidence">置信度 {{ confidenceText(item.confidence) }}</span>
                </header>

                <div v-if="item.type === 'CLASSIFY'" class="suggestion-fields">
                  <div class="field">
                    <span>建议类型</span>
                    <b>{{ typeLabel(suggestionField(item, 'suggestedType')) }}</b>
                  </div>
                  <div class="field">
                    <span>建议优先级</span>
                    <b>{{ priorityLabel(suggestionField(item, 'suggestedPriority')) }}</b>
                  </div>
                  <div class="field">
                    <span>问题分类</span>
                    <b>{{ suggestionField(item, 'issueCategory') || '—' }}</b>
                  </div>
                  <MarkdownText
                    v-if="suggestionField(item, 'reason')"
                    class="reason"
                    :content="suggestionField(item, 'reason')"
                  />
                </div>
                <MarkdownText v-else class="reason" :content="diagnosisText(item)" />

                <footer class="suggestion-foot">
                  <span class="time">{{ formatDateTime(item.createdAt) }}</span>
                  <el-button
                    v-if="canAdopt"
                    link
                    type="primary"
                    size="small"
                    :disabled="item.adopted"
                    :loading="adoptingSuggestionId === item.id"
                    @click="adoptSuggestion(item)"
                  >
                    采纳建议
                  </el-button>
                </footer>
              </article>
            </div>
          </section>

          <section class="panel">
            <header class="panel-head">
              <h3>操作历史</h3>
              <span>共 {{ historyTotal }} 条</span>
            </header>
            <div v-loading="historyLoading" class="panel-body">
              <p v-if="historyError" class="block-error">{{ historyError }}</p>
              <el-empty
                v-if="!historyLoading && history.length === 0"
                description="暂无操作记录"
                :image-size="52"
              />
              <el-timeline v-else>
                <el-timeline-item
                  v-for="item in history"
                  :key="item.id"
                  :timestamp="formatDateTime(item.createdAt)"
                  placement="top"
                >
                  <div class="history-item">
                    <b>{{ actionLabel(item.action) }}</b>
                    <span class="operator">{{ item.operatorName }}</span>
                    <span v-if="item.fromStatus !== item.toStatus" class="status-change">
                      {{ statusLabel(item.fromStatus) }} → {{ statusLabel(item.toStatus) }}
                    </span>
                    <p v-if="item.remark" class="remark">{{ item.remark }}</p>
                  </div>
                </el-timeline-item>
              </el-timeline>
            </div>
          </section>
        </div>
      </div>
    </template>

    <el-dialog
      v-model="dialogVisible"
      :title="dialogTitle"
      width="480px"
      :close-on-click-modal="false"
      @closed="resetActionForm"
    >
      <el-form
        ref="actionFormRef"
        :model="actionForm"
        :rules="actionRules"
        label-width="86px"
        @submit.prevent
      >
        <template v-if="dialogKind === 'ASSIGN'">
          <el-form-item label="处理人" prop="assigneeId">
            <el-select
              v-model="actionForm.assigneeId"
              placeholder="请选择处理人"
              filterable
              :loading="assigneesLoading"
              style="width: 100%"
            >
              <el-option
                v-for="item in assignees"
                :key="item.id"
                :label="`${item.name}（${item.departmentName}）`"
                :value="item.id"
              >
                <div class="assignee-option">
                  <span>{{ item.name }}</span>
                  <span class="assignee-meta">
                    {{ item.departmentName }} · 在办 {{ item.activeTicketCount }}
                  </span>
                </div>
              </el-option>
            </el-select>
          </el-form-item>
          <el-form-item label="备注" prop="remark">
            <el-input
              v-model="actionForm.remark"
              type="textarea"
              :rows="3"
              maxlength="500"
              show-word-limit
              placeholder="可选，说明分派原因"
            />
          </el-form-item>
        </template>

        <el-form-item v-else-if="dialogKind === 'RESOLVE'" label="解决方案" prop="solution">
          <el-input
            v-model="actionForm.solution"
            type="textarea"
            :rows="5"
            maxlength="5000"
            show-word-limit
            placeholder="请说明处理过程与结果，10-5000 字"
          />
        </el-form-item>

        <el-form-item v-else-if="dialogKind === 'CONFIRM'" label="备注" prop="comment">
          <el-input
            v-model="actionForm.comment"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            placeholder="可选，确认解决的补充说明"
          />
        </el-form-item>

        <el-form-item v-else-if="dialogKind === 'CLOSE'" label="备注" prop="remark">
          <el-input
            v-model="actionForm.remark"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            placeholder="可选，关闭工单的说明"
          />
        </el-form-item>

        <el-form-item v-else label="原因" prop="reason">
          <el-input
            v-model="actionForm.reason"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            :placeholder="`请填写${actionLabel(dialogKind)}原因`"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="pendingAction === dialogKind" @click="submitAction">
          {{ actionLabel(dialogKind) }}
        </el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="editVisible"
      title="编辑工单"
      width="560px"
      :close-on-click-modal="false"
      @closed="resetEditForm"
    >
      <el-form
        ref="editFormRef"
        :model="editForm"
        :rules="editRules"
        label-width="86px"
        @submit.prevent
      >
        <template v-if="canUpdateBasic">
          <el-form-item label="标题" prop="title">
            <el-input v-model="editForm.title" maxlength="200" show-word-limit />
          </el-form-item>
          <el-form-item label="问题描述" prop="description">
            <el-input
              v-model="editForm.description"
              type="textarea"
              :rows="5"
              maxlength="5000"
              show-word-limit
            />
          </el-form-item>
          <el-form-item label="工单类型" prop="type">
            <el-select v-model="editForm.type" style="width: 100%">
              <el-option
                v-for="item in TICKET_TYPE_OPTIONS"
                :key="String(item.value)"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
          </el-form-item>
        </template>

        <template v-if="canUpdatePriority">
          <el-form-item label="优先级" prop="priority">
            <el-select v-model="editForm.priority" style="width: 100%">
              <el-option
                v-for="item in TICKET_PRIORITY_OPTIONS"
                :key="String(item.value)"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="问题分类" prop="issueCategory">
            <el-input
              v-model="editForm.issueCategory"
              maxlength="64"
              show-word-limit
              placeholder="可选，例如：网络 / 账号权限"
            />
          </el-form-item>
        </template>

        <p v-if="!canUpdateBasic && !canUpdatePriority" class="form-tip">
          当前账号没有可编辑的字段权限。
        </p>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="pendingAction === 'EDIT'" @click="submitEdit">
          保存
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.ticket-detail {
  min-height: 320px;
}

.result-actions {
  display: flex;
  justify-content: center;
  gap: 10px;
}

/* ============================ 顶部信息 ============================ */

.ticket-head {
  margin-bottom: 16px;
}

.head-top {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}

.back {
  padding-left: 0;
  color: var(--muted);
}

.back:hover {
  color: var(--brand);
}

.ticket-no {
  color: var(--muted);
  font-size: 12px;
  letter-spacing: 0.4px;
}

.ticket-head h1 {
  margin: 9px 0 14px;
  font-size: 23px;
  font-weight: 650;
  letter-spacing: -0.5px;
  word-break: break-word;
}

.meta-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(168px, 1fr));
  gap: 12px 20px;
  margin: 0;
  padding: 15px 17px;
  background: var(--panel);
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

/* ============================ 动作区 ============================ */

.action-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  margin-bottom: 18px;
  padding: 12px 16px;
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: var(--radius);
}

.action-label {
  color: var(--muted);
  font-size: 11px;
}

.action-buttons {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.action-buttons :deep(.el-button + .el-button) {
  margin-left: 0;
}

.action-empty {
  color: var(--muted);
  font-size: 12px;
}

/* ============================ 布局 ============================ */

.detail-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 340px;
  gap: 18px;
  align-items: start;
}

.col-main,
.col-side {
  display: flex;
  flex-direction: column;
  gap: 18px;
  min-width: 0;
}

.panel {
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: var(--radius);
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 14px 17px;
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
  padding: 16px 17px;
}

.description {
  font-size: 13px;
  line-height: 1.75;
  white-space: pre-wrap;
  word-break: break-word;
}

.hidden-input {
  display: none;
}

.attachment-list {
  margin: 0;
  padding: 0;
  list-style: none;
}

.attachment-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 9px 0;
  border-bottom: 1px solid var(--line);
}

.attachment-item:last-child {
  border-bottom: none;
}

.attachment-main {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.attachment-name {
  overflow: hidden;
  color: var(--ink);
  font-size: 13px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.attachment-meta {
  color: var(--muted);
  font-size: 11px;
}

.attachment-actions {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  gap: 2px;
}

.attachment-tip {
  margin: 10px 0 0;
  color: var(--muted);
  font-size: 11px;
}

.category {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px dashed var(--line);
}

.category-label {
  color: var(--muted);
  font-size: 11px;
}

/* ============================ 评论 ============================ */

.comment-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-height: 40px;
}

.comment {
  padding: 11px 13px;
  background: var(--soft);
  border-radius: 8px;
}

.comment-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.comment-head b {
  font-size: 12px;
  font-weight: 600;
}

.comment-head .time {
  color: var(--muted);
  font-size: 10px;
}

.comment-head .spacer {
  margin-left: auto;
}

.comment p {
  margin-top: 6px;
  font-size: 12px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

.comment-form {
  margin-top: 14px;
}

.comment-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 10px;
}

.panel-pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}

.form-tip {
  color: var(--muted);
  font-size: 11px;
}

.block-error {
  margin-bottom: 10px;
  color: var(--danger);
  font-size: 11px;
}

/* ============================ AI 建议 ============================ */

.suggestion {
  padding: 11px 13px;
  background: var(--soft);
  border-radius: 8px;
}

.suggestion + .suggestion {
  margin-top: 10px;
}

.suggestion-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.confidence {
  margin-left: auto;
  color: var(--muted);
  font-size: 10px;
}

.suggestion-fields {
  display: grid;
  gap: 4px;
  margin-top: 8px;
}

.field {
  display: flex;
  justify-content: space-between;
  gap: 10px;
  font-size: 12px;
}

.field span {
  color: var(--muted);
}

.reason {
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px dashed var(--line);
  color: var(--ink);
  font-size: 12px;
  line-height: 1.7;
  word-break: break-word;
}

.suggestion-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: 8px;
}

.suggestion-foot .time {
  color: var(--muted);
  font-size: 10px;
}

/* ============================ 操作历史 ============================ */

.history-item b {
  font-size: 12px;
  font-weight: 600;
}

.history-item .operator {
  margin-left: 8px;
  color: var(--muted);
  font-size: 11px;
}

.status-change {
  display: block;
  margin-top: 3px;
  color: var(--muted);
  font-size: 11px;
}

.remark {
  margin-top: 4px;
  color: var(--muted);
  font-size: 11px;
  word-break: break-word;
}

/* ============================ 弹窗 ============================ */

.assignee-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.assignee-meta {
  color: var(--muted);
  font-size: 11px;
}

@media (max-width: 1100px) {
  .detail-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 640px) {
  .panel-body {
    padding: 14px;
  }

  .ticket-head h1 {
    font-size: 19px;
  }
}
</style>
