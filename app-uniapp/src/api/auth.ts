import { get, post } from '@/utils/request'
import type { Id } from '@/types/api'
import { toPayloadId } from '@/types/api'
import type { LoginVo, MeVo, StoreContext } from '@/types/auth'

export function login(payload: { phone: string; password: string }): Promise<LoginVo> {
  return post<LoginVo>('/api/v1/auth/login', payload)
}

export function logout(): Promise<void> {
  return post<void>('/api/v1/auth/logout', undefined, true)
}

export function getMe(): Promise<MeVo> {
  return get<MeVo>('/api/v1/auth/me')
}

export function getStoreContext(silent = true): Promise<StoreContext> {
  // 无门店成员关系时后端返回 AUTH_403_003，由 auth store 转为“未入驻”状态，不弹全局错误 toast
  return get<StoreContext>('/api/v1/auth/store-context', undefined, silent)
}

export function switchStore(storeId: Id | string): Promise<StoreContext> {
  return post<StoreContext>('/api/v1/auth/switch-store', { storeId: toPayloadId(storeId) })
}

export function deleteAccount(confirmText: string, silent = true): Promise<void> {
  return post<void>('/api/v1/auth/delete-account', { confirmText }, silent)
}

export function loginWechat(
  payload: { clientType: 'MINI' | 'APP'; code: string; bindPhone?: string },
  silent = true
): Promise<LoginVo> {
  return post<LoginVo>('/api/v1/auth/login/wechat', payload, silent)
}
