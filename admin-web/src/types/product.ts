import type { Id } from './api'

export type CategoryStatus = 'ENABLED' | 'DISABLED'
export type ProductStatus = 'ON_SHELF' | 'OFF_SHELF'
export type AreaTargetType = 'SKU' | 'SPU'
export type AreaRuleType = 'ALLOW' | 'DENY'
export type PromoRuleType = 'BUY_X_GIFT_Y' | 'FULL_AMOUNT_GIFT'
export type PromoRuleStatus = 'ENABLED' | 'DISABLED'

export interface CategoryVo {
  id: Id
  parentId: Id | null
  name: string
  icon: string | null
  sort: number | null
  status: CategoryStatus
  createTime: string | null
  updateTime: string | null
}

export interface CategoryCreatePayload {
  parentId?: Id
  name: string
  icon?: string
  sort?: number
}

export interface CategoryUpdatePayload {
  parentId?: Id
  name?: string
  icon?: string
  sort?: number
  status?: CategoryStatus
}

export interface SpuVo {
  id: Id
  categoryId: Id
  spuCode: string
  name: string
  brand: string | null
  unit: string | null
  spec: string | null
  mainImage: string | null
  images: string[] | null
  description: string | null
  status: ProductStatus
  sort: number | null
  createTime: string | null
  updateTime: string | null
}

export interface SpuSavePayload {
  categoryId: Id
  spuCode: string
  name: string
  brand?: string
  unit?: string
  spec?: string
  mainImage?: string
  images?: string[]
  description?: string
  sort?: number
  status?: ProductStatus
}

export interface SpuListQuery {
  categoryId?: Id
  status?: string
  keyword?: string
}

export interface SkuAdminVo {
  id: Id
  spuId: Id
  skuCode: string
  name: string
  flavor: string | null
  spec: string | null
  boxQty: number | null
  basePrice: string | null
  moq: number | null
  mixGroup: string | null
  weight: string | null
  status: ProductStatus
  isGiftOnly: number
  sort: number | null
  createTime: string | null
  updateTime: string | null
}

export interface SkuSavePayload {
  spuId: Id
  skuCode: string
  name: string
  flavor?: string
  spec?: string
  boxQty?: number
  basePrice: string
  moq?: number
  mixGroup?: string
  weight?: string
  sort?: number
  status?: ProductStatus
  isGiftOnly?: number
}

export interface SkuListQuery {
  spuId?: Id
  status?: string
  keyword?: string
}

export interface AreaRuleVo {
  id: Id
  targetType: AreaTargetType
  targetId: Id
  ruleType: AreaRuleType
  provinceCode: string | null
  cityCode: string | null
  status: number
  createTime: string | null
}

export interface AreaRuleCreatePayload {
  targetType: AreaTargetType
  targetId: Id
  ruleType: AreaRuleType
  provinceCode?: string
  cityCode?: string
}

export interface StorePriceVo {
  id: Id
  skuId: Id
  storeId: Id
  price: string
  effectiveStart: string | null
  effectiveEnd: string | null
  status: number
  createTime: string | null
  updateTime: string | null
}

export interface StorePriceSavePayload {
  skuId: Id
  storeId: Id
  price: string
  effectiveStart?: string | null
  effectiveEnd?: string | null
  status?: number
}

export interface TierRegionPriceVo {
  id: Id
  skuId: Id
  customerLevel: string | null
  provinceCode: string | null
  cityCode: string | null
  price: string
  priority: number | null
  status: number
  createTime: string | null
  updateTime: string | null
}

export interface TierRegionPriceSavePayload {
  skuId: Id
  customerLevel?: string | null
  provinceCode?: string | null
  cityCode?: string | null
  price: string
  priority?: number | null
  status?: number
}

export interface LadderPriceAdminVo {
  id: Id
  skuId: Id
  minQty: number
  maxQty: number | null
  price: string
  status: number
  createTime: string | null
  updateTime: string | null
}

export interface LadderPriceSavePayload {
  skuId: Id
  minQty: number
  maxQty?: number | null
  price: string
  status?: number
}

export interface PromoRuleVo {
  id: Id
  name: string
  ruleType: PromoRuleType
  mainSkuId: Id | null
  giftSkuId: Id
  thresholdQty: number | null
  thresholdAmount: string | null
  giftQty: number | null
  stackable: boolean
  maxGiftQty: number | null
  startTime: string | null
  endTime: string | null
  priority: number | null
  status: PromoRuleStatus
  remark: string | null
  createTime: string | null
  updateTime: string | null
}

export interface PromoRuleSavePayload {
  name: string
  ruleType: PromoRuleType
  mainSkuId?: Id | null
  giftSkuId: Id
  thresholdQty?: number | null
  thresholdAmount?: string | null
  giftQty: number
  stackable?: boolean
  maxGiftQty?: number | null
  startTime?: string | null
  endTime?: string | null
  priority?: number
  status?: PromoRuleStatus
  remark?: string
}
