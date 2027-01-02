import { defineStore } from 'pinia'
import { getMe, getStoreContext, login as apiLogin, logout as apiLogout, switchStore as apiSwitchStore } from '@/api/auth'
import { getMyStores, getStoreDetail } from '@/api/customer'
import { ERROR_CODE, MEMBER_ROLE, STORE_AUTH_STATUS } from '@/constants/enums'
import type { MeVo, StoreContext, StoreDetailVo, StoreSummaryVo } from '@/types/auth'
import { ApiError } from '@/utils/request'
import {
  clearToken,
  getStoredMaskedPhone,
  getToken,
  registerSessionResetHandler,
  saveStoredMaskedPhone,
  saveToken
} from '@/utils/token'
import { maskPhone } from '@/utils/money'

interface AuthState {
  token: string
  user: MeVo | null
  maskedPhone: string
  stores: StoreSummaryVo[]
  storeContext: StoreContext | null
  currentStore: StoreDetailVo | null
  bootstrapped: boolean
  bootstrapping: boolean
}

export const useAuthStore = defineStore('auth', {
  state: (): AuthState => ({
    token: getToken(),
    user: null,
    maskedPhone: getStoredMaskedPhone(),
    stores: [],
    storeContext: null,
    currentStore: null,
    bootstrapped: false,
    bootstrapping: false
  }),
  getters: {
    isLoggedIn(state): boolean {
      return Boolean(state.token)
    },
    roles(state): string[] {
      return state.user?.roles ?? []
    },
    nickname(state): string {
      return state.user?.nickname || '未登录'
    },
    isOwner(state): boolean {
      return state.storeContext?.memberRole === MEMBER_ROLE.OWNER
    },
    storeAuthStatus(state): string {
      return state.storeContext?.storeAuthStatus ?? ''
    },
    wholesalePriceVisible(state): boolean {
      return state.storeContext?.storeAuthStatus === STORE_AUTH_STATUS.APPROVED
    }
  },
  actions: {
    async login(phone: string, password: string): Promise<void> {
      const vo = await apiLogin({ phone: phone.trim(), password })
      saveToken(vo.tokenName, vo.tokenValue)
      this.token = vo.tokenValue
      const masked = maskPhone(phone.trim())
      this.maskedPhone = masked
      saveStoredMaskedPhone(masked)
      this.bootstrapped = false
      await this.bootstrap()
    },
    async bootstrap(): Promise<void> {
      if (!this.token) {
        this.token = getToken()
      }
      if (!this.token) {
        this.resetSession()
        return
      }
      if (this.bootstrapping) {
        return
      }
      this.bootstrapping = true
      try {
        this.user = await getMe()
        this.stores = await getMyStores()
        try {
          this.storeContext = await getStoreContext()
        } catch (err) {
          const apiErr = err as ApiError
          if (apiErr.code === ERROR_CODE.AUTH_NOT_STORE_MEMBER) {
            this.storeContext = null
            this.currentStore = null
          } else {
            throw err
          }
        }
        if (this.storeContext) {
          try {
            this.currentStore = await getStoreDetail(this.storeContext.currentStoreId)
          } catch {
            this.currentStore = null
          }
        } else {
          this.currentStore = null
        }
        this.bootstrapped = true
      } catch (err) {
        const apiErr = err as ApiError
        if (apiErr.code === ERROR_CODE.AUTH_NOT_LOGIN) {
          this.resetSession()
        }
        throw err
      } finally {
        this.bootstrapping = false
      }
    },
    async ensureReady(): Promise<void> {
      if (!this.token) {
        this.token = getToken()
      }
      if (!this.token) {
        uni.reLaunch({ url: '/pages/login/index' })
        throw new ApiError('未登录', ERROR_CODE.AUTH_NOT_LOGIN, 401)
      }
      if (!this.bootstrapped && !this.bootstrapping) {
        await this.bootstrap()
      }
    },
    async refreshStoreContext(): Promise<void> {
      try {
        this.storeContext = await getStoreContext()
        this.currentStore = this.storeContext ? await getStoreDetail(this.storeContext.currentStoreId) : null
      } catch (err) {
        const apiErr = err as ApiError
        if (apiErr.code === ERROR_CODE.AUTH_NOT_STORE_MEMBER) {
          this.storeContext = null
          this.currentStore = null
        } else {
          throw err
        }
      }
      this.stores = await getMyStores()
    },
    async switchStore(storeId: string | number): Promise<void> {
      this.storeContext = await apiSwitchStore(storeId)
      this.currentStore = await getStoreDetail(this.storeContext.currentStoreId)
      this.stores = await getMyStores()
      this.bootstrapped = true
    },
    async logout(): Promise<void> {
      try {
        await apiLogout()
      } catch {
        // 后端会话已失效时同样清理本地登录态
      } finally {
        this.resetSession()
      }
    },
    resetSession(): void {
      clearToken()
      this.token = ''
      this.user = null
      this.maskedPhone = ''
      this.stores = []
      this.storeContext = null
      this.currentStore = null
      this.bootstrapped = false
      this.bootstrapping = false
    }
  }
})

// 401 统一清理时同步重置 Pinia 内存态（请求层不直接 import store，避免循环依赖）
registerSessionResetHandler(() => {
  try {
    useAuthStore().resetSession()
  } catch {
    // Pinia 未初始化时仅清理了 storage
  }
})
