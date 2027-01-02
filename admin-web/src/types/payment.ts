import type { Id } from './api'

export interface OfflinePaymentQuery {
  offlineVerifyStatus?: string
  orderNo?: string
  payNo?: string
  page?: number
  size?: number
}

export interface PaymentRecordVo {
  id: Id
  paymentNo: string
  orderId: Id
  orderNo: string
  storeId: Id
  channel: string
  bizType: string
  amount: string
  status: string
  transactionId: string | null
  outTradeNo: string | null
  prepayId: string | null
  offlineVerifyStatus: string | null
  receiptUrls: string[]
  payerAccountName: string | null
  payerAccountNoMask: string | null
  paidOfflineTime: string | null
  bankRemark: string | null
  verifyBy: Id | null
  verifyTime: string | null
  verifyRemark: string | null
  notifyTime: string | null
  closeTime: string | null
  refundedAmount: string
  createTime: string | null
  updateTime: string | null
}
