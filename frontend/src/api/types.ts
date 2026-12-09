/**
 * 前端类型定义：字段名与后端 VO / DTO 逐字对齐。
 * 后端已把 LocalDateTime 统一格式化为 "yyyy-MM-dd HH:mm:ss"，因此时间字段一律使用 string。
 */

/** 统一响应结构：code = 0 表示成功 */
export interface Result<T> {
  code: number
  message: string
  data: T
  traceId: string
  timestamp?: string
}

/** 兼容旧命名：与 Result 等价 */
export type ApiEnvelope<T> = Result<T>

/** 统一分页结构 */
export interface PageResult<T> {
  list: T[]
  total: number
  pageNum: number
  pageSize: number
}

/* ============================ 认证与用户 ============================ */

/** 数据范围：全部 / 本部门 / 仅本人 */
export type DataScope = 'ALL' | 'DEPT' | 'SELF'

export interface RoleItem {
  code: string
  name: string
}

/** 登录返回的最小用户信息 */
export interface AuthUser {
  id: number
  username: string
  realName: string
  avatarUrl: string | null
  departmentId: number | null
  departmentName: string | null
  roles: RoleItem[]
}

export interface LoginPayload {
  username: string
  password: string
}

export interface LoginResponse {
  accessToken: string
  refreshToken: string
  expiresIn: number
  user: AuthUser
}

export interface TokenResponse {
  accessToken: string
  refreshToken: string
  expiresIn: number
}

export interface ChangePasswordPayload {
  oldPassword: string
  newPassword: string
}

/** 当前用户：权限码与数据范围由服务端计算 */
export interface CurrentUserVO {
  id: number
  username: string
  realName: string
  avatarUrl: string | null
  department: { id: number; name: string } | null
  roles: RoleItem[]
  permissions: string[]
  dataScope: DataScope
}

/* ============================ 组织权限 ============================ */

export interface UserRoleItem {
  id: number
  code: string
  name: string
}

export interface UserVO {
  id: number
  username: string
  realName: string
  email: string
  phone: string
  departmentId: number
  departmentName: string
  jobTitle: string
  /** 1 启用 / 0 禁用 */
  status: number
  roles: UserRoleItem[]
  roleIds: number[]
  lastLoginAt: string
  createdAt: string
}

export interface UserQuery {
  keyword?: string
  departmentId?: number
  status?: number
  roleId?: number
  pageNum?: number
  pageSize?: number
}

export interface UserCreatePayload {
  username: string
  realName: string
  password: string
  email?: string
  phone?: string
  departmentId?: number
  jobTitle?: string
  roleIds?: number[]
}

export interface UserUpdatePayload {
  realName: string
  email?: string
  phone?: string
  departmentId?: number
  jobTitle?: string
}

export interface PasswordResetVO {
  password: string
}

export interface RoleVO {
  id: number
  code: string
  name: string
  description: string
  dataScope: string
  /** 1 内置角色 / 0 自定义 */
  builtin: number
  status: number
  userCount: number
  permissionIds: number[]
  createdAt: string
}

export interface RoleQuery {
  keyword?: string
  pageNum?: number
  pageSize?: number
}

export interface RoleCreatePayload {
  code: string
  name: string
  description?: string
  dataScope: string
}

export interface RoleUpdatePayload {
  name: string
  description?: string
  dataScope: string
}

export interface DepartmentNodeVO {
  id: number
  parentId: number
  name: string
  code: string
  depth: number
  sort: number
  leaderUserId: number
  leaderName: string
  status: number
  children: DepartmentNodeVO[]
}

export interface DepartmentCreatePayload {
  parentId?: number
  name: string
  code: string
  sort?: number
  leaderUserId?: number
}

export interface DepartmentUpdatePayload {
  name: string
  sort?: number
  leaderUserId?: number
}

export interface PermissionNodeVO {
  id: number
  parentId: number
  code: string
  name: string
  /** MENU / API */
  type: string
  module: string
  sort: number
  children: PermissionNodeVO[]
}

export interface ConfigVO {
  configKey: string
  configValue: string
  valueType: string
  description: string
  updatedAt: string
}

