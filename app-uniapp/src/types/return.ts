import type { Id } from './api'

export type ReturnType = 'RETURN_GOODS' | 'DAMAGE_REFUND'
export type GiftRefundMode = 'RETURN_GIFT' | 'DEDUCT_REFUND'

export interface ReturnItemRequest {
  orderItemId: Id
  qty: number
}

export interface CreateReturnRequest {
  orderId: Id
  returnType: ReturnType
  reason?: string
  description?: string
  evidenceImages?: string[]
  giftRefundMode?: GiftRefundMode
  items: ReturnItemRequest[]
}

export interface ReturnItemVo {
  id: Id
  returnId: Id
  orderItemId: Id
  skuId: Id
  itemType: string
  qty: number
  unitPrice: string
  refundAmount: string
  disposeType: string | null
  refundDeductType: string | null
  imageUrls: string[]
}

export interface GiftDebtVo {
  id: Id
  orderId: Id
  returnId: Id
  returnNo: string
  storeId: Id
  giftLineId: Id
  debtAmount: string
  paidAmount: string
  status: string
  offsetRef: string | null
  remark: string | null
  operatorId: Id | null
  createTime: string | null
  updateTime: string | null
}

export interface ReturnOrderVo {
  id: Id
  returnNo: string
  orderId: Id
  storeId: Id
  userId: Id
  returnType: ReturnType | string
  status: string
  wholeOrder: boolean
  reason: string | null
  description: string | null
  evidenceImages: string[]
  goodsRefundAmount: string
  freightRefundAmount: string
  giftDeductAmount: string
  actualRefundAmount: string
  giftDebtAmount: string
  refundType: string | null
  refundId: Id | null
  giftRefundMode: GiftRefundMode | string | null
  manualRefundVoucherNo: string | null
  auditBy: Id | null
  auditTime: string | null
  auditRemark: string | null
  receivedBy: Id | null
  receivedTime: string | null
  completeTime: string | null
  createTime: string | null
  updateTime: string | null
  items: ReturnItemVo[]
  giftDebts: GiftDebtVo[]
}
