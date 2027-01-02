import type { Id } from './api'

export interface CoordinateSubmitVo {
  id: Id
  storeId: Id
  salesmanId: Id
  lng: string
  lat: string
  coordinateSystem: string
  status: string
  auditBy: Id | null
  auditTime: string | null
  auditRemark: string | null
  createTime: string | null
  updateTime: string | null
}

export interface VisitVo {
  id: Id
  salesmanId: Id
  storeId: Id
  punchTime: string | null
  lng: string | null
  lat: string | null
  coordinateSystem: string
  coordinateSource: string
  storeLng: string | null
  storeLat: string | null
  distanceM: number | null
  thresholdM: number | null
  status: string
  abnormalReason: string | null
  auditBy: Id | null
  auditTime: string | null
  auditRemark: string | null
  photoUrl: string | null
  originalPhotoUrl: string | null
  watermarkedAt: string | null
  degradedFlag: number | null
  idempotentKey: string | null
  createTime: string | null
}

export interface VisitDashboardVo {
  storeCount: number
  monthVisitCount: number
  pendingReviewCount: number
}

export interface AssistedOrderCreateRequest {
  storeId: Id
  items: Array<{ skuId: Id; qty: number }>
  deliveryType: string
  settlementType: string
  payChannel?: string
  receiverName?: string
  receiverPhone?: string
  receiverAddress?: string
  remark?: string
}

export interface AssistedOrderVo {
  orderId: Id
  orderNo: string
  status: string
  settlementType: string
  totalAmount: string
  lockExpireTime: string | null
  shareToken: string
  miniProgramPath: string
}