export interface ConfigItemPayload {
  configKey: string
  configValue: string
  valueType: string
}

export interface ConfigUpdatePayload {
  items: ConfigItemPayload[]
}

export interface AuditLogVO {
  id: number
  operatorId: number
  operatorName: string
  action: string
  resourceType: string
  resourceId: string
  httpMethod: string
  requestPath: string
  ip: string
  detail: string
  /** 1 成功 / 0 失败 */
  success: number
  errorMessage: string
  traceId: string
  createdAt: string
}

export interface AuditQuery {
  operatorId?: number
  action?: string
  resourceType?: string
  from?: string
  to?: string
  pageNum?: number
  pageSize?: number
}

/* ============================ 死信消息 ============================ */

export interface DeadLetterMessageVO {
  id: number
  messageId: string | null
  eventType: string | null
  originalExchange: string | null
  routingKey: string | null
  payload: string
  exceptionMessage: string | null
  /** PENDING / REPLAYED / IGNORED / FAILED */
  status: string
  replayCount: number
  replayedBy: number | null
  lastError: string | null
  replayedAt: string | null
  createdAt: string
  updatedAt: string
}

export interface DeadLetterQuery {
  status?: string
  keyword?: string
  pageNum?: number
  pageSize?: number
}

/* ============================ 工单 ============================ */

export interface TicketListItemVO {
  id: number
  ticketNo: string
  title: string
  type: string
  priority: string
  status: string
  applicantName: string
  assigneeName: string
  departmentName: string
  slaStatus: string
  createdAt: string
  updatedAt: string
}

export interface TicketAttachmentItem {
  id: number
  fileName: string
  fileSize: number
  contentType: string
  uploaderId: number
  uploaderName: string | null
  createdAt: string
  /** 服务端计算的删除权限，前端不自行推断 */
  canDelete: boolean
}

export interface TicketDetailVO {
  id: number
  ticketNo: string
  title: string
  description: string
  type: string
  priority: string
  status: string
  source: string
  issueCategory: string
  applicant: { id: number; name: string; departmentId: number; departmentName: string } | null
  assignee: { id: number; name: string } | null
  firstResponseAt: string | null
  firstResponseDueAt: string | null
  resolvedAt: string | null
  confirmedAt: string | null
  closedAt: string | null
  resolveDueAt: string | null
  slaStatus: string
  reopenCount: number
  attachments: TicketAttachmentItem[]
  /** 服务端计算的可执行动作，前端不得自行推断 */
  allowedActions: string[]
  version: number
  createdAt: string
  updatedAt: string
}

export interface TicketCommentVO {
  id: number
  ticketId: number
  userId: number
  userName: string
  content: string
  type: string
  /** 1 内部评论 / 0 公开评论 */
  internal: number
  createdAt: string
}

export interface TicketHistoryVO {
  id: number
  action: string
  fromStatus: string
  toStatus: string
  operatorId: number
  operatorType: string
  operatorName: string
  fromAssigneeId: number
  toAssigneeId: number
  remark: string
  createdAt: string
}

export interface AssigneeVO {
  id: number
  name: string
  departmentName: string
  activeTicketCount: number
}

export interface TicketQuery {
  keyword?: string
  status?: string
  type?: string
  priority?: string
  assigneeId?: number
  applicantId?: number
  departmentId?: number
  slaStatus?: string
  createdFrom?: string
  createdTo?: string
  pageNum?: number
  pageSize?: number
  sortBy?: string
  sortOrder?: string
}

export interface TicketCreatePayload {
  title: string
  description: string
  type: string
  priority?: string
}

export interface TicketUpdatePayload {
  title?: string
  description?: string
  type?: string
  priority?: string
  issueCategory?: string
  expectedVersion?: number
}

export interface TicketAssignPayload {
  assigneeId: number
  remark?: string
  expectedVersion?: number
}

export interface TicketVersionPayload {
  expectedVersion?: number
}

export interface TicketResolvePayload {
  solution: string
  expectedVersion?: number
}

export interface TicketConfirmPayload {
  comment?: string
  expectedVersion?: number
}

