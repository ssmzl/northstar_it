/**
 * 字典与权限码常量：与后端枚举保持一致，页面统一从这里取展示文案与标签颜色。
 */
export interface Option {
  value: string | number
  label: string
  tagType?: 'primary' | 'success' | 'info' | 'warning' | 'danger'
}

/** 工单状态 */
export const TICKET_STATUS_OPTIONS: Option[] = [
  { value: 'PENDING_ASSIGN', label: '待分派', tagType: 'warning' },
  { value: 'PENDING_PROCESS', label: '待处理', tagType: 'warning' },
  { value: 'PROCESSING', label: '处理中', tagType: 'primary' },
  { value: 'PENDING_CONFIRM', label: '待用户确认', tagType: 'warning' },
  { value: 'RESOLVED', label: '已解决', tagType: 'success' },
  { value: 'CLOSED', label: '已关闭', tagType: 'info' },
  { value: 'REJECTED', label: '已驳回', tagType: 'danger' },
  { value: 'CANCELLED', label: '已撤销', tagType: 'info' },
]

/** 工单优先级 */
export const TICKET_PRIORITY_OPTIONS: Option[] = [
  { value: 'LOW', label: '低', tagType: 'info' },
  { value: 'MEDIUM', label: '中', tagType: 'primary' },
  { value: 'HIGH', label: '高', tagType: 'warning' },
  { value: 'URGENT', label: '紧急', tagType: 'danger' },
]

/** 工单类型 */
export const TICKET_TYPE_OPTIONS: Option[] = [
  { value: 'INCIDENT', label: '故障报修' },
  { value: 'ACCESS_REQUEST', label: '权限申请' },
  { value: 'SERVICE_REQUEST', label: '服务请求' },
]

/** SLA 状态：ATTENTION 仅用于列表筛选，表示“未关闭且临期或已超时” */
export const SLA_STATUS_OPTIONS: Option[] = [
  { value: 'NORMAL', label: '正常', tagType: 'success' },
  { value: 'AT_RISK', label: '临期', tagType: 'warning' },
  { value: 'BREACHED', label: '超时', tagType: 'danger' },
  { value: 'ATTENTION', label: '临期 / 超时', tagType: 'danger' },
]

/** 工单可执行动作 */
export const TICKET_ACTION_OPTIONS: Option[] = [
  { value: 'ASSIGN', label: '分派' },
  { value: 'CLAIM', label: '领取' },
  { value: 'START', label: '受理' },
  { value: 'RESOLVE', label: '提交方案' },
  { value: 'CONFIRM', label: '确认解决' },
  { value: 'REOPEN', label: '重新打开' },
  { value: 'REJECT', label: '驳回' },
  { value: 'CLOSE', label: '关闭' },
  { value: 'CANCEL', label: '撤销' },
  { value: 'EDIT', label: '编辑' },
  { value: 'COMMENT', label: '评论' },
]

/** 操作历史动作文案（含系统自动动作） */
export const TICKET_ACTION_LABELS: Record<string, string> = {
  CREATE: '创建',
  ASSIGN: '分派',
  CLAIM: '领取',
  START: '受理',
  RESOLVE: '提交方案',
  CONFIRM: '确认解决',
  AUTO_CONFIRM: '自动确认',
  AUTO_CLOSE: '自动归档',
  REOPEN: '重新打开',
  REJECT: '驳回',
  CLOSE: '关闭',
  CANCEL: '撤销',
  EDIT: '编辑',
  COMMENT: '评论',
  DELETE_COMMENT: '删除评论',
  SLA_WARN: 'SLA 预警',
}

/** 知识文档解析状态 */
export const PARSE_STATUS_OPTIONS: Option[] = [
  { value: 'UPLOADED', label: '待解析', tagType: 'info' },
  { value: 'PARSING', label: '解析中', tagType: 'warning' },
  { value: 'PARSED', label: '已解析', tagType: 'success' },
  { value: 'FAILED', label: '解析失败', tagType: 'danger' },
]

/** Agent 运行状态 */
export const RUN_STATUS_OPTIONS: Option[] = [
  { value: 'PENDING', label: '排队中', tagType: 'info' },
  { value: 'RUNNING', label: '运行中', tagType: 'primary' },
  { value: 'SUCCESS', label: '成功', tagType: 'success' },
  { value: 'FAILED', label: '失败', tagType: 'danger' },
  { value: 'TIMEOUT', label: '超时', tagType: 'warning' },
  { value: 'CANCELED', label: '已取消', tagType: 'info' },
]

/** 工作流状态 */
export const WORKFLOW_STATUS_OPTIONS: Option[] = [
  { value: 'DRAFT', label: '草稿', tagType: 'info' },
  { value: 'PUBLISHED', label: '已发布', tagType: 'success' },
  { value: 'DISABLED', label: '已停用', tagType: 'info' },
]

