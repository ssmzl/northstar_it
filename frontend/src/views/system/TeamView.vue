<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox, ElTree } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'

import EnumTag from '@/components/common/EnumTag.vue'
import PageHeader from '@/components/common/PageHeader.vue'
import { errorMessageOf } from '@/api/error'
import {
  assignRolePermissions,
  createDepartment,
  createRole,
  createUser,
  deleteDepartment,
  deleteRole,
  deleteUser,
  fetchDepartmentTree,
  fetchPermissionTree,
  fetchRole,
  fetchRoleOptions,
  fetchRoles,
  fetchUsers,
  resetUserPassword,
  updateDepartment,
  updateRole,
  updateUser,
  updateUserRoles,
  updateUserStatus,
} from '@/api/system'
import type {
  DepartmentCreatePayload,
  DepartmentNodeVO,
  DepartmentUpdatePayload,
  PermissionNodeVO,
  RoleCreatePayload,
  RoleUpdatePayload,
  RoleVO,
  UserCreatePayload,
  UserQuery,
  UserUpdatePayload,
  UserVO,
} from '@/api/types'
import { DATA_SCOPE_OPTIONS, PERMISSIONS, USER_STATUS_OPTIONS, labelOf } from '@/constants/enums'
import { useAuthStore } from '@/stores/auth'
import { formatDateTime } from '@/utils/format'

const PAGE_SIZE_OPTIONS = [10, 20, 50]
const DEFAULT_PAGE_SIZE = 20
/** 树形组件统一取 name 作为展示字段 */
const TREE_PROPS = { label: 'name', children: 'children' }
const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/
/** 与后端 DepartmentCreateRequest 保持一致 */
const DEPT_CODE_PATTERN = /^[A-Za-z0-9_-]+$/
/** 与后端 RoleCreateRequest 保持一致 */
const ROLE_CODE_PATTERN = /^[A-Z][A-Z0-9_]*$/
/** 根部门固定父级 ID */
const ROOT_DEPARTMENT_ID = 0
/** 部门负责人下拉：复用用户列表接口，限制 100 条 */
const LEADER_PAGE_SIZE = 100

const auth = useAuthStore()

/* ============================ 权限（仅控制展示，真正校验在后端） ============================ */

const canManageUser = computed(() => auth.has(PERMISSIONS.systemUserManage))
const canManageDepartment = computed(() => auth.has(PERMISSIONS.systemDepartmentManage))
const canManageRole = computed(() => auth.has(PERMISSIONS.systemRoleManage))
const currentUserId = computed(() => auth.user?.id ?? 0)

const activeTab = ref('users')

/** 角色列表 / 负责人下拉按标签页首次激活时加载，避免无权限账号一进页面就 403 */
const rolesLoaded = ref(false)
const leaderOptionsLoaded = ref(false)

/** el-table 插槽行类型较宽松，这里显式收窄为业务类型 */
function asUser(row: unknown): UserVO {
  return row as UserVO
}

function asDepartment(row: unknown): DepartmentNodeVO {
  return row as DepartmentNodeVO
}

function asRole(row: unknown): RoleVO {
  return row as RoleVO
}

/** 下拉清空后可能是 '' 或 undefined，统一收敛为有效 ID */
function toId(value: number | '' | undefined): number | undefined {
  return typeof value === 'number' && value > 0 ? value : undefined
}

/* ============================ 部门树（用户页筛选与部门页共用） ============================ */

const departments = ref<DepartmentNodeVO[]>([])
const departmentLoading = ref(false)
const departmentError = ref('')

const departmentMap = computed(() => {
  const map = new Map<number, DepartmentNodeVO>()
  const walk = (nodes: DepartmentNodeVO[]) => {
    nodes.forEach((node) => {
      map.set(node.id, node)
      if (node.children?.length) {
        walk(node.children)
      }
    })
  }
  walk(departments.value)
  return map
})

const departmentCount = computed(() => departmentMap.value.size)

async function loadDepartments() {
  departmentLoading.value = true
  departmentError.value = ''
  try {
    departments.value = (await fetchDepartmentTree()) ?? []
  } catch (error) {
    departments.value = []
    departmentError.value = errorMessageOf(error, '部门树加载失败，请稍后重试')
  } finally {
    departmentLoading.value = false
  }
}

/* ============================ 角色下拉（用户页使用） ============================ */

const roleOptions = ref<RoleVO[]>([])
const roleOptionsLoading = ref(false)

/**
 * 角色下拉仅用于筛选与分配：接口需要 system:role:manage，
 * 无权限时 403 直接静默降级为空列表，不阻塞用户页主流程。
 */
async function loadRoleOptions() {
  roleOptionsLoading.value = true
  try {
    roleOptions.value = (await fetchRoleOptions()) ?? []
  } catch {
    roleOptions.value = []
  } finally {
    roleOptionsLoading.value = false
  }
}

/* ============================ 用户列表 ============================ */

interface UserFilterState {
  keyword: string
  departmentId: number | '' | undefined
  status: number | '' | undefined
  roleId: number | '' | undefined
}

const userFilters = reactive<UserFilterState>({
  keyword: '',
  departmentId: undefined,
  status: undefined,
  roleId: undefined,
})

const users = ref<UserVO[]>([])
const userTotal = ref(0)
const userPageNum = ref(1)
const userPageSize = ref(DEFAULT_PAGE_SIZE)
const userLoading = ref(false)
const userError = ref('')

/** 请求序号：快速切换筛选时丢弃过期响应 */
let userLoadSeq = 0

const hasUserFilter = computed(
  () =>
    Boolean(userFilters.keyword.trim())
    || typeof userFilters.departmentId === 'number'
    || typeof userFilters.status === 'number'
    || typeof userFilters.roleId === 'number',
)

const userEmptyText = computed(() =>
  hasUserFilter.value ? '没有符合筛选条件的用户' : '暂无用户数据',
)

function buildUserQuery(): UserQuery {
  const query: UserQuery = {
    pageNum: userPageNum.value,
    pageSize: userPageSize.value,
  }
  const keyword = userFilters.keyword.trim()
  if (keyword) {
    query.keyword = keyword
  }
  if (typeof userFilters.departmentId === 'number') {
    query.departmentId = userFilters.departmentId
  }
  if (typeof userFilters.status === 'number') {
    query.status = userFilters.status
  }
  if (typeof userFilters.roleId === 'number') {
    query.roleId = userFilters.roleId
  }
  return query
}

async function loadUsers() {
  const seq = ++userLoadSeq
  userLoading.value = true
  userError.value = ''
  try {
    const page = await fetchUsers(buildUserQuery())
    if (seq !== userLoadSeq) {
      return
    }
    users.value = page.list ?? []
    userTotal.value = page.total ?? 0
    userPageNum.value = page.pageNum ?? userPageNum.value
    userPageSize.value = page.pageSize ?? userPageSize.value
  } catch (error) {
    if (seq !== userLoadSeq) {
      return
    }
    users.value = []
    userTotal.value = 0
    userError.value = errorMessageOf(error, '用户列表加载失败，请稍后重试')
  } finally {
    if (seq === userLoadSeq) {
      userLoading.value = false
    }
  }
}