export interface TicketReasonPayload {
  reason: string
  expectedVersion?: number
}

export interface TicketClosePayload {
  remark?: string
  expectedVersion?: number
}

export interface TicketCommentPayload {
  content: string
  internal?: boolean
}

export interface TicketCommentQuery {
  includeInternal?: boolean
  pageNum?: number
  pageSize?: number
}

export interface TicketHistoryQuery {
  pageNum?: number
  pageSize?: number
  sortOrder?: string
}

/** 异步 AI 任务受理结果 */
export interface AiTaskVO {
  taskId: number
  taskNo: string
}

/* ============================ 知识库 ============================ */

export interface KnowledgeCategoryNodeVO {
  id: number
  parentId: number
  name: string
  code: string
  sort: number
  status: number
  children: KnowledgeCategoryNodeVO[]
}

export interface KnowledgeCategoryCreatePayload {
  parentId?: number
  name: string
  code: string
  sort?: number
  status?: number
}

export interface KnowledgeCategoryUpdatePayload {
  name: string
  code: string
  parentId?: number
  sort?: number
  status?: number
}

export interface KnowledgeDocumentListItemVO {
  id: number
  title: string
  originalName: string
  categoryId: number
  docType: string
  fileSize: number
  parseStatus: string
  chunkCount: number
  /** 1 启用 / 0 停用 */
  enabled: number
  version: number
  uploadedBy: number
  createdAt: string
  updatedAt: string
}

export interface KnowledgeDocumentDetailVO extends KnowledgeDocumentListItemVO {
  parseError: string | null
  parsedAt: string | null
}

export interface KnowledgeDocumentQuery {
  keyword?: string
  categoryId?: number
  parseStatus?: string
  enabled?: boolean
  pageNum?: number
  pageSize?: number
}

export interface KnowledgeDocumentUpdatePayload {
  title: string
  categoryId?: number
}

/** 上传受理结果：解析与向量入库异步完成 */
export interface KnowledgeDocumentUploadVO {
  id: number
  parseStatus: string
}

export interface KnowledgeSearchItemVO {
  documentId: number
  documentTitle: string
  chunkIndex: number
  score: number
  snippet: string
}

export interface KnowledgeSearchPayload {
  query: string
  topK?: number
  categoryIds?: number[]
  scoreThreshold?: number
}

export interface KnowledgeSearchResultVO {
  list: KnowledgeSearchItemVO[]
}

/* ============================ AI 助手 ============================ */

export interface ConversationVO {
  id: number
  /** 新会话标题为空，由后端在首条用户消息后异步生成 */
  title: string | null
  mode: string
  messageCount: number
  lastMessageAt: string | null
  createdAt: string
}

export interface ConversationCreatePayload {
  title?: string
  mode?: string
}

export interface AiMessageVO {
  id: number
  role: 'user' | 'assistant'
  content: string
  /** 引用来源 JSON 数组，未命中知识库时为 null */
  citations: unknown
  modelName: string | null
  promptTokens: number | null
  completionTokens: number | null
  latencyMs: number | null
  createdAt: string
}

export interface MessagePageVO {
  list: AiMessageVO[]
  hasMore: boolean
}

export interface MessageQuery {
  beforeId?: number
  pageSize?: number
}

export interface SendMessagePayload {
  content: string
  ticketId?: number
}

export interface CitationItem {
  documentId: number
  documentTitle: string
  chunkIndex: number
  score?: number
}

export interface SendMessageVO {
  userMessageId: number
  assistantMessageId: number
  content: string
  citations: CitationItem[]
  modelName: string
  latencyMs: number
  runNo: string
  /** 降级回答（未命中知识库或模型失败） */
  degraded: boolean
}

/** 工单 AI 建议的结构化内容 */
export interface SuggestionContent {
  suggestedType?: string
  suggestedPriority?: string
  issueCategory?: string
  reason?: string
}

export interface SuggestionVO {
  id: number
  type: 'CLASSIFY' | 'DIAGNOSIS'
  content: SuggestionContent | Record<string, unknown>
  confidence: number
  adopted: boolean
  createdAt: string
}