/** 用户状态 */
export const USER_STATUS_OPTIONS: Option[] = [
  { value: 1, label: '启用', tagType: 'success' },
  { value: 0, label: '禁用', tagType: 'info' },
]

/** 数据范围 */
export const DATA_SCOPE_OPTIONS: Option[] = [
  { value: 'ALL', label: '全部数据' },
  { value: 'DEPT', label: '本部门' },
  { value: 'SELF', label: '仅本人' },
]

/** 配置值类型 */
export const CONFIG_VALUE_TYPE_OPTIONS: Option[] = [
  { value: 'STRING', label: 'STRING' },
  { value: 'NUMBER', label: 'NUMBER' },
  { value: 'BOOLEAN', label: 'BOOLEAN' },
  { value: 'JSON', label: 'JSON' },
]

/** 站内通知类型 */
export const NOTIFICATION_TYPE_OPTIONS: Option[] = [
  { value: 'TICKET_CREATED', label: '工单创建' },
  { value: 'TICKET_ASSIGNED', label: '工单分派' },
  { value: 'TICKET_STATUS_CHANGED', label: '状态变更' },
  { value: 'TICKET_COMMENT', label: '工单评论' },
  { value: 'SLA_WARNING', label: 'SLA 预警' },
  { value: 'AI_ANALYSIS_COMPLETED', label: 'AI 分析完成' },
  { value: 'DOCUMENT_PARSE_FAILED', label: '文档解析失败' },
]

/** 会话模式 */
export const CONVERSATION_MODE_OPTIONS: Option[] = [
  { value: 'AUTO', label: '自动' },
  { value: 'KNOWLEDGE_QA', label: '知识问答' },
  { value: 'TICKET_ASSIST', label: '工单辅助' },
]

/** 工单 AI 建议类型 */
export const SUGGESTION_TYPE_OPTIONS: Option[] = [
  { value: 'CLASSIFY', label: '分类建议' },
  { value: 'DIAGNOSIS', label: '诊断建议' },
]

/** 死信消息处理状态 */
export const DEAD_LETTER_STATUS_OPTIONS: Option[] = [
  { value: 'PENDING', label: '待处理', tagType: 'warning' },
  { value: 'REPLAYED', label: '已重放', tagType: 'success' },
  { value: 'IGNORED', label: '已忽略', tagType: 'info' },
  { value: 'FAILED', label: '重放失败', tagType: 'danger' },
]

/** 取字典文案：未知值原样输出，无值显示 '—' */
export function labelOf(options: Option[], value: string | number | null | undefined): string {
  if (value === null || value === undefined || value === '') {
    return '—'
  }
  const matched = options.find((item) => item.value === value)
  return matched ? matched.label : String(value)
}

/** 权限码：与后端 sys_permission.code 一致 */
export const PERMISSIONS = {
  ticketCreate: 'ticket:create',
  ticketRead: 'ticket:read',
  ticketReadPool: 'ticket:read:pool',
  ticketUpdate: 'ticket:update',
  ticketPriorityUpdate: 'ticket:priority:update',
  ticketAssign: 'ticket:assign',
  ticketAccept: 'ticket:accept',
  ticketResolve: 'ticket:resolve',
  ticketConfirm: 'ticket:confirm',
  ticketReopen: 'ticket:reopen',
  ticketReject: 'ticket:reject',
  ticketClose: 'ticket:close',
  ticketCancel: 'ticket:cancel',
  ticketComment: 'ticket:comment',
  ticketCommentInternal: 'ticket:comment:internal',
  ticketAttachment: 'ticket:attachment',
  ticketAiAnalyze: 'ticket:ai:analyze',
  ticketAiAdopt: 'ticket:ai:adopt',
  knowledgeRead: 'knowledge:read',
  knowledgeDocumentManage: 'knowledge:document:manage',
  knowledgeCategoryManage: 'knowledge:category:manage',
  knowledgeSearch: 'knowledge:search',
  aiChat: 'ai:chat',
  aiConversationRead: 'ai:conversation:read',
  agentWorkflowRead: 'agent:workflow:read',
  agentWorkflowManage: 'agent:workflow:manage',
  agentRunExecute: 'agent:run:execute',
  notificationRead: 'notification:read',
  analyticsView: 'analytics:view',
  analyticsExport: 'analytics:export',
  systemUserManage: 'system:user:manage',
  systemDepartmentManage: 'system:department:manage',
  systemRoleManage: 'system:role:manage',
  systemPermissionRead: 'system:permission:read',
  systemConfigManage: 'system:config:manage',
  systemAuditRead: 'system:audit:read',
  systemMqManage: 'system:mq:manage',
} as const
