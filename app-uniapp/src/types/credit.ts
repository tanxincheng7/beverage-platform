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

export interface CreditBillVo {
  id: Id
  billNo: string
  accountId: Id
  storeId: Id
  billMonth: string
  dueDate: string
  totalAmount: string
  paidAmount: string
  unpaidAmount: string
  status: string
  overdueFlag: boolean
  settledTime: string | null
  createTime: string | null
  updateTime: string | null
}

export interface CreditBillOrderVo {
  id: Id
  billId: Id
  orderId: Id
  orderNo: string
  storeId: Id
  amount: string
  paidOff: boolean
}

export interface CreditBillDetailVo {
  bill: CreditBillVo
  orders: CreditBillOrderVo[]
}

export interface CreditLedgerVo {
  id: Id
  accountId: Id
  storeId: Id
  billId: Id | null
  orderId: Id | null
  repaymentId: Id | null
  bizType: string
  changeAmount: string
  usedAmountAfter: string
  frozenAmountAfter: string
  availableAmountAfter: string
  bizNo: string | null
  bizId: Id | null
  operatorId: Id | null
  remark: string | null
  idempotentKey: string | null
  createTime: string | null
}

export interface PrepayAccountVo {
  id: Id
  storeId: Id
  balance: string
  totalIn: string
  totalOut: string
  version: number | null
  updateTime: string | null
}

export interface PrepayLedgerVo {
  id: Id
  accountId: Id
  storeId: Id
  bizType: string
  changeAmount: string
  balanceAfter: string
  bizId: Id | null
  bizNo: string | null
  operatorId: Id | null
  remark: string | null
  idempotentKey: string | null
  createTime: string | null
}

export interface CreditRepaymentVo {
  id: Id
  repaymentNo: string
  accountId: Id
  storeId: Id
  amount: string
  channel: string
  status: string
  transactionId: string | null
  receiptUrls: string[]
  allocatedAmount: string
  surplusAmount: string
  requestNo: string
  paymentId: Id | null
  operatorId: Id | null
  successTime: string | null
  remark: string | null
  rejectReason: string | null
  verifyBy: Id | null
  verifyTime: string | null
  createTime: string | null
  updateTime: string | null
}

export interface OnlineRepaymentRequest {
  amount: string
  channel: 'WECHAT_JSAPI' | 'WECHAT_APP' | 'ALIPAY_APP'
  requestNo: string
  openid?: string
}

export interface OnlineRepaymentVo {
  repaymentId: Id
  repaymentNo: string
  channel: string
  amount: string
  status: string
  paymentId: Id | null
  paymentNo: string | null
  prepayId: string | null
  payParams: Record<string, string>
}

export interface OfflineRepaymentRequest {
  amount: string
  requestNo: string
  receiptUrls: string[]
  remark?: string
}
