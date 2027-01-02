import { get, post } from '@/utils/request'
import { toPayloadId } from '@/types/api'
import type { Id } from '@/types/api'
import type { CreateReturnRequest, ReturnOrderVo } from '@/types/return'

export function createReturnOrder(payload: CreateReturnRequest, silent = false): Promise<ReturnOrderVo> {
  const body = {
    ...payload,
    orderId: toPayloadId(payload.orderId),
    items: payload.items.map((item) => ({ orderItemId: toPayloadId(item.orderItemId), qty: item.qty }))
  }
  return post<ReturnOrderVo>('/api/v1/store/returns', body, silent)
}

export function listStoreReturns(status?: string, silent = false): Promise<ReturnOrderVo[]> {
  return get<ReturnOrderVo[]>('/api/v1/store/returns', status ? { status } : undefined, silent)
}

export function getStoreReturn(returnId: Id, silent = false): Promise<ReturnOrderVo> {
  return get<ReturnOrderVo>(`/api/v1/store/returns/${encodeURIComponent(String(returnId))}`, undefined, silent)
}

export function cancelStoreReturn(returnId: Id, silent = false): Promise<ReturnOrderVo> {
  return post<ReturnOrderVo>(`/api/v1/store/returns/${encodeURIComponent(String(returnId))}/cancel`, undefined, silent)
}
