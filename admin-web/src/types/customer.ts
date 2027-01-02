import type { Id } from './api'

export type StoreAuthStatus = 'PENDING' | 'APPROVED' | 'REJECTED'
export type StoreStatus = 'ACTIVE' | 'DISABLED'
export type HandoverMode = 'RESIGNATION' | 'PARTIAL_STORE_TRANSFER'

/** GET /api/v1/admin/customers/stores 列表项与详情（StoreDetailVo） */
export interface StoreDetailVo {
  id: Id
  storeNo: string
  storeName: string
  ownerUserId: Id
  contactName: string | null
  contactPhone: string | null
  provinceCode: string
  provinceName: string | null
  cityCode: string
  cityName: string | null
  districtCode: string | null
  districtName: string | null
  address: string
  lng: string | number | null
  lat: string | number | null
  coordinateSystem: string | null
  authStatus: StoreAuthStatus
  authRemark: string | null
  authTime: string | null
  licenseUrl: string | null
  storefrontUrl: string | null
  customerLevel: string | null
  salesmanId: Id | null
  bindTime: string | null
  lastOrderAt: string | null
  status: StoreStatus
  remark: string | null
  createTime: string | null
  updateTime: string | null
  wholesalePriceVisible: boolean
}

export interface StoreListQuery {
  authStatus?: string
  keyword?: string
  salesmanId?: Id
}

/** GET /api/v1/admin/customers/salesmen 业务员下拉选项（手机号脱敏） */
export interface SalesmanOptionVo {
  userId: Id
  nickname: string | null
  salesRegionCode: string | null
  phoneMasked: string | null
}

/** POST /api/v1/admin/customers/stores/{storeId}/audit */
export interface StoreAuditPayload {
  decision: 'APPROVED' | 'REJECTED'
  remark?: string
}

/** POST /api/v1/admin/customers/stores/{storeId}/assign-salesman */
export interface AssignSalesmanPayload {
  salesmanId: Id
}

/** POST /api/v1/admin/customers/handover（HandoverRequest） */
export interface HandoverPayload {
  fromSalesmanId: Id
  toSalesmanId: Id
  storeIds?: Id[]
  mode: HandoverMode
  remark?: string
}

/** HandoverResultVo */
export interface HandoverResultVo {
  handoverLogId: Id
  transferCount: number
}
