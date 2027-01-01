import { get, post } from '@/utils/request'
import type { LoginPayload, LoginVo, MeVo } from '@/types/auth'

export function loginApi(payload: LoginPayload): Promise<LoginVo> {
  return post<LoginVo>('/v1/auth/login', payload)
}

export function logoutApi(): Promise<void> {
  return post<void>('/v1/auth/logout')
}

export function meApi(): Promise<MeVo> {
  return get<MeVo>('/v1/auth/me')
}
