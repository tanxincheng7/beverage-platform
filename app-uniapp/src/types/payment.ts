import type { Id } from './api'

export interface PaymentCreateRequest {
  orderId: Id
  channel: 'WECHAT_JSAPI' | 'WECHAT_APP' | 'ALIPAY_APP'
  openid?: string
}

export interface PaymentCreateVo {
  paymentId: Id
  paymentNo: string
  orderId: Id
  orderNo: string
  channel: string
  amount: string
  status: string
  prepayId: string | null
  payParams: Record<string, string>
}

export interface OfflineTransferRequest {
  orderId: Id
  receiptUrls: string[]
  payerAccountName?: string
  payerAccountNo?: string
  paidOfflineTime: string
  bankRemark?: string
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


export interface FreightPreviewVo {
  goodsAmount: string
  freightAmount: string
  totalAmount: string
  deliveryType: string
}

export interface ReorderResultVo {
  items: Array<{
    skuId: Id
    skuName: string
    unitPrice: string
    priceType: string
    matchedRuleId: Id | null
    qty: number
    lineAmount: string
  }>
  goodsAmount: string
  gifts: Array<{
    promoRuleId: Id
    ruleType: string
    triggerThreshold: string
    giftSkuId: Id
    giftSkuName: string
    giftQty: number
    giftRefPrice: string
  }>
  skippedSkuIds: Id[]
  cartSkuIds: Id[]
}