function handleUserSearch() {
  userPageNum.value = 1
  void loadUsers()
}

function handleUserReset() {
  userFilters.keyword = ''
  userFilters.departmentId = undefined
  userFilters.status = undefined
  userFilters.roleId = undefined
  userPageNum.value = 1
  void loadUsers()
}

function handleUserPageChange(next: number) {
  if (next === userPageNum.value) {
    return
  }
  userPageNum.value = next
  void loadUsers()
}

function handleUserSizeChange(size: number) {
  userPageSize.value = size
  userPageNum.value = 1
  void loadUsers()
}

/** 用户增删改会影响角色用户数，已加载过角色列表时同步刷新 */
function refreshRoles() {
  if (rolesLoaded.value) {
    void loadRoles()
  }
}

/* ============================ 创建用户 ============================ */

const userCreateVisible = ref(false)
const userCreating = ref(false)
const userCreateFormRef = ref<FormInstance>()

const userCreateForm = reactive({
  username: '',
  realName: '',
  password: '',
  email: '',
  phone: '',
  departmentId: undefined as number | '' | undefined,
  jobTitle: '',
  roleIds: [] as number[],
})

const userCreateRules: FormRules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { max: 64, message: '用户名不超过 64 个字符', trigger: 'blur' },
  ],
  realName: [
    { required: true, message: '请输入姓名', trigger: 'blur' },
    { max: 64, message: '姓名不超过 64 个字符', trigger: 'blur' },
  ],
  password: [
    { required: true, message: '请输入初始密码', trigger: 'blur' },
    {
      trigger: 'blur',
      validator: (_rule, value, callback) => {
        const text = typeof value === 'string' ? value : ''
        if (text.length < 8 || text.length > 32) {
          callback(new Error('初始密码长度需为 8-32 位'))
          return
        }
        if (!/[A-Za-z]/.test(text) || !/\d/.test(text)) {
          callback(new Error('初始密码需同时包含字母和数字'))
          return
        }
        callback()
      },
    },
  ],
  email: [
    {
      trigger: 'blur',
      validator: (_rule, value, callback) => {
        const text = typeof value === 'string' ? value.trim() : ''
        if (text && !EMAIL_PATTERN.test(text)) {
          callback(new Error('邮箱格式不正确'))
          return
        }
        callback()
      },
    },
  ],
  phone: [{ max: 32, message: '手机号不超过 32 个字符', trigger: 'blur' }],
  jobTitle: [{ max: 64, message: '职位不超过 64 个字符', trigger: 'blur' }],
}

function resetUserCreateForm() {
  userCreateForm.username = ''
  userCreateForm.realName = ''
  userCreateForm.password = ''
  userCreateForm.email = ''
  userCreateForm.phone = ''
  userCreateForm.departmentId = undefined
  userCreateForm.jobTitle = ''
  userCreateForm.roleIds = []
  userCreateFormRef.value?.clearValidate()
}

function openUserCreate() {
  if (!canManageUser.value) {
    ElMessage.warning('无用户管理权限')
    return
  }
  resetUserCreateForm()
  userCreateVisible.value = true
}

async function submitUserCreate() {
  if (!userCreateFormRef.value || userCreating.value) {
    return
  }
  const valid = await userCreateFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  userCreating.value = true
  try {
    const payload: UserCreatePayload = {
      username: userCreateForm.username.trim(),
      realName: userCreateForm.realName.trim(),
      password: userCreateForm.password,
    }
    const email = userCreateForm.email.trim()
    if (email) {
      payload.email = email
    }
    const phone = userCreateForm.phone.trim()
    if (phone) {
      payload.phone = phone
    }
    const departmentId = toId(userCreateForm.departmentId)
    if (departmentId !== undefined) {
      payload.departmentId = departmentId
    }
    const jobTitle = userCreateForm.jobTitle.trim()
    if (jobTitle) {
      payload.jobTitle = jobTitle
    }
    if (userCreateForm.roleIds.length > 0) {
      payload.roleIds = [...userCreateForm.roleIds]
    }
    await createUser(payload)
    ElMessage.success('用户已创建')
    userCreateVisible.value = false
    userPageNum.value = 1
    await loadUsers()
    refreshRoles()
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '创建用户失败，请稍后重试'))
  } finally {
    userCreating.value = false
  }
}

/* ============================ 编辑用户 ============================ */

const userEditVisible = ref(false)
const userEditing = ref(false)
const userEditFormRef = ref<FormInstance>()
const userEditTarget = ref<UserVO | null>(null)

const userEditForm = reactive({
  realName: '',
  email: '',
  phone: '',
  departmentId: undefined as number | '' | undefined,
  jobTitle: '',
})

const userEditRules: FormRules = {
  realName: [
    { required: true, message: '请输入姓名', trigger: 'blur' },
    { max: 64, message: '姓名不超过 64 个字符', trigger: 'blur' },
  ],
  email: [
    {
      trigger: 'blur',
      validator: (_rule, value, callback) => {
        const text = typeof value === 'string' ? value.trim() : ''
        if (text && !EMAIL_PATTERN.test(text)) {
          callback(new Error('邮箱格式不正确'))
          return
        }
        callback()
      },
    },
  ],
  phone: [{ max: 32, message: '手机号不超过 32 个字符', trigger: 'blur' }],
  jobTitle: [{ max: 64, message: '职位不超过 64 个字符', trigger: 'blur' }],
}

function resetUserEditForm() {
  userEditTarget.value = null
  userEditForm.realName = ''
  userEditForm.email = ''
  userEditForm.phone = ''
  userEditForm.departmentId = undefined
  userEditForm.jobTitle = ''
  userEditFormRef.value?.clearValidate()
}

function openUserEdit(row: UserVO) {
  userEditTarget.value = row
  userEditForm.realName = row.realName ?? ''
  userEditForm.email = row.email ?? ''
  userEditForm.phone = row.phone ?? ''
  userEditForm.departmentId = row.departmentId || undefined
  userEditForm.jobTitle = row.jobTitle ?? ''
  userEditFormRef.value?.clearValidate()
  userEditVisible.value = true
}

async function submitUserEdit() {
  const target = userEditTarget.value
  if (!userEditFormRef.value || !target || userEditing.value) {
    return
  }
  const valid = await userEditFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  userEditing.value = true
  try {
    const payload: UserUpdatePayload = {
      realName: userEditForm.realName.trim(),
      email: userEditForm.email.trim(),
      phone: userEditForm.phone.trim(),
      jobTitle: userEditForm.jobTitle.trim(),
    }
    const departmentId = toId(userEditForm.departmentId)
    if (departmentId !== undefined) {
      payload.departmentId = departmentId
    }
    await updateUser(target.id, payload)
    ElMessage.success('用户资料已更新')
    userEditVisible.value = false
    await loadUsers()
    refreshRoles()
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '更新用户资料失败，请稍后重试'))
  } finally {
    userEditing.value = false
  }
}

