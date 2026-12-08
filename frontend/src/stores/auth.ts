import { defineStore } from 'pinia'

import * as authApi from '@/api/auth'
import type { CurrentUserVO } from '@/api/types'
import { clearTokens, getAccessToken, getRefreshToken, setTokens } from '@/utils/token'

interface AuthState {
  user: CurrentUserVO | null
  profileLoaded: boolean
}

/**
 * 鉴权状态：只保存当前用户资料与加载标记，令牌读写统一走 utils/token。
 * 权限判断仅用于前端体验，真正的授权校验由后端完成。
 */
export const useAuthStore = defineStore('auth', {
  state: (): AuthState => ({
    user: null,
    profileLoaded: false,
  }),

  getters: {
    /** 是否已登录：以本地是否存在访问令牌为准 */
    isLoggedIn: (): boolean => Boolean(getAccessToken()),
    /** 服务端下发的权限码集合 */
    permissions: (state): string[] => state.user?.permissions ?? [],
    displayName: (state): string => state.user?.realName || state.user?.username || '未登录',
    roleNames: (state): string[] => (state.user?.roles ?? []).map((role) => role.name),
  },

  actions: {
    /** 登录：保存令牌后立即拉取完整用户资料 */
    async login(username: string, password: string): Promise<CurrentUserVO> {
      const response = await authApi.login({ username, password })
      setTokens(response.accessToken, response.refreshToken)
      this.profileLoaded = false
      const loaded = await this.ensureProfile(true)
      if (!loaded || !this.user) {
        throw new Error('登录成功但获取用户信息失败，请重试')
      }
      return this.user
    },

    /** 按需加载用户资料：无令牌或加载失败时清空登录态并返回 false */
    async ensureProfile(force = false): Promise<boolean> {
      if (!getAccessToken()) {
        this.resetState()
        return false
      }
      if (this.profileLoaded && !force) {
        return true
      }
      try {
        this.user = await authApi.fetchMe()
        this.profileLoaded = true
        return true
      } catch {
        clearTokens()
        this.resetState()
        return false
      }
    },

    /** 强制重新拉取用户资料（权限变更、令牌刷新后使用） */
    async refreshProfile(): Promise<boolean> {
      return this.ensureProfile(true)
    },

    /** 退出登录：先尝试吊销刷新令牌，无论成功与否都清理本地状态 */
    async logout(): Promise<void> {
      const refreshToken = getRefreshToken()
      try {
        if (refreshToken) {
          await authApi.logout(refreshToken)
        }
      } catch (error) {
        // 服务端吊销失败不阻断本地登出，本地令牌随后统一清理（不打印令牌内容）
        console.warn('[auth] 注销接口调用失败：', error instanceof Error ? error.message : error)
      } finally {
        clearTokens()
        this.resetState()
      }
    },

    /** 修改当前用户密码 */
    async changePassword(oldPassword: string, newPassword: string): Promise<void> {
      await authApi.changePassword({ oldPassword, newPassword })
    },

    /** 单个权限判断 */
    has(permission: string): boolean {
      return this.permissions.includes(permission)
    },

    /** 任一权限命中即通过；空权限列表视为无需权限 */
    hasAny(permissions: string[]): boolean {
      if (permissions.length === 0) {
        return true
      }
      return permissions.some((permission) => this.permissions.includes(permission))
    },

    /** 清空用户态（保留令牌的清理交由调用方） */
    resetState(): void {
      this.user = null
      this.profileLoaded = false
    },
  },
})
