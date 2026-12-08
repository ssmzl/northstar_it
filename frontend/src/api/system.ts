import { del, get, post, put } from '@/api/http'
import type {
  AuditLogVO,
  AuditQuery,
  ConfigItemPayload,
  ConfigVO,
  DeadLetterMessageVO,
  DeadLetterQuery,
  DepartmentCreatePayload,
  DepartmentNodeVO,
  DepartmentUpdatePayload,
  PageResult,
  PasswordResetVO,
  PermissionNodeVO,
  RoleCreatePayload,
  RoleQuery,
  RoleUpdatePayload,
  RoleVO,
  UserCreatePayload,
  UserQuery,
  UserUpdatePayload,
  UserVO,
} from '@/api/types'

/* ------------------------------ 用户 ------------------------------ */

/** 用户分页 */
export function fetchUsers(query: UserQuery): Promise<PageResult<UserVO>> {
  return get<PageResult<UserVO>>('/system/users', query)
}

/** 创建用户 */
export function createUser(payload: UserCreatePayload): Promise<UserVO> {
  return post<UserVO>('/system/users', payload)
}

/** 用户详情 */
export function fetchUser(id: number): Promise<UserVO> {
  return get<UserVO>(`/system/users/${id}`)
}

/** 修改用户资料 */
export function updateUser(id: number, payload: UserUpdatePayload): Promise<void> {
  return put<void>(`/system/users/${id}`, payload)
}

/** 启用 / 禁用用户：status 取值 1 / 0 */
export function updateUserStatus(id: number, status: number): Promise<void> {
  return put<void>(`/system/users/${id}/status`, { status })
}

/** 设置用户角色 */
export function updateUserRoles(id: number, roleIds: number[]): Promise<void> {
  return put<void>(`/system/users/${id}/roles`, { roleIds })
}

/** 重置密码：初始密码只返回一次 */
export function resetUserPassword(id: number): Promise<PasswordResetVO> {
  return post<PasswordResetVO>(`/system/users/${id}/reset-password`)
}

/** 删除用户 */
export function deleteUser(id: number): Promise<void> {
  return del<void>(`/system/users/${id}`)
}

/* ------------------------------ 部门 ------------------------------ */

/** 部门树 */
export function fetchDepartmentTree(): Promise<DepartmentNodeVO[]> {
  return get<DepartmentNodeVO[]>('/system/departments/tree')
}

/** 创建部门 */
export function createDepartment(payload: DepartmentCreatePayload): Promise<DepartmentNodeVO> {
  return post<DepartmentNodeVO>('/system/departments', payload)
}

/** 修改部门 */
export function updateDepartment(id: number, payload: DepartmentUpdatePayload): Promise<void> {
  return put<void>(`/system/departments/${id}`, payload)
}

/** 删除部门 */
export function deleteDepartment(id: number): Promise<void> {
  return del<void>(`/system/departments/${id}`)
}

/* ------------------------------ 角色 ------------------------------ */

/** 角色分页 */
export function fetchRoles(query: RoleQuery): Promise<PageResult<RoleVO>> {
  return get<PageResult<RoleVO>>('/system/roles', query)
}

/** 启用角色列表：用于下拉选择 */
export function fetchRoleOptions(): Promise<RoleVO[]> {
  return get<RoleVO[]>('/system/roles/options')
}

/** 角色详情 */
export function fetchRole(id: number): Promise<RoleVO> {
  return get<RoleVO>(`/system/roles/${id}`)
}

/** 创建角色 */
export function createRole(payload: RoleCreatePayload): Promise<RoleVO> {
  return post<RoleVO>('/system/roles', payload)
}

/** 修改角色 */
export function updateRole(id: number, payload: RoleUpdatePayload): Promise<void> {
  return put<void>(`/system/roles/${id}`, payload)
}

/** 删除角色 */
export function deleteRole(id: number): Promise<void> {
  return del<void>(`/system/roles/${id}`)
}

/** 设置角色权限 */
export function assignRolePermissions(id: number, permissionIds: number[]): Promise<void> {
  return put<void>(`/system/roles/${id}/permissions`, { permissionIds })
}

/* ------------------------------ 权限 / 配置 / 审计 ------------------------------ */

/** 权限树 */
export function fetchPermissionTree(): Promise<PermissionNodeVO[]> {
  return get<PermissionNodeVO[]>('/system/permissions/tree')
}

/** 配置列表 */
export function fetchConfigs(): Promise<ConfigVO[]> {
  return get<ConfigVO[]>('/system/configs')
}

/** 批量更新配置 */
export function updateConfigs(items: ConfigItemPayload[]): Promise<void> {
  return put<void>('/system/configs', { items })
}

/** 审计日志分页 */
export function fetchAuditLogs(query: AuditQuery): Promise<PageResult<AuditLogVO>> {
  return get<PageResult<AuditLogVO>>('/system/audit-logs', query)
}

/* ------------------------------ 死信消息 ------------------------------ */

/** 死信消息分页 */
export function fetchDeadLetters(
  query: DeadLetterQuery,
): Promise<PageResult<DeadLetterMessageVO>> {
  return get<PageResult<DeadLetterMessageVO>>('/system/mq/dead-letters', query)
}

/** 重放死信消息：按原始路由键重新投递 */
export function replayDeadLetter(id: number): Promise<DeadLetterMessageVO> {
  return post<DeadLetterMessageVO>(`/system/mq/dead-letters/${id}/replay`)
}

/** 忽略死信消息 */
export function ignoreDeadLetter(id: number): Promise<DeadLetterMessageVO> {
  return post<DeadLetterMessageVO>(`/system/mq/dead-letters/${id}/ignore`)
}
