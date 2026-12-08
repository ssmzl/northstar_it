<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import type { Component } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import {
  Bell,
  ChatDotRound,
  Collection,
  Connection,
  DataAnalysis,
  Menu as MenuIcon,
  Monitor,
  Setting,
  Share,
  Tickets,
} from '@element-plus/icons-vue'

import EnumTag from '@/components/common/EnumTag.vue'
import {
  fetchNotifications,
  fetchUnreadCount,
  markAllNotificationsRead,
  markNotificationRead,
} from '@/api/notifications'
import type { NotificationVO } from '@/api/types'
import { PERMISSIONS } from '@/constants/enums'
import { useAuthStore } from '@/stores/auth'
import { formatDateTime } from '@/utils/format'

interface NavItem {
  title: string
  path: string
  icon: Component
  /** 空表示无需权限 */
  permissions?: string[]
}

const NAV_ITEMS: NavItem[] = [
  { title: '工作台', path: '/', icon: Monitor },
  { title: '工单管理', path: '/tickets', icon: Tickets, permissions: [PERMISSIONS.ticketRead] },
  { title: '知识库', path: '/knowledge', icon: Collection, permissions: [PERMISSIONS.knowledgeRead] },
  { title: 'AI 助手', path: '/assistant', icon: ChatDotRound, permissions: [PERMISSIONS.aiChat] },
  { title: 'Agent 工作流', path: '/agent', icon: Connection, permissions: [PERMISSIONS.agentWorkflowRead] },
  {
    title: '组织与权限',
    path: '/team',
    icon: Share,
    permissions: [
      PERMISSIONS.systemUserManage,
      PERMISSIONS.systemDepartmentManage,
      PERMISSIONS.systemRoleManage,
    ],
  },
  { title: '服务分析', path: '/analytics', icon: DataAnalysis, permissions: [PERMISSIONS.analyticsView] },
  {
    title: '系统设置',
    path: '/settings',
    icon: Setting,
    permissions: [PERMISSIONS.systemConfigManage, PERMISSIONS.systemAuditRead],
  },
]

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const visibleNav = computed(() =>
  NAV_ITEMS.filter((item) => !item.permissions || auth.hasAny(item.permissions)),
)

const currentTitle = computed(() => route.meta.title ?? '工作台')

/** 工单详情等子页面高亮所属一级菜单 */
const activeMenu = computed(() => {
  if (route.path.startsWith('/tickets')) {
    return '/tickets'
  }
  return route.path
})

const avatarText = computed(() => auth.displayName.slice(0, 1).toUpperCase())
const roleText = computed(() => auth.roleNames.join(' / '))

/* ============================ 响应式布局 ============================ */

const mobile = ref(window.innerWidth < 960)
const drawerVisible = ref(false)

function syncViewport() {
  mobile.value = window.innerWidth < 960
  if (!mobile.value) {
    drawerVisible.value = false
  }
}

/* ============================ 站内通知 ============================ */

const canReadNotification = computed(() => auth.has(PERMISSIONS.notificationRead))
const unreadCount = ref(0)
const notifications = ref<NotificationVO[]>([])
const notificationLoading = ref(false)
const notificationPopoverRef = ref<{ hide: () => void } | null>(null)

async function loadUnreadCount() {
  if (!canReadNotification.value) {
    unreadCount.value = 0
    return
  }
  try {
    const result = await fetchUnreadCount()
    unreadCount.value = result.count
  } catch {
    unreadCount.value = 0
  }
}

async function loadNotifications() {
  if (!canReadNotification.value) {
    return
  }
  notificationLoading.value = true
  try {
    const page = await fetchNotifications({ unreadOnly: true, pageNum: 1, pageSize: 5 })
    notifications.value = page.list
  } catch {
    notifications.value = []
  } finally {
    notificationLoading.value = false
  }
}

