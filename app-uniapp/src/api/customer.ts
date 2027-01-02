import { get, post, put } from '@/utils/request'
import type { Id } from '@/types/api'
import type { StoreApplyRequest, StoreDetailVo, StoreSummaryVo, StoreUpdateRequest } from '@/types/auth'
import type { MemberCreateRequest, MemberUpdateRequest, MemberVo } from '@/types/auth'

export function getMyStores(): Promise<StoreSummaryVo[]> {
  return get<StoreSummaryVo[]>('/api/v1/customer/my/stores')
}

export function getStoreDetail(storeId: Id, silent = false): Promise<StoreDetailVo> {
  return get<StoreDetailVo>(`/api/v1/customer/stores/${encodeURIComponent(String(storeId))}`, undefined, silent)
}

export function applyStore(payload: StoreApplyRequest): Promise<StoreDetailVo> {
  return post<StoreDetailVo>('/api/v1/customer/stores/apply', payload)
}

export function updateStore(storeId: Id, payload: StoreUpdateRequest): Promise<StoreDetailVo> {
  return put<StoreDetailVo>(`/api/v1/customer/stores/${encodeURIComponent(String(storeId))}`, payload)
}

export function listStoreMembers(storeId: Id, silent = false): Promise<MemberVo[]> {
  return get<MemberVo[]>(`/api/v1/customer/stores/${encodeURIComponent(String(storeId))}/members`, undefined, silent)
}

export function createStoreMember(storeId: Id, payload: MemberCreateRequest, silent = false): Promise<MemberVo> {
  return post<MemberVo>(
    `/api/v1/customer/stores/${encodeURIComponent(String(storeId))}/members`,
    payload,
    silent
  )
}

export function updateStoreMember(
  storeId: Id,
  memberId: Id,
  payload: MemberUpdateRequest,
  silent = false
): Promise<MemberVo> {
  return put<MemberVo>(
    `/api/v1/customer/stores/${encodeURIComponent(String(storeId))}/members/${encodeURIComponent(String(memberId))}`,
    payload,
    silent
  )
}
