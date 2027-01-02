import { get, post, put } from '@/utils/request'
import type { Id } from '@/types/api'
import type { StoreApplyRequest, StoreDetailVo, StoreSummaryVo, StoreUpdateRequest } from '@/types/auth'

export function getMyStores(): Promise<StoreSummaryVo[]> {
  return get<StoreSummaryVo[]>('/api/v1/customer/my/stores')
}

export function getStoreDetail(storeId: Id): Promise<StoreDetailVo> {
  return get<StoreDetailVo>(`/api/v1/customer/stores/${encodeURIComponent(String(storeId))}`)
}

export function applyStore(payload: StoreApplyRequest): Promise<StoreDetailVo> {
  return post<StoreDetailVo>('/api/v1/customer/stores/apply', payload)
}

export function updateStore(storeId: Id, payload: StoreUpdateRequest): Promise<StoreDetailVo> {
  return put<StoreDetailVo>(`/api/v1/customer/stores/${encodeURIComponent(String(storeId))}`, payload)
}