async function openNotification(item: NotificationVO) {
  notificationPopoverRef.value?.hide()
  if (item.readFlag === 0) {
    try {
      await markNotificationRead(item.id)
      unreadCount.value = Math.max(unreadCount.value - 1, 0)
    } catch {
      ElMessage.warning('标记已读失败，请稍后重试')
    }
  }
  if (item.bizType === 'TICKET' && item.bizId) {
    await router.push(`/tickets/${item.bizId}`)
  }
  await loadNotifications()
}

async function markAllRead() {
  try {
    await markAllNotificationsRead()
    ElMessage.success('已全部标记为已读')
    await Promise.all([loadUnreadCount(), loadNotifications()])
  } catch {
    ElMessage.error('操作失败，请稍后重试')
  }
}

/* ============================ 用户操作 ============================ */

const pwdDialogVisible = ref(false)
const pwdSubmitting = ref(false)
const pwdFormRef = ref<FormInstance>()
const pwdForm = reactive({
  oldPassword: '',
  newPassword: '',
  confirmPassword: '',
})

const pwdRules: FormRules = {
  oldPassword: [{ required: true, message: '请输入原密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    {
      trigger: 'blur',
      validator: (_rule, value, callback) => {
        const text = typeof value === 'string' ? value : ''
        if (text.length < 8 || text.length > 32) {
          callback(new Error('新密码长度需为 8-32 位'))
          return
        }
        if (!/[A-Za-z]/.test(text) || !/\d/.test(text)) {
          callback(new Error('新密码需同时包含字母和数字'))
          return
        }
        callback()
      },
    },
  ],
  confirmPassword: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    {
      trigger: 'blur',
      validator: (_rule, value, callback) => {
        if (value !== pwdForm.newPassword) {
          callback(new Error('两次输入的密码不一致'))
          return
        }
        callback()
      },
    },
  ],
}

function resetPwdForm() {
  pwdForm.oldPassword = ''
  pwdForm.newPassword = ''
  pwdForm.confirmPassword = ''
  pwdFormRef.value?.clearValidate()
}

function openPwdDialog() {
  resetPwdForm()
  pwdDialogVisible.value = true
}

async function submitPwdChange() {
  if (!pwdFormRef.value) {
    return
  }
  const valid = await pwdFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  pwdSubmitting.value = true
  try {
    await auth.changePassword(pwdForm.oldPassword, pwdForm.newPassword)
    ElMessage.success('密码修改成功')
    pwdDialogVisible.value = false
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : '修改密码失败')
  } finally {
    pwdSubmitting.value = false
  }
}

async function handleLogout() {
  try {
    await ElMessageBox.confirm('确定要退出登录吗？', '退出登录', {
      type: 'warning',
      confirmButtonText: '退出',
      cancelButtonText: '取消',
    })
  } catch {
    // 用户取消确认框，保持当前会话
    return
  }
  await auth.logout()
  ElMessage.success('已退出登录')
  await router.push('/login')
}

function handleUserCommand(command: string | number | object) {
  if (command === 'password') {
    openPwdDialog()
    return
  }
  if (command === 'logout') {
    void handleLogout()
  }
}

/* ============================ 生命周期 ============================ */

onMounted(() => {
  window.addEventListener('resize', syncViewport)
  void loadUnreadCount()
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', syncViewport)
})

watch(
  () => route.fullPath,
  () => {
    drawerVisible.value = false
    void loadUnreadCount()
  },
)
</script>

