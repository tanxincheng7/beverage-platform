import type { Id } from './api'
import type { PurchaseItem } from './product'

export type DeliveryType = 'THIRD_PARTY_LOGISTICS' | 'OWN_DELIVERY' | 'STORE_PICKUP'
export type PayChannel = 'WECHAT_JSAPI' | 'WECHAT_APP' | 'ALIPAY_APP' | 'OFFLINE_TRANSFER'

export interface OrderCreateRequest {
  items: PurchaseItem[]
  deliveryType: DeliveryType
  payChannel: PayChannel
  expectedPayableAmount?: string
  receiverName?: string
  receiverPhone?: string
  receiverAddress?: string
  remark?: string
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
  offlineVerifyStatus: string | null
  deliveryType: string
  goodsAmount: string
  freightAmount: string
  giftRefAmount: string
  totalAmount: string
  paidAmount: string
  receiverName: string | null
  receiverPhone: string | null
  receiverAddress: string | null
  remark: string | null
  lockExpireTime: string | null
  createTime: string | null
  items: OrderItemVo[]
}
