import type { Id } from './api'

export interface TeamNodeVo {
  relationId: Id
  userId: Id
  depth: number | null
  status: string
}

export interface TeamVo {
  direct: TeamNodeVo[]
  indirect: TeamNodeVo[]
}

export interface CommissionAccountVo {
  id: Id
  userId: Id
  availableBalance: string
  frozenWithdrawAmount: string
  totalWithdrawn: string
  version: number | null
  negativeBalance: boolean
  debtWarning: string | null
}

export interface CommissionLedgerVo {
  id: Id
  userId: Id
  orderId: Id | null
  orderNo: string | null
  storeId: Id | null
  buyerUserId: Id | null
  level: number | null
  entryType: string
  ruleId: Id | null
  ruleType: string | null
  ruleSnapshot: string | null
  baseAmount: string | null
  commissionAmount: string
  clawbackPolicy: string | null
  status: string
  afterSaleExpireAt: string | null
  relatedLedgerId: Id | null
  returnId: Id | null
  withdrawId: Id | null
  availableTime: string | null
  remark: string | null
  idempotentKey: string | null
  createTime: string | null
  updateTime: string | null
}

export interface WithdrawVo {
  id: Id
  withdrawNo: string
  userId: Id
  amount: string
  bankAccountName: string
  bankName: string
  bankCardNoMask: string
  status: string
  requestNo: string
  ledgerIds: Id[]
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

export interface WithdrawCreateRequest {
  amount: string
  bankAccountName: string
  bankName: string
  bankCardNo: string
  requestNo: string
}
