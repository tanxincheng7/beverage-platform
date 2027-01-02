import type { Id } from './api'
import type { PurchaseItem } from './product'

export type DeliveryType = 'THIRD_PARTY_LOGISTICS' | 'OWN_DELIVERY' | 'STORE_PICKUP'
export type PayChannel = 'WECHAT_JSAPI' | 'WECHAT_APP' | 'ALIPAY_APP' | 'OFFLINE_TRANSFER'

export interface OrderCreateRequest {
  items: PurchaseItem[]
  deliveryType: DeliveryType
  payChannel?: PayChannel
  settlementType?: 'CASH' | 'CREDIT'
  expectedPayableAmount?: string
  receiverName?: string
  receiverPhone?: string
  receiverAddress?: string
  remark?: string
}

export interface OrderSummaryVo {
  id: Id
  orderNo: string
  status: string
  source: string
  settlementType: string
  deliveryType: string
  storeId: Id
  warehouseId: Id | null
  goodsAmount: string
  freightAmount: string
  totalAmount: string
  paidAmount: string
  refundedAmount: string
  giftRefAmount: string
  payChannel: string | null
  offlineVerifyStatus: string | null
  lockExpireTime: string | null
  shippedTime: string | null
  autoReceiveAt: string | null
  cancelType: string | null
  createTime: string | null
}

export interface OrderItemVo {
  id: Id
  itemType: string
  skuId: Id
  skuName: string
  spec: string | null
  qty: number
  unitPrice: string
  lineAmount: string
  giftRefPrice: string | null
}

export interface OrderDetailVo {
  id: Id
  orderNo: string
  source: string
  storeId: Id
  storeName: string | null
  status: string
  settlementType: string
  payChannel: string | null
  deliveryType: string
  goodsAmount: string
  freightAmount: string
  giftRefAmount: string
  totalAmount: string
  paidAmount: string
  refundedAmount: string
  creditFrozenAmount: string
  offlineVerifyStatus: string | null
  receiverName: string | null
  receiverPhone: string | null
  receiverAddress: string | null
  remark: string | null
  cancelType: string | null
  cancelTime: string | null
  cancelReason: string | null
  lockExpireTime: string | null
  payTime: string | null
  offlineVerifyTime: string | null
  pickTime: string | null
  pickBy: string | null
  shippedTime: string | null
  autoReceiveAt: string | null
  receivedTime: string | null
  logisticsNo: string | null
  driverName: string | null
  driverPlate: string | null
  deliveryProofUrl: string | null
  ownerConfirmTime: string | null
  createTime: string | null
  updateTime: string | null
  items: OrderItemVo[]
}
