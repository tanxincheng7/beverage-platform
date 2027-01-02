import type { Id } from './api'

export interface OrderItemVo {
  id: Id
  itemType: string
  skuId: Id
  spuId: Id | null
  skuName: string
  spec: string | null
  imageUrl: string | null
  boxQty: number | null
  qty: number
  unitPrice: string
  priceType: string | null
  lineAmount: string
  giftRefPrice: string | null
  giftRuleId: Id | null
  giftParentLineId: Id | null
  refundedQty: number | null
}

export interface OrderDetailVo {
  id: Id
  orderNo: string
  source: string
  storeId: Id
  storeName: string | null
  userId: Id
  salesmanId: Id | null
  status: string
  settlementType: string
  payChannel: string | null
  offlineVerifyStatus: string | null
  deliveryType: string
  warehouseId: Id | null
  receiverName: string | null
  receiverPhone: string | null
  receiverProvinceCode: string | null
  receiverCityCode: string | null
  receiverAddress: string | null
  freightTemplateId: Id | null
  freightAmount: string
  goodsAmount: string
  giftRefAmount: string
  totalAmount: string
  paidAmount: string
  refundedAmount: string
  creditAccountId: Id | null
  creditFrozenAmount: string | null
  ownerConfirmUserId: Id | null
  ownerConfirmTime: string | null
  ownerConfirmIp: string | null
  cancelType: string | null
  cancelTime: string | null
  cancelReason: string | null
  lockExpireTime: string | null
  payTime: string | null
  offlineVerifyTime: string | null
  pickTime: string | null
  pickBy: Id | null
  shippedTime: string | null
  autoReceiveAt: string | null
  receivedTime: string | null
  reassignSeq: number | null
  printCount: number | null
  logisticsNo: string | null
  driverName: string | null
  driverPlate: string | null
  deliveryProofUrl: string | null
  remark: string | null
  createTime: string | null
  updateTime: string | null
  items: OrderItemVo[]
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

/** GET /api/v1/admin/orders 分页列表项（收货手机号已脱敏） */
export interface AdminOrderSummaryVo {
  id: Id
  orderNo: string
  source: string
  proxyOrder: boolean
  status: string
  settlementType: string
  deliveryType: string
  payChannel: string | null
  offlineVerifyStatus: string | null
  storeId: Id
  storeName: string | null
  warehouseId: Id | null
  salesmanId: Id | null
  receiverName: string | null
  receiverPhoneMasked: string | null
  goodsAmount: string
  freightAmount: string
  totalAmount: string
  paidAmount: string
  refundedAmount: string
  giftRefAmount: string
  lockExpireTime: string | null
  shippedTime: string | null
  createTime: string | null
}

export interface AdminOrderListQuery {
  orderNo?: string
  storeId?: Id
  status?: string
  deliveryType?: string
  settlementType?: string
  isProxyOrder?: boolean
  startTime?: string
  endTime?: string
  page?: number
  size?: number
}

export interface ShipPayload {
  logisticsNo?: string
  driverName?: string
  driverPlate?: string
}

export interface DeliverySlipItemVo {
  itemType: string
  skuName: string
  spec: string | null
  qty: number
  unitPrice: string
  lineAmount: string
}

export interface DeliverySlipVo {
  orderId: Id
  orderNo: string
  printCount: number
  printedAt: string
  storeName: string | null
  receiverName: string | null
  receiverPhone: string | null
  receiverAddress: string | null
  deliveryType: string | null
  warehouseId: Id | null
  warehouseName: string | null
  items: DeliverySlipItemVo[]
  goodsAmount: string
  freightAmount: string
  giftRefAmount: string
  totalAmount: string
  salesmanId: Id | null
  driverName: string | null
  driverPlate: string | null
  logisticsNo: string | null
  remark: string | null
  shippedAt: string | null
  createTime: string | null
}
