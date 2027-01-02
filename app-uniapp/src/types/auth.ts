import type { Id } from './api'

export interface LoginVo {
  tokenName: string
  tokenValue: string
  userId: Id
  nickname: string | null
}

export interface MeVo {
  userId: Id
  nickname: string | null
  roles: string[]
}

export interface StoreContext {
  userId: Id
  currentStoreId: Id
  memberRole: 'OWNER' | 'STAFF' | string
  storeAuthStatus: 'PENDING' | 'APPROVED' | 'REJECTED' | string
  canConfirmCredit: boolean
  canViewBill: boolean
}

export interface StoreSummaryVo {
  storeId: Id
  storeNo: string
  storeName: string
  memberRole: string
  memberStatus: string
  isDefault: boolean
  authStatus: string
  provinceCode: string
  cityCode: string
  salesmanId: Id | null
}

export interface StoreDetailVo {
  id: Id
  storeNo: string
  storeName: string
  ownerUserId: Id
  contactName: string | null
  contactPhone: string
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
  authStatus: 'PENDING' | 'APPROVED' | 'REJECTED' | string
  authRemark: string | null
  authTime: string | null
  licenseUrl: string | null
  storefrontUrl: string | null
  customerLevel: string | null
  salesmanId: Id | null
  bindTime: string | null
  lastOrderAt: string | null
  status: string
  remark: string | null
  createTime: string | null
  updateTime: string | null
  wholesalePriceVisible: boolean
}

export interface StoreApplyRequest {
  storeName: string
  contactName?: string
  contactPhone: string
  provinceCode: string
  provinceName?: string
  cityCode: string
  cityName?: string
  districtCode?: string
  districtName?: string
  address: string
  lng: string | number
  lat: string | number
  coordinateSystem: 'gcj02'
  storefrontUrl?: string
  licenseUrl?: string
}

export interface StoreUpdateRequest {
  storeName?: string
  contactName?: string
  contactPhone?: string
  address?: string
  storefrontUrl?: string
  licenseUrl?: string
}

export interface MemberVo {
  id: Id
  storeId: Id
  userId: Id
  phone: string
  nickname: string | null
  memberRole: string
  permissions: string[]
  status: string
  isDefault: boolean
  createTime: string | null
}

export interface MemberCreateRequest {
  phone: string
  permissions?: string[]
}

export interface MemberUpdateRequest {
  status?: string
  permissions?: string[]
}
