import type { Id } from './api'

export interface CategoryVo {
  id: Id
  parentId: Id | null
  name: string
  icon: string | null
  sort: number | null
  status: string
  createTime: string | null
  updateTime: string | null
}

export interface StoreSkuVo {
  skuId: Id
  spuId: Id
  skuCode: string
  skuName: string
  spuName: string
  categoryId: Id
  flavor: string | null
  spec: string | null
  boxQty: number | null
  mainImage: string | null
  moq: number | null
  mixGroup: string | null
  basePrice: string | null
  wholesalePriceVisible: boolean
}

export interface LadderPriceVo {
  minQty: number
  maxQty: number | null
  price: string
}

export interface StoreSkuDetailVo {
  skuId: Id
  spuId: Id
  skuCode: string
  skuName: string
  spuName: string
  brand: string | null
  categoryId: Id
  flavor: string | null
  spec: string | null
  boxQty: number | null
  mainImage: string | null
  description: string | null
  moq: number | null
  mixGroup: string | null
  unit: string | null
  status: string
  basePrice: string | null
  storeSpecificPrice: string | null
  ladderPrices: LadderPriceVo[] | null
  wholesalePriceVisible: boolean
}

export interface StoreFavoriteVo {
  favoriteId: Id
  skuId: Id
  skuName: string
  basePrice: string | null
  freqCount: number | null
  lastOrderTime: string | null
  createTime: string | null
}

export interface PurchaseItem {
  skuId: Id
  qty: number
}

export interface QuoteRequest {
  items: PurchaseItem[]
}

export interface PriceQuoteSnapshot {
  skuId: Id
  skuName: string
  unitPrice: string
  priceType: 'STORE_SPECIFIC' | 'TIER_REGION' | 'LADDER' | 'BASE' | string
  matchedRuleId: Id | null
  qty: number
  lineAmount: string
}

export interface GiftSnapshot {
  promoRuleId: Id
  ruleType: 'BUY_X_GIFT_Y' | 'FULL_AMOUNT_GIFT' | string
  triggerThreshold: string
  giftSkuId: Id
  giftSkuName: string
  giftQty: number
  giftRefPrice: string
}

export interface QuoteResultVo {
  items: PriceQuoteSnapshot[]
  goodsAmount: string
  totalAmount: string
  gifts: GiftSnapshot[]
}