/* ============================ 分配角色 ============================ */

const userRoleVisible = ref(false)
const userRoleSaving = ref(false)
const userRoleTarget = ref<UserVO | null>(null)
const userRoleIds = ref<number[]>([])

function openUserRoles(row: UserVO) {
  userRoleTarget.value = row
  userRoleIds.value = [...(row.roleIds ?? [])]
  userRoleVisible.value = true
}

async function submitUserRoles() {
  const target = userRoleTarget.value
  if (!target || userRoleSaving.value) {
    return
  }
  userRoleSaving.value = true
  try {
    await updateUserRoles(target.id, [...userRoleIds.value])
    ElMessage.success('角色已更新')
    userRoleVisible.value = false
    await loadUsers()
    refreshRoles()
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '分配角色失败，请稍后重试'))
  } finally {
    userRoleSaving.value = false
  }
}

/* ============================ 启停 / 重置密码 / 删除 ============================ */

async function handleToggleStatus(row: UserVO) {
  const nextStatus = row.status === 1 ? 0 : 1
  if (nextStatus === 0 && row.id === currentUserId.value) {
    ElMessage.warning('不能禁用当前登录账号')
    return
  }
  const actionText = nextStatus === 1 ? '启用' : '禁用'
  try {
    await ElMessageBox.confirm(
      nextStatus === 0
        ? `确定禁用用户「${row.realName}」？禁用后该账号无法登录，已签发的令牌将失效。`
        : `确定启用用户「${row.realName}」？启用后该账号可正常登录。`,
      `${actionText}用户`,
      { type: 'warning', confirmButtonText: actionText, cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await updateUserStatus(row.id, nextStatus)
    ElMessage.success(`用户已${actionText}`)
    await loadUsers()
  } catch (error) {
    ElMessage.error(errorMessageOf(error, `${actionText}用户失败，请稍后重试`))
  }
}

const resetPasswordVisible = ref(false)
const resetPasswordText = ref('')

async function handleResetPassword(row: UserVO) {
  try {
    await ElMessageBox.confirm(
      `确定重置用户「${row.realName}」的密码？重置后旧密码立即失效，该账号的登录状态会被清除。`,
      '重置密码',
      { type: 'warning', confirmButtonText: '重置', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    const result = await resetUserPassword(row.id)
    // 初始密码只展示一次，不打印日志、不写入本地存储
    resetPasswordText.value = result.password
    resetPasswordVisible.value = true
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '重置密码失败，请稍后重试'))
  }
}

async function handleDeleteUser(row: UserVO) {
  if (row.id === currentUserId.value) {
    ElMessage.warning('不能删除当前登录账号')
    return
  }
  try {
    await ElMessageBox.confirm(
      `删除用户「${row.realName}」后不可恢复，其历史工单与审计记录仍会保留。确定继续？`,
      '删除用户',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteUser(row.id)
    ElMessage.success('用户已删除')
    if (users.value.length === 1 && userPageNum.value > 1) {
      userPageNum.value -= 1
    }
    await loadUsers()
    refreshRoles()
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '删除用户失败，请稍后重试'))
  }
}

/* ============================ 部门维护 ============================ */

type DepartmentMode = 'create' | 'edit'

const deptDialogVisible = ref(false)
const deptSubmitting = ref(false)
const deptFormRef = ref<FormInstance>()
const deptMode = ref<DepartmentMode>('create')
const deptEditingId = ref<number | null>(null)
const deptParentId = ref<number>(ROOT_DEPARTMENT_ID)

const deptForm = reactive({
  name: '',
  code: '',
  sort: 0,
  leaderUserId: undefined as number | '' | undefined,
})

const deptRules: FormRules = {
  name: [
    { required: true, message: '请输入部门名称', trigger: 'blur' },
    { max: 64, message: '部门名称不超过 64 个字符', trigger: 'blur' },
  ],
  code: [
    { required: true, message: '请输入部门编码', trigger: 'blur' },
    { max: 64, message: '部门编码不超过 64 个字符', trigger: 'blur' },
    { pattern: DEPT_CODE_PATTERN, message: '编码只能包含字母、数字、下划线与中划线', trigger: 'blur' },
  ],
}

const deptDialogTitle = computed(() => {
  if (deptMode.value === 'edit') {
    return '编辑部门'
  }
  return deptParentId.value === ROOT_DEPARTMENT_ID ? '新增根部门' : '新增子部门'
})

/** 上级部门只读展示：根部门显示「根部门」 */
const deptParentLabel = computed(() => {
  if (deptParentId.value === ROOT_DEPARTMENT_ID) {
    return '根部门'
  }
  return departmentMap.value.get(deptParentId.value)?.name ?? `#${deptParentId.value}`
})

const deptCodeLabel = computed(() => {
  if (deptEditingId.value === null) {
    return ''
  }
  return departmentMap.value.get(deptEditingId.value)?.code ?? ''
})

function resetDeptForm() {
  deptForm.name = ''
  deptForm.code = ''
  deptForm.sort = 0
  deptForm.leaderUserId = undefined
  deptEditingId.value = null
  deptFormRef.value?.clearValidate()
}

function openDeptCreateRoot() {
  if (!canManageDepartment.value) {
    ElMessage.warning('无部门管理权限')
    return
  }
  deptMode.value = 'create'
  deptParentId.value = ROOT_DEPARTMENT_ID
  resetDeptForm()
  deptDialogVisible.value = true
}

function openDeptCreateChild(node: DepartmentNodeVO) {
  if (!canManageDepartment.value) {
    ElMessage.warning('无部门管理权限')
    return
  }
  deptMode.value = 'create'
  deptParentId.value = node.id
  resetDeptForm()
  deptDialogVisible.value = true
}

function openDeptEdit(node: DepartmentNodeVO) {
  deptMode.value = 'edit'
  deptEditingId.value = node.id
  deptParentId.value = node.parentId ?? ROOT_DEPARTMENT_ID
  deptForm.name = node.name ?? ''
  deptForm.code = node.code ?? ''
  deptForm.sort = node.sort ?? 0
  deptForm.leaderUserId = node.leaderUserId || undefined
  deptFormRef.value?.clearValidate()
  deptDialogVisible.value = true
}

async function submitDept() {
  if (!deptFormRef.value || deptSubmitting.value) {
    return
  }
  const valid = await deptFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  deptSubmitting.value = true
  try {
    if (deptMode.value === 'edit' && deptEditingId.value !== null) {
      const payload: DepartmentUpdatePayload = {
        name: deptForm.name.trim(),
        sort: deptForm.sort,
      }
      const leaderUserId = toId(deptForm.leaderUserId)
      if (leaderUserId !== undefined) {
        payload.leaderUserId = leaderUserId
      }
      await updateDepartment(deptEditingId.value, payload)
      ElMessage.success('部门已更新')
    } else {
      const payload: DepartmentCreatePayload = {
        parentId: deptParentId.value,
        name: deptForm.name.trim(),
        code: deptForm.code.trim(),
        sort: deptForm.sort,
      }
      const leaderUserId = toId(deptForm.leaderUserId)
      if (leaderUserId !== undefined) {
        payload.leaderUserId = leaderUserId
      }
      await createDepartment(payload)
      ElMessage.success('部门已创建')
    }
    deptDialogVisible.value = false
    // 部门树同时驱动用户页的部门筛选与部门名称展示，统一刷新
    await Promise.all([loadDepartments(), loadUsers()])
  } catch (error) {
    // 编码重复、存在子部门等业务错误统一展示后端 message
    ElMessage.error(errorMessageOf(error, '保存部门失败，请稍后重试'))
  } finally {
    deptSubmitting.value = false
  }
}

async function handleDeleteDepartment(node: DepartmentNodeVO) {
  try {
    await ElMessageBox.confirm(
      `删除部门「${node.name}」后不可恢复。请确认该部门下已无用户与子部门。确定继续？`,
      '删除部门',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteDepartment(node.id)
    ElMessage.success('部门已删除')
    await Promise.all([loadDepartments(), loadUsers()])
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '删除部门失败，请稍后重试'))
  }
}

