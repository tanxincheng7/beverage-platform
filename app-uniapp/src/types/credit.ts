import type { Id } from './api'

export interface CreditAccountVo {
  id: Id
  accountNo: string
  storeId: Id
  totalCredit: string
  usedAmount: string
  frozenAmount: string
  availableAmount: string
  status: 'NORMAL' | 'FROZEN' | 'OVERDUE_LOCKED' | string
  manualFrozen: boolean
  overdueLocked: boolean
  lastOverdueCheck: string | null
  version: number | null
  createTime: string | null
  updateTime: string | null
}