/** SSE 事件回调集合 */
export interface StreamMessageHandlers {
  onMessage: (delta: string) => void
  onCitation: (citation: CitationItem) => void
  onDone: (done: StreamDonePayload) => void
  onError: (err: { code: number; message: string }) => void
}

/** done 事件载荷：可选字段由 Python 提供 */
export interface StreamDonePayload {
  assistantMessageId: number | null
  runNo: string
  degraded: boolean
  modelName?: string
  content?: string
  citations?: CitationItem[]
}

/* ============================ Agent 工作流 ============================ */

export interface WorkflowVO {
  id: number
  code: string
  name: string
  description: string
  status: string
  version: number
  timeoutSeconds: number
  maxRetries: number
  createdAt: string
  updatedAt: string
}

export interface WorkflowDetailVO extends WorkflowVO {
  /** 图结构（节点与条件边） */
  graphSpec: unknown
}

export interface WorkflowCreatePayload {
  code: string
  name: string
  description?: string
  /** 内置模板：CHAT / TRIAGE */
  template: string
}

export interface WorkflowUpdatePayload {
  name?: string
  description?: string
  timeoutSeconds?: number
  maxRetries?: number
}

export interface RunListItemVO {
  id: number
  runNo: string
  workflowCode: string
  workflowName: string
  workflowVersion: number
  triggerType: string
  triggerUserId: number
  bizType: string
  bizId: number
  status: string
  currentNode: string
  errorMessage: string
  traceId: string
  startedAt: string | null
  finishedAt: string | null
  durationMs: number | null
  createdAt: string
}

export interface RunDetailVO extends RunListItemVO {
  input: unknown
  output: unknown
}

export interface RunStepVO {
  nodeName: string
  nodeType: string
  seq: number
  status: string
  tokenUsage: number | null
  durationMs: number | null
  errorMessage: string
  startedAt: string | null
  finishedAt: string | null
}

export interface RunQuery {
  workflowCode?: string
  status?: string
  bizType?: string
  bizId?: number
  startTime?: string
  endTime?: string
  pageNum?: number
  pageSize?: number
}

export interface RunTriggerPayload {
  input?: Record<string, unknown>
  bizType?: string
  bizId?: number
}

export interface RunTriggerVO {
  runNo: string
}

/* ============================ 工作台与分析 ============================ */

export interface AnalyticsOverviewVO {
  totalTickets: number
  openTickets: number
  avgFirstResponseMinutes: number | null
  avgResolveHours: number | null
  slaRate: number | null
  slaBreachedCount: number
  aiSuggestionCount: number
  aiAdoptionRate: number | null
}

export interface DashboardSummaryVO {
  myOpenTickets: number | null
  myPendingConfirm: number | null
  poolTickets: number | null
  assignedToMe: number | null
  slaAtRisk: number | null
  recentTickets: TicketListItemVO[]
  global: AnalyticsOverviewVO | null
}

export interface TrendPointVO {
  bucket: string
  total: number
}

export interface DistributionItemVO {
  key: string
  label: string
  total: number
}

export interface SlaMetricsVO {
  closedCount: number
  breachedCount: number
  slaRate: number | null
  avgFirstResponseMinutes: number | null
  avgResolveHours: number | null
}

export interface AiMetricsVO {
  suggestionCount: number
  adoptedCount: number
  adoptionRate: number | null
  taskCount: number
  taskSuccessRate: number | null
  runCount: number
  runSuccessRate: number | null
}

export interface DashboardSummaryQuery {
  range?: string
}

export interface TrendQuery {
  range?: string
  granularity?: string
}

export interface DistributionQuery {
  dimension?: string
  range?: string
}

/* ============================ 站内通知 ============================ */

export interface NotificationVO {
  id: number
  type: string
  title: string
  content: string
  bizType: string
  bizId: number
  /** 1 已读 / 0 未读 */
  readFlag: number
  readAt: string | null
  createdAt: string
}

export interface NotificationQuery {
  unreadOnly?: boolean
  pageNum?: number
  pageSize?: number
}

export interface UnreadCountVO {
  count: number
}