/* ============================ 部门负责人选项 ============================ */

const leaderOptions = ref<UserVO[]>([])
const leaderLoading = ref(false)

/** 负责人为可选字段：接口失败（如无用户查看权限）时静默降级为空列表 */
async function loadLeaderOptions() {
  leaderOptionsLoaded.value = true
  leaderLoading.value = true
  try {
    const page = await fetchUsers({ pageNum: 1, pageSize: LEADER_PAGE_SIZE, status: 1 })
    leaderOptions.value = page.list ?? []
  } catch {
    leaderOptions.value = []
  } finally {
    leaderLoading.value = false
  }
}

function leaderLabel(user: UserVO): string {
  return `${user.realName || user.username}（${user.username}）`
}

/* ============================ 角色列表 ============================ */

const roles = ref<RoleVO[]>([])
const roleTotal = ref(0)
const rolePageNum = ref(1)
const rolePageSize = ref(DEFAULT_PAGE_SIZE)
const roleLoading = ref(false)
const roleError = ref('')
const roleKeyword = ref('')

let roleLoadSeq = 0

async function loadRoles() {
  const seq = ++roleLoadSeq
  rolesLoaded.value = true
  roleLoading.value = true
  roleError.value = ''
  try {
    const keyword = roleKeyword.value.trim()
    const page = await fetchRoles({
      keyword: keyword || undefined,
      pageNum: rolePageNum.value,
      pageSize: rolePageSize.value,
    })
    if (seq !== roleLoadSeq) {
      return
    }
    roles.value = page.list ?? []
    roleTotal.value = page.total ?? 0
    rolePageNum.value = page.pageNum ?? rolePageNum.value
    rolePageSize.value = page.pageSize ?? rolePageSize.value
  } catch (error) {
    if (seq !== roleLoadSeq) {
      return
    }
    roles.value = []
    roleTotal.value = 0
    roleError.value = errorMessageOf(error, '角色列表加载失败，请稍后重试')
  } finally {
    if (seq === roleLoadSeq) {
      roleLoading.value = false
    }
  }
}

function handleRoleSearch() {
  rolePageNum.value = 1
  void loadRoles()
}

function handleRoleReset() {
  roleKeyword.value = ''
  rolePageNum.value = 1
  void loadRoles()
}

function handleRolePageChange(next: number) {
  if (next === rolePageNum.value) {
    return
  }
  rolePageNum.value = next
  void loadRoles()
}

function handleRoleSizeChange(size: number) {
  rolePageSize.value = size
  rolePageNum.value = 1
  void loadRoles()
}

/* ============================ 角色维护 ============================ */

type RoleMode = 'create' | 'edit'

const roleDialogVisible = ref(false)
const roleSubmitting = ref(false)
const roleFormRef = ref<FormInstance>()
const roleMode = ref<RoleMode>('create')
const roleEditingId = ref<number | null>(null)

const roleForm = reactive({
  code: '',
  name: '',
  description: '',
  dataScope: 'SELF',
})

const roleRules: FormRules = {
  code: [
    { required: true, message: '请输入角色编码', trigger: 'blur' },
    { max: 64, message: '角色编码不超过 64 个字符', trigger: 'blur' },
    {
      pattern: ROLE_CODE_PATTERN,
      message: '编码需为大写字母开头，仅含大写字母、数字与下划线',
      trigger: 'blur',
    },
  ],
  name: [
    { required: true, message: '请输入角色名称', trigger: 'blur' },
    { max: 64, message: '角色名称不超过 64 个字符', trigger: 'blur' },
  ],
  description: [{ max: 255, message: '描述不超过 255 个字符', trigger: 'blur' }],
  dataScope: [{ required: true, message: '请选择数据范围', trigger: 'change' }],
}

const roleDialogTitle = computed(() => (roleMode.value === 'edit' ? '编辑角色' : '新建角色'))

function resetRoleForm() {
  roleForm.code = ''
  roleForm.name = ''
  roleForm.description = ''
  roleForm.dataScope = 'SELF'
  roleEditingId.value = null
  roleFormRef.value?.clearValidate()
}

function openRoleCreate() {
  if (!canManageRole.value) {
    ElMessage.warning('无角色管理权限')
    return
  }
  roleMode.value = 'create'
  resetRoleForm()
  roleDialogVisible.value = true
}

function openRoleEdit(row: RoleVO) {
  roleMode.value = 'edit'
  roleEditingId.value = row.id
  roleForm.code = row.code ?? ''
  roleForm.name = row.name ?? ''
  roleForm.description = row.description ?? ''
  roleForm.dataScope = row.dataScope || 'SELF'
  roleFormRef.value?.clearValidate()
  roleDialogVisible.value = true
}

async function submitRole() {
  if (!roleFormRef.value || roleSubmitting.value) {
    return
  }
  const valid = await roleFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  roleSubmitting.value = true
  try {
    if (roleMode.value === 'edit' && roleEditingId.value !== null) {
      const payload: RoleUpdatePayload = {
        name: roleForm.name.trim(),
        description: roleForm.description.trim(),
        dataScope: roleForm.dataScope,
      }
      await updateRole(roleEditingId.value, payload)
      ElMessage.success('角色已更新')
    } else {
      const payload: RoleCreatePayload = {
        code: roleForm.code.trim(),
        name: roleForm.name.trim(),
        description: roleForm.description.trim(),
        dataScope: roleForm.dataScope,
      }
      await createRole(payload)
      ElMessage.success('角色已创建')
    }
    roleDialogVisible.value = false
    // 角色下拉与列表同为角色数据来源，变更后一起刷新
    await Promise.all([loadRoles(), loadRoleOptions()])
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '保存角色失败，请稍后重试'))
  } finally {
    roleSubmitting.value = false
  }
}

