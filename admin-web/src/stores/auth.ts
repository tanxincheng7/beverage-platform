import { defineStore } from 'pinia'
import { loginApi, logoutApi, meApi } from '@/api/auth'
import type { MeVo } from '@/types/auth'
import { clearAuthStorage, getStoredToken, saveAuthToken } from '@/utils/request'

interface AuthState {
  token: string
  user: MeVo | null
}

export const useAuthStore = defineStore('auth', {
  state: (): AuthState => ({
    token: getStoredToken(),
    user: null
  }),
  getters: {
    roles(state): string[] {
      return state.user?.roles ?? []
    },
    isLoggedIn(state): boolean {
      return Boolean(state.token)
    },
    displayName(state): string {
      return state.user?.nickname || '未登录'
    }
  },
  actions: {
    async login(phone: string, password: string): Promise<void> {
      const vo = await loginApi({ phone, password })
      saveAuthToken(vo.tokenName, vo.tokenValue)
      this.token = vo.tokenValue
      await this.fetchMe()
    },
    async fetchMe(): Promise<MeVo> {
      const me = await meApi()
      this.user = me
      return me
    },
    hasRole(roles?: string[]): boolean {
      if (!roles || roles.length === 0) {
        return true
      }
      return this.roles.some((role) => roles.includes(role))
    },
    async logout(): Promise<void> {
      try {
        if (this.token) {
          await logoutApi()
        }
      } catch {
        // 登出接口异常（如会话已过期）仍清理本地登录态
      } finally {
        this.clear()
      }
    },
    clear(): void {
      this.token = ''
      this.user = null
      clearAuthStorage()
    }
  }
})
