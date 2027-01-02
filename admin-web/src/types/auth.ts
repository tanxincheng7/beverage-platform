import type { Id } from './api'

export interface LoginPayload {
  phone: string
  password: string
}

/** POST /api/v1/auth/login -> LoginVo（不包含角色列表） */
export interface LoginVo {
  tokenName: string
  tokenValue: string
  userId: Id
  nickname: string
}

/** GET /api/v1/auth/me -> MeVo */
export interface MeVo {
  userId: Id
  nickname: string
  roles: string[]
}

export const ROLE = {
  SUPER_ADMIN: 'SUPER_ADMIN',
  ADMIN: 'ADMIN',
  FINANCE: 'FINANCE',
  WAREHOUSE: 'WAREHOUSE',
  SALES_MANAGER: 'SALES_MANAGER'
} as const

export const ROLE_LABELS: Record<string, string> = {
  SUPER_ADMIN: '超级管理员',
  ADMIN: '管理员',
  FINANCE: '财务',
  WAREHOUSE: '仓库',
  SALES_MANAGER: '销售经理',
  SALESMAN: '业务员',
  STORE_OWNER: '门店老板',
  STORE_STAFF: '门店店员'
}