async function handleDeleteRole(row: RoleVO) {
  if (row.builtin === 1) {
    ElMessage.warning('内置角色不可删除')
    return
  }
  try {
    await ElMessageBox.confirm(
      `删除角色「${row.name}」后不可恢复，已分配该角色的用户将失去对应权限。确定继续？`,
      '删除角色',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await deleteRole(row.id)
    ElMessage.success('角色已删除')
    await Promise.all([loadRoles(), loadRoleOptions()])
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '删除角色失败，请稍后重试'))
  }
}

/* ============================ 角色权限分配 ============================ */

const permVisible = ref(false)
const permLoading = ref(false)
const permSaving = ref(false)
const permError = ref('')
const permTarget = ref<RoleVO | null>(null)
const permTree = ref<PermissionNodeVO[]>([])
const permTreeRef = ref<InstanceType<typeof ElTree>>()

function openPermissionDrawer(row: RoleVO) {
  if (!canManageRole.value) {
    ElMessage.warning('无角色管理权限')
    return
  }
  permTarget.value = row
  permTree.value = []
  permError.value = ''
  permVisible.value = true
  void loadPermissions()
}

async function loadPermissions() {
  const target = permTarget.value
  if (!target) {
    return
  }
  permLoading.value = true
  permError.value = ''
  try {
    const [tree, detail] = await Promise.all([fetchPermissionTree(), fetchRole(target.id)])
    permTree.value = tree ?? []
    // 等待树渲染完成后再回填选中项，避免 ref 尚未挂载
    await nextTick()
    permTreeRef.value?.setCheckedKeys(detail.permissionIds ?? [])
  } catch (error) {
    permTree.value = []
    permError.value = errorMessageOf(error, '权限数据加载失败，请稍后重试')
  } finally {
    permLoading.value = false
  }
}

async function submitPermissions() {
  const target = permTarget.value
  if (!target || !permTreeRef.value || permSaving.value) {
    return
  }
  // 半选节点代表父级菜单，需要一并提交
  const keys = [
    ...permTreeRef.value.getCheckedKeys(false),
    ...permTreeRef.value.getHalfCheckedKeys(),
  ]
  const permissionIds = Array.from(
    new Set(keys.map((key) => Number(key)).filter((id) => Number.isFinite(id))),
  )
  permSaving.value = true
  try {
    await assignRolePermissions(target.id, permissionIds)
    ElMessage.success('角色权限已更新，相关用户的权限缓存将自动刷新')
    permVisible.value = false
    await loadRoles()
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '保存权限失败，请稍后重试'))
  } finally {
    permSaving.value = false
  }
}

/* ============================ 生命周期 ============================ */

watch(activeTab, (tab) => {
  if (tab === 'roles' && !rolesLoaded.value) {
    void loadRoles()
  }
  if (tab === 'departments' && !leaderOptionsLoaded.value) {
    void loadLeaderOptions()
  }
})

onMounted(() => {
  void loadDepartments()
  void loadRoleOptions()
  void loadUsers()
})
</script>

