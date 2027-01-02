import type { Id } from './api'

export interface VisitVo {
  id: Id
  salesmanId: Id
  storeId: Id
  punchTime: string
  lng: string | number
  lat: string | number
  coordinateSystem: string
  coordinateSource: string
  storeLng: string | number | null
  storeLat: string | number | null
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

export interface CoordinateSubmitVo {
  id: Id
  storeId: Id
  salesmanId: Id
  lng: string | number
  lat: string | number
  coordinateSystem: string
  status: string
  auditBy: Id | null
  auditTime: string | null
  auditRemark: string | null
  createTime: string | null
  updateTime: string | null
}
