import { get, post } from '@/utils/request'
import type { Id } from '@/types/api'
import type { GiftDebtSettlePayload, GiftDebtVo, OfflineSettlePayload, ReturnOrderVo } from '@/types/return'

const BASE = '/v1/admin/returns'

function pid(id: Id): string {
  return encodeURIComponent(String(id))
}

function compact(query: Record<string, unknown>): Record<string, unknown> {
  const result: Record<string, unknown> = {}
  Object.entries(query).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== '') {
      result[key] = value
    }
  })
  return result
}

export function listAdminReturns(query: { status?: string; orderId?: Id; storeId?: Id } = {}): Promise<ReturnOrderVo[]> {
  return get<ReturnOrderVo[]>(BASE, compact({ ...query }))
}

export function getAdminReturn(id: Id): Promise<ReturnOrderVo> {
  return get<ReturnOrderVo>(`${BASE}/${pid(id)}`)
}

export function approveReturn(id: Id, remark?: string): Promise<ReturnOrderVo> {
  return post<ReturnOrderVo>(`${BASE}/${pid(id)}/approve`, { remark })
}

export function rejectReturn(id: Id, reason: string): Promise<ReturnOrderVo> {
  return post<ReturnOrderVo>(`${BASE}/${pid(id)}/reject`, { reason })
}

export function receiveReturn(id: Id, items: Array<{ returnItemId: Id; disposeType: string }>): Promise<ReturnOrderVo> {
  return post<ReturnOrderVo>(`${BASE}/${pid(id)}/receive`, { items })
}

export function offlineSettleReturn(id: Id, payload: OfflineSettlePayload): Promise<ReturnOrderVo> {
  return post<ReturnOrderVo>(`${BASE}/${pid(id)}/offline-settle`, payload)
}

export function retryReturnRefund(id: Id): Promise<ReturnOrderVo> {
  return post<ReturnOrderVo>(`${BASE}/${pid(id)}/retry-refund`)
}

export function listGiftDebts(query: { status?: string; orderId?: Id; storeId?: Id } = {}): Promise<GiftDebtVo[]> {
  return get<GiftDebtVo[]>(`${BASE}/gift-debts`, compact({ ...query }))
}

export function settleGiftDebt(id: Id, payload: GiftDebtSettlePayload): Promise<GiftDebtVo> {
  return post<GiftDebtVo>(`${BASE}/gift-debts/${pid(id)}/settle`, payload)
}
