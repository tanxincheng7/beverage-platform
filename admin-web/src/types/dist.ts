import type { Id } from './api'

export interface RelationVo {
  id: Id
  userId: Id
  parentId: Id | null
  ancestorPath: string
  depth: number
  nodeType: string
  status: string
}

export interface RelationCreatePayload {
  userId: Id
  parentId?: Id | null
  nodeType?: string
}

export interface CommissionRuleVo {
  id: Id
  name: string
  scope: string
  skuId: Id | null
  level: number
  ruleType: string
  amount: string | null
  rate: string | null
  clawbackPolicy: string | null
  effectiveStart: string | null
  effectiveEnd: string | null
  priority: number | null
  status: string
  remark: string | null
  createTime: string | null
  updateTime: string | null
}

export interface CommissionRulePayload {
  name: string
  scope: string
  skuId?: Id | null
  level: number
  ruleType: string
  amount?: string | null
  rate?: string | null
  clawbackPolicy?: string | null
  effectiveStart?: string | null
  effectiveEnd?: string | null
  priority?: number
  status?: string
  remark?: string
}

export interface DistConfigVo {
  maxCommissionLevel: number
  commissionClawbackPolicy: string
}

export interface WithdrawVo {
  id: Id
  withdrawNo: string
  userId: Id
  amount: string
  bankAccountName: string | null
  bankName: string | null
  bankCardNoMask: string | null
  status: string
  requestNo: string | null
  ledgerIds: Id[] | null
  reviewBy: Id | null
  reviewTime: string | null
  reviewRemark: string | null
  paidBy: Id | null
  paidTime: string | null
  receiptUrl: string | null
  payoutVoucherNo: string | null
  createTime: string | null
  updateTime: string | null
}

export interface WithdrawPayPayload {
  receiptUrl?: string
  payoutVoucherNo?: string
  remark?: string
}
