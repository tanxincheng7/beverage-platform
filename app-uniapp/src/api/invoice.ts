import { del, get, post, put } from '@/utils/request'
import { toPayloadId } from '@/types/api'
import type { Id } from '@/types/api'
import type {
  InvoiceRequestCreateRequest,
  InvoiceRequestVo,
  InvoiceTitleRequest,
  InvoiceTitleVo
} from '@/types/invoice'

export function listInvoiceTitles(): Promise<InvoiceTitleVo[]> {
  return get<InvoiceTitleVo[]>('/api/v1/store/invoice-titles')
}

export function createInvoiceTitle(payload: InvoiceTitleRequest): Promise<InvoiceTitleVo> {
  return post<InvoiceTitleVo>('/api/v1/store/invoice-titles', payload)
}

export function updateInvoiceTitle(titleId: Id, payload: InvoiceTitleRequest): Promise<InvoiceTitleVo> {
  return put<InvoiceTitleVo>(`/api/v1/store/invoice-titles/${encodeURIComponent(String(titleId))}`, payload)
}

export function deleteInvoiceTitle(titleId: Id): Promise<boolean> {
  return del<boolean>(`/api/v1/store/invoice-titles/${encodeURIComponent(String(titleId))}`)
}

export function createInvoiceRequest(payload: InvoiceRequestCreateRequest): Promise<InvoiceRequestVo> {
  return post<InvoiceRequestVo>('/api/v1/store/invoice-requests', {
    ...payload,
    titleId: toPayloadId(payload.titleId),
    orderIds: payload.orderIds.map((id) => toPayloadId(id))
  })
}

export function listInvoiceRequests(status?: string): Promise<InvoiceRequestVo[]> {
  return get<InvoiceRequestVo[]>('/api/v1/store/invoice-requests', status ? { status } : undefined)
}

export function getInvoiceRequest(requestId: Id): Promise<InvoiceRequestVo> {
  return get<InvoiceRequestVo>(`/api/v1/store/invoice-requests/${encodeURIComponent(String(requestId))}`)
}