<template>
  <div class="app-shell" :class="{ 'is-mobile': mobile }">
    <aside v-if="!mobile" class="sidebar">
      <div class="brand">
        <span class="brand-mark">N</span>
        <div class="brand-text">
          <strong>Northstar IT</strong>
          <small>企业 IT 智能服务台</small>
        </div>
      </div>
      <el-menu :default-active="activeMenu" router class="nav-menu">
        <el-menu-item v-for="item in visibleNav" :key="item.path" :index="item.path">
          <el-icon><component :is="item.icon" /></el-icon>
          <span>{{ item.title }}</span>
        </el-menu-item>
      </el-menu>
    </aside>

    <div class="main">
      <header class="topbar">
        <el-button v-if="mobile" class="hamburger" text @click="drawerVisible = true">
          <el-icon :size="18"><MenuIcon /></el-icon>
        </el-button>
        <span class="crumb">Northstar / <b>{{ currentTitle }}</b></span>

        <div class="topbar-right">
          <el-popover
            v-if="canReadNotification"
            ref="notificationPopoverRef"
            trigger="click"
            placement="bottom-end"
            :width="340"
            @after-enter="loadNotifications"
          >
            <template #reference>
              <button class="icon-button" type="button" aria-label="通知">
                <el-badge :value="unreadCount" :max="99" :hidden="unreadCount === 0">
                  <el-icon :size="17"><Bell /></el-icon>
                </el-badge>
              </button>
            </template>

            <div class="notify">
              <header class="notify-head">
                <strong>未读通知</strong>
                <el-button
                  link
                  type="primary"
                  size="small"
                  :disabled="unreadCount === 0"
                  @click="markAllRead"
                >
                  全部已读
                </el-button>
              </header>
              <div v-loading="notificationLoading" class="notify-body">
                <p v-if="!notificationLoading && notifications.length === 0" class="notify-empty">
                  暂无未读通知
                </p>
                <button
                  v-for="item in notifications"
                  :key="item.id"
                  class="notify-item"
                  type="button"
                  @click="openNotification(item)"
                >
                  <span class="notify-item-head">
                    <b>{{ item.title }}</b>
                    <EnumTag kind="notificationType" :value="item.type" />
                  </span>
                  <span class="notify-item-content">{{ item.content }}</span>
                  <span class="notify-item-time">{{ formatDateTime(item.createdAt) }}</span>
                </button>
              </div>
            </div>
          </el-popover>

          <el-dropdown trigger="click" @command="handleUserCommand">
            <span class="user-trigger">
              <span class="user-avatar">{{ avatarText }}</span>
              <span class="user-meta">
                <b>{{ auth.displayName }}</b>
                <small>{{ roleText }}</small>
              </span>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="password">修改密码</el-dropdown-item>
                <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </header>

      <main class="content">
        <router-view />
      </main>
    </div>

    <el-drawer
      v-model="drawerVisible"
      direction="ltr"
      size="238px"
      :with-header="false"
    >
      <div class="sidebar sidebar-in-drawer">
        <div class="brand">
          <span class="brand-mark">N</span>
          <div class="brand-text">
            <strong>Northstar IT</strong>
            <small>企业 IT 智能服务台</small>
          </div>
        </div>
        <el-menu :default-active="activeMenu" router class="nav-menu">
          <el-menu-item v-for="item in visibleNav" :key="item.path" :index="item.path">
            <el-icon><component :is="item.icon" /></el-icon>
            <span>{{ item.title }}</span>
          </el-menu-item>
        </el-menu>
      </div>
    </el-drawer>

    <el-dialog
      v-model="pwdDialogVisible"
      title="修改密码"
      width="430px"
      :close-on-click-modal="false"
      @closed="resetPwdForm"
    >
      <el-form
        ref="pwdFormRef"
        :model="pwdForm"
        :rules="pwdRules"
        label-width="88px"
        @submit.prevent
      >
        <el-form-item label="原密码" prop="oldPassword">
          <el-input v-model="pwdForm.oldPassword" type="password" show-password autocomplete="off" />
        </el-form-item>
        <el-form-item label="新密码" prop="newPassword">
          <el-input v-model="pwdForm.newPassword" type="password" show-password autocomplete="off" />
        </el-form-item>
        <el-form-item label="确认新密码" prop="confirmPassword">
          <el-input
            v-model="pwdForm.confirmPassword"
            type="password"
            show-password
            autocomplete="off"
          />
        </el-form-item>
        <p class="form-tip">新密码 8-32 位，需同时包含字母和数字。</p>
      </el-form>
      <template #footer>
        <el-button @click="pwdDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="pwdSubmitting" @click="submitPwdChange">
          保存
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.app-shell {
  display: grid;
  grid-template-columns: 238px minmax(0, 1fr);
  min-height: 100vh;
}

