import { del, get, post, put } from '@/utils/request'
import { toPayloadId } from '@/utils/format'
import type { BatchDeleteVo, Id } from '@/types/api'
import type {
  AreaRuleCreatePayload,
  AreaRuleVo,
  CategoryCreatePayload,
  CategoryUpdatePayload,
  CategoryVo,
  LadderPriceAdminVo,
  LadderPriceSavePayload,
  PromoRuleSavePayload,
  PromoRuleVo,
  SkuAdminVo,
  SkuListQuery,
  SkuSavePayload,
  SpuListQuery,
  SpuSavePayload,
  SpuVo,
  StorePriceSavePayload,
  StorePriceVo,
  TierRegionPriceSavePayload,
  TierRegionPriceVo
} from '@/types/product'

const BASE = '/v1/admin/products'

function compactParams(query: Record<string, unknown>): Record<string, unknown> {
  const result: Record<string, unknown> = {}
  Object.entries(query).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== '') {
      result[key] = value
    }
  })
  return result
}

function pathId(id: Id): string {
  return encodeURIComponent(String(id))
}

// ---------- 分类 ----------
export function listCategories(): Promise<CategoryVo[]> {
  return get<CategoryVo[]>(`${BASE}/categories`)
}

export function createCategory(payload: CategoryCreatePayload): Promise<CategoryVo> {
  return post<CategoryVo>(`${BASE}/categories`, payload)
}

export function updateCategory(id: Id, payload: CategoryUpdatePayload): Promise<CategoryVo> {
  return put<CategoryVo>(`${BASE}/categories/${pathId(id)}`, payload)
}

export function batchDeleteCategories(ids: Id[]): Promise<BatchDeleteVo> {
  return post<BatchDeleteVo>(`${BASE}/categories/batch-delete`, { ids: ids.map((id) => toPayloadId(id)) })
}

// ---------- SPU ----------
export function listSpus(query: SpuListQuery = {}): Promise<SpuVo[]> {
  return get<SpuVo[]>(`${BASE}/spus`, compactParams({ ...query }))
}

export function createSpu(payload: SpuSavePayload): Promise<SpuVo> {
  return post<SpuVo>(`${BASE}/spus`, payload)
}

export function updateSpu(id: Id, payload: SpuSavePayload): Promise<SpuVo> {
  return put<SpuVo>(`${BASE}/spus/${pathId(id)}`, payload)
}

export function batchDeleteSpus(ids: Id[]): Promise<BatchDeleteVo> {
  return post<BatchDeleteVo>(`${BASE}/spus/batch-delete`, { ids: ids.map((id) => toPayloadId(id)) })
}

// ---------- SKU ----------
export function listSkus(query: SkuListQuery = {}): Promise<SkuAdminVo[]> {
  return get<SkuAdminVo[]>(`${BASE}/skus`, compactParams({ ...query }))
}

export function createSku(payload: SkuSavePayload): Promise<SkuAdminVo> {
  return post<SkuAdminVo>(`${BASE}/skus`, payload)
}

export function updateSku(id: Id, payload: SkuSavePayload): Promise<SkuAdminVo> {
  return put<SkuAdminVo>(`${BASE}/skus/${pathId(id)}`, payload)
}

export function batchDeleteSkus(ids: Id[]): Promise<BatchDeleteVo> {
  return post<BatchDeleteVo>(`${BASE}/skus/batch-delete`, { ids: ids.map((id) => toPayloadId(id)) })
}

// ---------- 区域限售规则 ----------
export function listAreaRules(query: { targetType?: string; targetId?: Id } = {}): Promise<AreaRuleVo[]> {
  return get<AreaRuleVo[]>(`${BASE}/area-rules`, compactParams({ ...query }))
}

export function createAreaRule(payload: AreaRuleCreatePayload): Promise<AreaRuleVo> {
  return post<AreaRuleVo>(`${BASE}/area-rules`, payload)
}

export function batchDeleteAreaRules(ids: Id[]): Promise<BatchDeleteVo> {
  return post<BatchDeleteVo>(`${BASE}/area-rules/batch-delete`, { ids: ids.map((id) => toPayloadId(id)) })
}

// ---------- 买赠/满赠规则 ----------
export function listPromoRules(): Promise<PromoRuleVo[]> {
  return get<PromoRuleVo[]>(`${BASE}/promo-rules`)
}

export function createPromoRule(payload: PromoRuleSavePayload): Promise<PromoRuleVo> {
  return post<PromoRuleVo>(`${BASE}/promo-rules`, payload)
}

export function updatePromoRule(id: Id, payload: PromoRuleSavePayload): Promise<PromoRuleVo> {
  return put<PromoRuleVo>(`${BASE}/promo-rules/${pathId(id)}`, payload)
}

export function batchDeletePromoRules(ids: Id[]): Promise<BatchDeleteVo> {
  return post<BatchDeleteVo>(`${BASE}/promo-rules/batch-delete`, { ids: ids.map((id) => toPayloadId(id)) })
}

// ---------- 单店专属价 ----------
export function listStorePrices(query: { skuId?: Id; storeId?: Id } = {}): Promise<StorePriceVo[]> {
  return get<StorePriceVo[]>(`${BASE}/store-prices`, compactParams({ ...query }))
}

export function createStorePrice(payload: StorePriceSavePayload): Promise<StorePriceVo> {
  return post<StorePriceVo>(`${BASE}/store-prices`, payload)
}

export function updateStorePrice(id: Id, payload: StorePriceSavePayload): Promise<StorePriceVo> {
  return put<StorePriceVo>(`${BASE}/store-prices/${pathId(id)}`, payload)
}

export function deleteStorePrice(id: Id): Promise<boolean> {
  return del<boolean>(`${BASE}/store-prices/${pathId(id)}`)
}

// ---------- 客户等级/区域价 ----------
export function listTierRegionPrices(query: { skuId?: Id } = {}): Promise<TierRegionPriceVo[]> {
  return get<TierRegionPriceVo[]>(`${BASE}/tier-region-prices`, compactParams({ ...query }))
}

export function createTierRegionPrice(payload: TierRegionPriceSavePayload): Promise<TierRegionPriceVo> {
  return post<TierRegionPriceVo>(`${BASE}/tier-region-prices`, payload)
}

export function updateTierRegionPrice(id: Id, payload: TierRegionPriceSavePayload): Promise<TierRegionPriceVo> {
  return put<TierRegionPriceVo>(`${BASE}/tier-region-prices/${pathId(id)}`, payload)
}

export function deleteTierRegionPrice(id: Id): Promise<boolean> {
  return del<boolean>(`${BASE}/tier-region-prices/${pathId(id)}`)
}

// ---------- 整箱阶梯价 ----------
export function listLadderPrices(query: { skuId?: Id } = {}): Promise<LadderPriceAdminVo[]> {
  return get<LadderPriceAdminVo[]>(`${BASE}/ladder-prices`, compactParams({ ...query }))
}

export function createLadderPrice(payload: LadderPriceSavePayload): Promise<LadderPriceAdminVo> {
  return post<LadderPriceAdminVo>(`${BASE}/ladder-prices`, payload)
}

export function updateLadderPrice(id: Id, payload: LadderPriceSavePayload): Promise<LadderPriceAdminVo> {
  return put<LadderPriceAdminVo>(`${BASE}/ladder-prices/${pathId(id)}`, payload)
}

export function deleteLadderPrice(id: Id): Promise<boolean> {
  return del<boolean>(`${BASE}/ladder-prices/${pathId(id)}`)
}
