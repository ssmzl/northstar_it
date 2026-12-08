import { ElMessage } from 'element-plus'
import { createRouter, createWebHistory } from 'vue-router'

import { useAuthStore } from '@/stores/auth'
import { getAccessToken } from '@/utils/token'

declare module 'vue-router' {
  interface RouteMeta {
    /** 浏览器标题 */
    title?: string
    /** 无需登录即可访问 */
    public?: boolean
    /** 访问所需权限码，任一命中即可 */
    permissions?: string[]
  }
}

const DefaultLayout = () => import('@/layouts/DefaultLayout.vue')

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: () => import('@/views/LoginView.vue'),
      meta: { public: true, title: '登录' },
    },
    {
      path: '/',
      component: DefaultLayout,
      children: [
        {
          path: '',
          name: 'dashboard',
          component: () => import('@/views/DashboardView.vue'),
          meta: { title: '工作台' },
        },
        {
          path: 'tickets',
          name: 'tickets',
          component: () => import('@/views/tickets/TicketListView.vue'),
          meta: { title: '工单管理', permissions: ['ticket:read'] },
        },
        {
          path: 'tickets/:id',
          name: 'ticket-detail',
          component: () => import('@/views/tickets/TicketDetailView.vue'),
          meta: { title: '工单详情', permissions: ['ticket:read'] },
        },
        {
          path: 'knowledge',
          name: 'knowledge',
          component: () => import('@/views/knowledge/KnowledgeView.vue'),
          meta: { title: '知识库', permissions: ['knowledge:read'] },
        },
        {
          path: 'assistant',
          name: 'assistant',
          component: () => import('@/views/ai/AssistantView.vue'),
          meta: { title: 'AI 助手', permissions: ['ai:chat'] },
        },
        {
          path: 'agent',
          name: 'agent',
          component: () => import('@/views/agent/AgentView.vue'),
          meta: { title: 'Agent 工作流', permissions: ['agent:workflow:read'] },
        },
        {
          path: 'team',
          name: 'team',
          component: () => import('@/views/system/TeamView.vue'),
          meta: {
            title: '组织与权限',
            permissions: ['system:user:manage', 'system:department:manage', 'system:role:manage'],
          },
        },
        {
          path: 'analytics',
          name: 'analytics',
          component: () => import('@/views/analytics/AnalyticsView.vue'),
          meta: { title: '服务分析', permissions: ['analytics:view'] },
        },
        {
          path: 'settings',
          name: 'settings',
          component: () => import('@/views/system/SettingsView.vue'),
          meta: {
            title: '系统设置',
            permissions: ['system:config:manage', 'system:audit:read', 'system:mq:manage'],
          },
        },
      ],
    },
    {
      path: '/:pathMatch(.*)*',
      redirect: '/',
    },
  ],
})

router.beforeEach(async (to) => {
  const hasToken = Boolean(getAccessToken())

  if (to.meta.public) {
    if (to.name === 'login' && hasToken) {
      return { path: '/' }
    }
    return true
  }

  if (!hasToken) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }

  const auth = useAuthStore()
  const profileReady = await auth.ensureProfile()
  if (!profileReady) {
    return { name: 'login', query: { redirect: to.fullPath } }
  }

  const required = to.meta.permissions ?? []
  if (required.length > 0 && !auth.hasAny(required)) {
    ElMessage.warning('无访问权限')
    return to.name === 'dashboard' ? true : { name: 'dashboard' }
  }

  return true
})

router.afterEach((to) => {
  const title = to.meta.title
  document.title = title ? `${title}｜Northstar IT` : 'Northstar IT｜企业 IT 智能服务台'
})

export default router
