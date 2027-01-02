import { del, get, post } from '@/utils/request'
import type { Id } from '@/types/api'
import { toPayloadId } from '@/types/api'
import type {
  CategoryVo,
  QuoteRequest,
  QuoteResultVo,
  StoreFavoriteVo,
  StoreSkuDetailVo,
  StoreSkuVo
} from '@/types/product'

export function listStoreCategories(): Promise<CategoryVo[]> {
  return get<CategoryVo[]>('/api/v1/store/categories')
}

export function listStoreProducts(params: { categoryId?: Id; keyword?: string } = {}): Promise<StoreSkuVo[]> {
  return get<StoreSkuVo[]>('/api/v1/store/products', { ...params })
}

export function getStoreProductDetail(skuId: Id): Promise<StoreSkuDetailVo> {
  return get<StoreSkuDetailVo>(`/api/v1/store/products/${encodeURIComponent(String(skuId))}`)
}

export function quoteProducts(payload: QuoteRequest, silent = false): Promise<QuoteResultVo> {
  const items = payload.items.map((item) => ({ skuId: toPayloadId(item.skuId), qty: item.qty }))
  return post<QuoteResultVo>('/api/v1/store/products/quote', { items }, silent)
}

export function listFavorites(silent = false): Promise<StoreFavoriteVo[]> {
  return get<StoreFavoriteVo[]>('/api/v1/store/favorites', undefined, silent)
}

export function addFavorite(skuId: Id): Promise<StoreFavoriteVo> {
  return post<StoreFavoriteVo>('/api/v1/store/favorites', { skuId: toPayloadId(skuId) })
}

export function deleteFavorite(favoriteId: Id): Promise<{ deleted: boolean }> {
  return del<{ deleted: boolean }>(`/api/v1/store/favorites/${encodeURIComponent(String(favoriteId))}`)
}