<template>
  <PageHeader
    eyebrow="ORGANIZATION"
    title="组织与权限"
    sub="管理用户、部门与角色权限，变更立即生效。"
  />

  <section class="panel">
    <el-tabs v-model="activeTab" class="team-tabs">
      <!-- ============================ 用户 ============================ -->
      <el-tab-pane label="用户" name="users">
        <div class="tab-toolbar">
          <span class="tab-hint">共 {{ userTotal }} 名用户</span>
          <el-button v-if="canManageUser" type="primary" size="small" @click="openUserCreate">
            <el-icon><Plus /></el-icon>
            新建用户
          </el-button>
        </div>

        <el-form class="filter-form" :inline="true" @submit.prevent>
          <el-form-item label="关键字">
            <el-input
              v-model="userFilters.keyword"
              class="w-200"
              placeholder="用户名 / 姓名"
              clearable
              @keyup.enter="handleUserSearch"
            />
          </el-form-item>
          <el-form-item label="部门">
            <el-tree-select
              v-model="userFilters.departmentId"
              class="w-180"
              :data="departments"
              node-key="id"
              :props="TREE_PROPS"
              check-strictly
              clearable
              placeholder="全部部门"
            />
          </el-form-item>
          <el-form-item label="状态">
            <el-select v-model="userFilters.status" class="w-120" placeholder="全部状态" clearable>
              <el-option
                v-for="option in USER_STATUS_OPTIONS"
                :key="option.value"
                :label="option.label"
                :value="option.value"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="角色">
            <el-select
              v-model="userFilters.roleId"
              class="w-160"
              placeholder="全部角色"
              clearable
              filterable
              :loading="roleOptionsLoading"
            >
              <el-option
                v-for="role in roleOptions"
                :key="role.id"
                :label="role.name"
                :value="role.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item class="filter-actions">
            <el-button type="primary" @click="handleUserSearch">查询</el-button>
            <el-button @click="handleUserReset">重置</el-button>
          </el-form-item>
        </el-form>

        <p v-if="!roleOptionsLoading && roleOptions.length === 0" class="tab-note">
          角色下拉为空：当前账号没有角色查看权限或系统暂无可选角色，按角色筛选不可用。
        </p>

        <div v-if="userError" class="list-error">
          <el-alert :title="userError" type="error" :closable="false" show-icon />
          <el-button class="list-error-retry" @click="loadUsers">重试</el-button>
        </div>

        <el-table v-loading="userLoading" :data="users" row-key="id" class="data-table">
          <el-table-column prop="username" label="用户名" width="132" />
          <el-table-column label="姓名" width="110">
            <template #default="{ row }">{{ asUser(row).realName || '—' }}</template>
          </el-table-column>
          <el-table-column label="部门" width="150">
            <template #default="{ row }">{{ asUser(row).departmentName || '—' }}</template>
          </el-table-column>
          <el-table-column label="职位" width="140">
            <template #default="{ row }">{{ asUser(row).jobTitle || '—' }}</template>
          </el-table-column>
          <el-table-column label="角色" min-width="180">
            <template #default="{ row }">
              <span v-if="(asUser(row).roles ?? []).length > 0" class="tag-list">
                <el-tag
                  v-for="item in asUser(row).roles"
                  :key="item.id"
                  size="small"
                  type="info"
                  disable-transitions
                >
                  {{ item.name }}
                </el-tag>
              </span>
              <span v-else class="muted-text">—</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="92">
            <template #default="{ row }">
              <EnumTag kind="userStatus" :value="asUser(row).status" />
            </template>
          </el-table-column>
          <el-table-column label="最后登录" width="166">
            <template #default="{ row }">{{ formatDateTime(asUser(row).lastLoginAt) }}</template>
          </el-table-column>
          <el-table-column label="创建时间" width="166">
            <template #default="{ row }">{{ formatDateTime(asUser(row).createdAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="268" fixed="right">
            <template #default="{ row }">
              <span v-if="canManageUser" class="row-actions">
                <el-button link type="primary" size="small" @click="openUserEdit(asUser(row))">
                  编辑
                </el-button>
                <el-button link type="primary" size="small" @click="openUserRoles(asUser(row))">
                  角色
                </el-button>
                <el-button link type="primary" size="small" @click="handleResetPassword(asUser(row))">
                  重置密码
                </el-button>
                <el-button link type="primary" size="small" @click="handleToggleStatus(asUser(row))">
                  {{ asUser(row).status === 1 ? '禁用' : '启用' }}
                </el-button>
                <el-button link type="danger" size="small" @click="handleDeleteUser(asUser(row))">
                  删除
                </el-button>
              </span>
              <span v-else class="muted-text">—</span>
            </template>
          </el-table-column>

          <template #empty>
            <el-empty :description="userEmptyText" :image-size="72" />
          </template>
        </el-table>

        <div v-if="userTotal > 0" class="pager">
          <el-pagination
            :current-page="userPageNum"
            :page-size="userPageSize"
            :page-sizes="PAGE_SIZE_OPTIONS"
            :total="userTotal"
            background
            layout="total, sizes, prev, pager, next, jumper"
            @current-change="handleUserPageChange"
            @size-change="handleUserSizeChange"
          />
        </div>
      </el-tab-pane>

      <!-- ============================ 部门 ============================ -->
      <el-tab-pane label="部门" name="departments">
        <div class="tab-toolbar">
          <span class="tab-hint">共 {{ departmentCount }} 个部门</span>
          <el-button
            v-if="canManageDepartment"
            type="primary"
            size="small"
            @click="openDeptCreateRoot"
          >
            <el-icon><Plus /></el-icon>
            新增根部门
          </el-button>
        </div>

        <div v-if="departmentError" class="list-error">
          <el-alert :title="departmentError" type="error" :closable="false" show-icon />
          <el-button class="list-error-retry" @click="loadDepartments">重试</el-button>
        </div>

        <el-table
          v-loading="departmentLoading"
          :data="departments"
          row-key="id"
          :tree-props="{ children: 'children' }"
          default-expand-all
          class="data-table"
        >
          <el-table-column label="名称" min-width="220">
            <template #default="{ row }">
              <span class="dept-name">{{ asDepartment(row).name }}</span>
            </template>
          </el-table-column>
          <el-table-column label="编码" width="150">
            <template #default="{ row }">
              <span class="dept-code">{{ asDepartment(row).code || '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="负责人" width="130">
            <template #default="{ row }">{{ asDepartment(row).leaderName || '—' }}</template>
          </el-table-column>
          <el-table-column label="排序" width="80">
            <template #default="{ row }">{{ asDepartment(row).sort ?? 0 }}</template>
          </el-table-column>
          <el-table-column label="状态" width="92">
            <template #default="{ row }">
              <EnumTag kind="userStatus" :value="asDepartment(row).status" />
            </template>
          </el-table-column>
          <el-table-column label="操作" width="196" fixed="right">
            <template #default="{ row }">
              <span v-if="canManageDepartment" class="row-actions">
                <el-button
                  link
                  type="primary"
                  size="small"
                  @click="openDeptCreateChild(asDepartment(row))"
                >
                  新增子部门
                </el-button>
                <el-button link type="primary" size="small" @click="openDeptEdit(asDepartment(row))">
                  编辑
                </el-button>
                <el-button
                  link
                  type="danger"
                  size="small"
                  @click="handleDeleteDepartment(asDepartment(row))"
                >
                  删除
                </el-button>
              </span>
              <span v-else class="muted-text">—</span>
            </template>
          </el-table-column>

          <template #empty>
            <el-empty description="暂无部门数据" :image-size="72" />
          </template>
        </el-table>
      </el-tab-pane>

      <!-- ============================ 角色 ============================ -->
      <el-tab-pane label="角色" name="roles">
        <div class="tab-toolbar">
          <span class="tab-hint">共 {{ roleTotal }} 个角色</span>
          <el-button v-if="canManageRole" type="primary" size="small" @click="openRoleCreate">
            <el-icon><Plus /></el-icon>
            新建角色
          </el-button>
        </div>

        <el-form class="filter-form" :inline="true" @submit.prevent>
          <el-form-item label="关键字">
            <el-input
              v-model="roleKeyword"
              class="w-200"
              placeholder="角色编码 / 名称"
              clearable
              @keyup.enter="handleRoleSearch"
            />
          </el-form-item>
          <el-form-item class="filter-actions">
            <el-button type="primary" @click="handleRoleSearch">查询</el-button>
            <el-button @click="handleRoleReset">重置</el-button>
          </el-form-item>
        </el-form>

        <div v-if="roleError" class="list-error">
          <el-alert :title="roleError" type="error" :closable="false" show-icon />
          <el-button class="list-error-retry" @click="loadRoles">重试</el-button>
        </div>

        <el-table v-loading="roleLoading" :data="roles" row-key="id" class="data-table">
          <el-table-column label="编码" width="150">
            <template #default="{ row }">
              <span class="role-code">{{ asRole(row).code }}</span>
            </template>
          </el-table-column>
          <el-table-column label="名称" width="150">
            <template #default="{ row }">{{ asRole(row).name }}</template>
          </el-table-column>
          <el-table-column label="描述" min-width="220">
            <template #default="{ row }">
              <span class="role-desc" :title="asRole(row).description">
                {{ asRole(row).description || '—' }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="数据范围" width="110">
            <template #default="{ row }">
              {{ labelOf(DATA_SCOPE_OPTIONS, asRole(row).dataScope) }}
            </template>
          </el-table-column>
          <el-table-column label="内置" width="80">
            <template #default="{ row }">
              <el-tag
                :type="asRole(row).builtin === 1 ? 'warning' : 'info'"
                size="small"
                disable-transitions
              >
                {{ asRole(row).builtin === 1 ? '是' : '否' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="用户数" width="90">
            <template #default="{ row }">{{ asRole(row).userCount ?? 0 }}</template>
          </el-table-column>
          <el-table-column label="创建时间" width="166">
            <template #default="{ row }">{{ formatDateTime(asRole(row).createdAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="188" fixed="right">
            <template #default="{ row }">
              <span v-if="canManageRole" class="row-actions">
                <el-button link type="primary" size="small" @click="openRoleEdit(asRole(row))">
                  编辑
                </el-button>
                <el-button
                  link
                  type="primary"
                  size="small"
                  @click="openPermissionDrawer(asRole(row))"
                >
                  权限
                </el-button>
                <el-button
                  link
                  type="danger"
                  size="small"
                  :disabled="asRole(row).builtin === 1"
                  :title="asRole(row).builtin === 1 ? '内置角色不可删除' : ''"
                  @click="handleDeleteRole(asRole(row))"
                >
                  删除
                </el-button>
              </span>
              <span v-else class="muted-text">—</span>
            </template>
          </el-table-column>

          <template #empty>
            <el-empty description="暂无角色数据" :image-size="72" />
          </template>
        </el-table>

        <div v-if="roleTotal > 0" class="pager">
          <el-pagination
            :current-page="rolePageNum"
            :page-size="rolePageSize"
            :page-sizes="PAGE_SIZE_OPTIONS"
            :total="roleTotal"
            background
            layout="total, sizes, prev, pager, next, jumper"
            @current-change="handleRolePageChange"
            @size-change="handleRoleSizeChange"
          />
        </div>
      </el-tab-pane>
    </el-tabs>
  </section>

  <!-- ============================ 创建用户 ============================ -->
  <el-dialog
    v-model="userCreateVisible"
    title="新建用户"
    width="540px"
    :close-on-click-modal="false"
    @closed="resetUserCreateForm"
  >
    <el-form
      ref="userCreateFormRef"
      :model="userCreateForm"
      :rules="userCreateRules"
      label-width="88px"
      @submit.prevent
    >
      <el-form-item label="用户名" prop="username">
        <el-input v-model="userCreateForm.username" maxlength="64" placeholder="登录账号，创建后不可修改" />
      </el-form-item>
      <el-form-item label="姓名" prop="realName">
        <el-input v-model="userCreateForm.realName" maxlength="64" />
      </el-form-item>
      <el-form-item label="初始密码" prop="password">
        <el-input
          v-model="userCreateForm.password"
          type="password"
          show-password
          autocomplete="new-password"
          maxlength="32"
        />
      </el-form-item>
      <p class="form-tip">初始密码 8-32 位，需同时包含字母与数字，创建后可由管理员重置。</p>
      <el-form-item label="邮箱" prop="email">
        <el-input v-model="userCreateForm.email" maxlength="128" placeholder="选填" />
      </el-form-item>
      <el-form-item label="手机" prop="phone">
        <el-input v-model="userCreateForm.phone" maxlength="32" placeholder="选填" />
      </el-form-item>
      <el-form-item label="部门">
        <el-tree-select
          v-model="userCreateForm.departmentId"
          class="w-full"
          :data="departments"
          node-key="id"
          :props="TREE_PROPS"
          check-strictly
          clearable
          placeholder="不指定部门"
        />
      </el-form-item>
      <el-form-item label="职位" prop="jobTitle">
        <el-input v-model="userCreateForm.jobTitle" maxlength="64" placeholder="选填" />
      </el-form-item>
      <el-form-item label="角色">
        <el-select
          v-model="userCreateForm.roleIds"
          class="w-full"
          multiple
          collapse-tags
          collapse-tags-tooltip
          :loading="roleOptionsLoading"
          placeholder="可稍后分配"
        >
          <el-option
            v-for="role in roleOptions"
            :key="role.id"
            :label="role.name"
            :value="role.id"
          />
        </el-select>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="userCreateVisible = false">取消</el-button>
      <el-button type="primary" :loading="userCreating" @click="submitUserCreate">创建</el-button>
    </template>
  </el-dialog>

  <!-- ============================ 编辑用户 ============================ -->
  <el-dialog
    v-model="userEditVisible"
    title="编辑用户"
    width="520px"
    :close-on-click-modal="false"
    @closed="resetUserEditForm"
  >
    <el-form
      ref="userEditFormRef"
      :model="userEditForm"
      :rules="userEditRules"
      label-width="88px"
      @submit.prevent
    >
      <el-form-item label="用户名">
        <span class="form-static">{{ userEditTarget?.username || '—' }}</span>
      </el-form-item>
      <el-form-item label="姓名" prop="realName">
        <el-input v-model="userEditForm.realName" maxlength="64" />
      </el-form-item>
      <el-form-item label="邮箱" prop="email">
        <el-input v-model="userEditForm.email" maxlength="128" placeholder="选填" />
      </el-form-item>
      <el-form-item label="手机" prop="phone">
        <el-input v-model="userEditForm.phone" maxlength="32" placeholder="选填" />
      </el-form-item>
      <el-form-item label="部门">
        <el-tree-select
          v-model="userEditForm.departmentId"
          class="w-full"
          :data="departments"
          node-key="id"
          :props="TREE_PROPS"
          check-strictly
          clearable
          placeholder="不指定部门"
        />
      </el-form-item>
      <el-form-item label="职位" prop="jobTitle">
        <el-input v-model="userEditForm.jobTitle" maxlength="64" placeholder="选填" />
      </el-form-item>
      <p class="form-tip">用户角色请通过列表中「角色」操作单独分配。</p>
    </el-form>
    <template #footer>
      <el-button @click="userEditVisible = false">取消</el-button>
      <el-button type="primary" :loading="userEditing" @click="submitUserEdit">保存</el-button>
    </template>
  </el-dialog>

  <!-- ============================ 分配角色 ============================ -->
  <el-dialog v-model="userRoleVisible" title="分配角色" width="460px" :close-on-click-modal="false">
    <p class="dialog-hint">用户：{{ userRoleTarget?.realName }}（{{ userRoleTarget?.username }}）</p>
    <el-select
      v-model="userRoleIds"
      class="w-full"
      multiple
      collapse-tags
      collapse-tags-tooltip
      :loading="roleOptionsLoading"
      placeholder="可清空表示不分配角色"
    >
      <el-option
        v-for="role in roleOptions"
        :key="role.id"
        :label="`${role.name}（${role.code}，数据范围 ${labelOf(DATA_SCOPE_OPTIONS, role.dataScope)}）`"
        :value="role.id"
      />
    </el-select>
    <p v-if="!roleOptionsLoading && roleOptions.length === 0" class="dialog-hint">
      暂无可选角色：当前账号没有角色查看权限或系统暂无启用角色。
    </p>
    <template #footer>
      <el-button @click="userRoleVisible = false">取消</el-button>
      <el-button type="primary" :loading="userRoleSaving" @click="submitUserRoles">保存</el-button>
    </template>
  </el-dialog>

  <!-- ============================ 重置密码结果 ============================ -->
  <el-dialog
    v-model="resetPasswordVisible"
    title="重置密码成功"
    width="460px"
    :close-on-click-modal="false"
    @closed="resetPasswordText = ''"
  >
    <el-alert
      title="初始密码仅显示一次，请立即转交用户，关闭后无法再次查看。"
      type="warning"
      :closable="false"
      show-icon
    />
    <div class="password-box">{{ resetPasswordText }}</div>
    <template #footer>
      <el-button type="primary" @click="resetPasswordVisible = false">我已记录</el-button>
    </template>
  </el-dialog>

  <!-- ============================ 部门维护 ============================ -->
  <el-dialog
    v-model="deptDialogVisible"
    :title="deptDialogTitle"
    width="500px"
    :close-on-click-modal="false"
    @closed="resetDeptForm"
  >
    <el-form
      ref="deptFormRef"
      :model="deptForm"
      :rules="deptRules"
      label-width="88px"
      @submit.prevent
    >
      <el-form-item label="名称" prop="name">
        <el-input v-model="deptForm.name" maxlength="64" placeholder="例如：基础架构组" />
      </el-form-item>
      <el-form-item v-if="deptMode === 'create'" label="编码" prop="code">
        <el-input v-model="deptForm.code" maxlength="64" placeholder="字母、数字、下划线或中划线" />
      </el-form-item>
      <el-form-item v-else label="编码">
        <span class="form-static">{{ deptCodeLabel || '—' }}</span>
      </el-form-item>
      <el-form-item v-if="deptMode === 'create'" label="上级部门">
        <span class="form-static">{{ deptParentLabel }}</span>
      </el-form-item>
      <el-form-item label="排序">
        <el-input-number v-model="deptForm.sort" :min="0" :max="9999" :step="1" />
      </el-form-item>
      <el-form-item label="负责人">
        <el-select
          v-model="deptForm.leaderUserId"
          class="w-full"
          filterable
          clearable
          :loading="leaderLoading"
          placeholder="不指定负责人"
        >
          <el-option
            v-for="user in leaderOptions"
            :key="user.id"
            :label="leaderLabel(user)"
            :value="user.id"
          />
        </el-select>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="deptDialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="deptSubmitting" @click="submitDept">保存</el-button>
    </template>
  </el-dialog>

  <!-- ============================ 角色维护 ============================ -->
  <el-dialog
    v-model="roleDialogVisible"
    :title="roleDialogTitle"
    width="500px"
    :close-on-click-modal="false"
    @closed="resetRoleForm"
  >
    <el-form
      ref="roleFormRef"
      :model="roleForm"
      :rules="roleRules"
      label-width="88px"
      @submit.prevent
    >
      <el-form-item v-if="roleMode === 'create'" label="编码" prop="code">
        <el-input v-model="roleForm.code" maxlength="64" placeholder="例如：SERVICE_DESK" />
      </el-form-item>
      <el-form-item v-else label="编码">
        <span class="form-static">{{ roleForm.code || '—' }}</span>
      </el-form-item>
      <el-form-item label="名称" prop="name">
        <el-input v-model="roleForm.name" maxlength="64" placeholder="例如：服务台专员" />
      </el-form-item>
      <el-form-item label="描述" prop="description">
        <el-input
          v-model="roleForm.description"
          type="textarea"
          :rows="3"
          maxlength="255"
          show-word-limit
          placeholder="选填"
        />
      </el-form-item>
      <el-form-item label="数据范围" prop="dataScope">
        <el-select v-model="roleForm.dataScope" class="w-full" placeholder="请选择数据范围">
          <el-option
            v-for="option in DATA_SCOPE_OPTIONS"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="roleDialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="roleSubmitting" @click="submitRole">保存</el-button>
    </template>
  </el-dialog>

  <!-- ============================ 角色权限 ============================ -->
  <el-drawer v-model="permVisible" title="分配权限" size="460px" direction="rtl">
    <div v-loading="permLoading" class="perm-body">
      <p class="dialog-hint">
        角色：{{ permTarget?.name }}（{{ permTarget?.code }}）
      </p>

      <div v-if="permError" class="list-error">
        <el-alert :title="permError" type="error" :closable="false" show-icon />
        <el-button class="list-error-retry" @click="loadPermissions">重试</el-button>
      </div>

      <template v-else>
        <el-tree
          v-if="permTree.length > 0"
          ref="permTreeRef"
          :data="permTree"
          node-key="id"
          :props="TREE_PROPS"
          show-checkbox
          default-expand-all
          :check-strictly="false"
        >
          <template #default="{ data }">
            <span class="perm-node">
              <span class="perm-node-name">{{ data.name }}</span>
              <span class="perm-node-code">{{ data.code }}</span>
              <el-tag size="small" type="info" disable-transitions>{{ data.type }}</el-tag>
            </span>
          </template>
        </el-tree>
        <el-empty
          v-else-if="!permLoading"
          description="暂无权限数据"
          :image-size="72"
        />
      </template>
    </div>

    <template #footer>
      <el-button @click="permVisible = false">取消</el-button>
      <el-button
        type="primary"
        :loading="permSaving"
        :disabled="permLoading || Boolean(permError) || permTree.length === 0"
        @click="submitPermissions"
      >
        保存
      </el-button>
    </template>
  </el-drawer>
</template>

<style scoped>
.panel {
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: var(--radius);
}

.team-tabs {
  padding: 4px 18px 16px;
}

.team-tabs :deep(.el-tabs__header) {
  margin-bottom: 14px;
}

.tab-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

.tab-hint {
  color: var(--muted);
  font-size: 11px;
}

.tab-note {
  margin: -4px 0 12px;
  color: var(--muted);
  font-size: 11px;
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

.w-120 {
  width: 120px;
}

.w-160 {
  width: 160px;
}

.w-180 {
  width: 180px;
}

.w-200 {
  width: 200px;
}

.w-full {
  width: 100%;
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

.data-table {
  width: 100%;
}

.tag-list {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 4px;
}

.muted-text {
  color: var(--muted);
  font-size: 12px;
}

.row-actions {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
}

.dept-name {
  color: var(--ink);
  font-size: 12px;
}

.dept-code,
.role-code {
  color: var(--brand-dark);
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}

.role-desc {
  display: block;
  overflow: hidden;
  color: var(--muted);
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pager {
  display: flex;
  justify-content: flex-end;
  padding: 12px 0 4px;
}

.form-tip {
  margin: -4px 0 14px 88px;
  color: var(--muted);
  font-size: 11px;
}

.form-static {
  color: var(--ink);
  font-size: 12px;
}

.dialog-hint {
  margin-bottom: 10px;
  color: var(--muted);
  font-size: 12px;
}

.password-box {
  padding: 14px 16px;
  margin-top: 14px;
  background: var(--soft);
  border: 1px dashed var(--line);
  border-radius: 8px;
  color: var(--brand-dark);
  font-family: var(--el-font-family-mono, monospace);
  font-size: 18px;
  font-weight: 650;
  letter-spacing: 1px;
  text-align: center;
  word-break: break-all;
}

.perm-body {
  min-height: 240px;
}

.perm-node {
  display: flex;
  flex: 1;
  align-items: center;
  gap: 8px;
  min-width: 0;
  padding-right: 4px;
}

.perm-node-name {
  overflow: hidden;
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.perm-node-code {
  overflow: hidden;
  flex: 1;
  color: var(--muted);
  font-size: 10px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

@media (max-width: 960px) {
  .filter-form :deep(.filter-actions) {
    margin-left: 0;
  }

  .w-120,
  .w-160,
  .w-180,
  .w-200 {
    width: 100%;
  }

  .team-tabs {
    padding: 4px 12px 14px;
  }
}
</style>