.app-shell.is-mobile {
  grid-template-columns: minmax(0, 1fr);
}

.sidebar {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 20px 14px;
  background: #fbfbfa;
  border-right: 1px solid var(--line);
}

.sidebar-in-drawer {
  height: 100%;
  border-right: 0;
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 9px;
}

.brand-mark {
  display: grid;
  place-items: center;
  width: 29px;
  height: 29px;
  border-radius: 8px;
  background: var(--brand-dark);
  color: #fff;
  font-weight: 700;
  font-size: 15px;
}

.brand-text strong {
  display: block;
  font-size: 14px;
  letter-spacing: 0.2px;
}

.brand-text small {
  display: block;
  color: var(--muted);
  font-size: 10px;
}

.nav-menu {
  border-right: 0;
  background: transparent;
}

.main {
  min-width: 0;
}

.topbar {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 58px;
  padding: 0 34px;
  background: var(--panel);
  border-bottom: 1px solid var(--line);
}

.hamburger {
  margin-left: -8px;
  padding: 6px;
}

.crumb {
  color: var(--muted);
  font-size: 12px;
}

.crumb b {
  color: var(--ink);
}

.topbar-right {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-left: auto;
}

.icon-button {
  display: grid;
  place-items: center;
  padding: 4px;
  background: transparent;
  border: 0;
  color: var(--muted);
  cursor: pointer;
}

.icon-button:hover {
  color: var(--brand);
}

.user-trigger {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 3px 6px;
  border-radius: 8px;
  cursor: pointer;
  outline: none;
}

.user-trigger:hover {
  background: var(--soft);
}

.user-avatar {
  display: grid;
  place-items: center;
  width: 27px;
  height: 27px;
  border-radius: 50%;
  background: var(--brand-soft);
  color: var(--brand-dark);
  font-size: 12px;
  font-weight: 650;
}

.user-meta b {
  display: block;
  font-size: 12px;
  line-height: 1.25;
}

.user-meta small {
  display: block;
  color: var(--muted);
  font-size: 10px;
  line-height: 1.2;
}

.content {
  max-width: 1440px;
  margin: 0 auto;
  padding: 30px 36px 50px;
}

.notify {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.notify-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-bottom: 8px;
  border-bottom: 1px solid var(--line);
}

.notify-head strong {
  font-size: 12px;
  font-weight: 650;
}

.notify-body {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-height: 60px;
}

.notify-empty {
  padding: 16px 0;
  color: var(--muted);
  font-size: 12px;
  text-align: center;
}

.notify-item {
  display: block;
  width: 100%;
  padding: 9px 8px;
  background: transparent;
  border: 0;
  border-radius: 7px;
  color: var(--ink);
  cursor: pointer;
  text-align: left;
}

.notify-item:hover {
  background: var(--soft);
}

.notify-item-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.notify-item-head b {
  overflow: hidden;
  font-size: 12px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.notify-item-content {
  display: block;
  margin-top: 2px;
  overflow: hidden;
  color: var(--muted);
  font-size: 11px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.notify-item-time {
  display: block;
  margin-top: 3px;
  color: #9aa2ab;
  font-size: 10px;
}

.form-tip {
  margin: 0 0 0 88px;
  color: var(--muted);
  font-size: 11px;
}

@media (max-width: 960px) {
  .topbar {
    padding: 0 16px;
  }

  .content {
    padding: 22px 16px 40px;
  }
}
</style>
