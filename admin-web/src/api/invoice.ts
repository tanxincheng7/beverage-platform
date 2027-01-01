import { get, post, postForm } from '@/utils/request'
import type { Id } from '@/types/api'
import type { InvoiceRequestVo } from '@/types/invoice'

const BASE = '/v1/admin/invoice-requests'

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

export function listAdminInvoices(query: { status?: string; storeId?: Id } = {}): Promise<InvoiceRequestVo[]> {
  return get<InvoiceRequestVo[]>(BASE, compact({ ...query }))
}

export function getAdminInvoice(id: Id): Promise<InvoiceRequestVo> {
  return get<InvoiceRequestVo>(`${BASE}/${pid(id)}`)
}

export function processInvoice(id: Id): Promise<InvoiceRequestVo> {
  return post<InvoiceRequestVo>(`${BASE}/${pid(id)}/process`)
}

export function issueInvoice(id: Id, invoiceNo: string, file: File): Promise<InvoiceRequestVo> {
  const form = new FormData()
  form.append('invoiceNo', invoiceNo)
  form.append('file', file)
  return postForm<InvoiceRequestVo>(`${BASE}/${pid(id)}/issue`, form)
}

export function rejectInvoice(id: Id, reason: string): Promise<InvoiceRequestVo> {
  return post<InvoiceRequestVo>(`${BASE}/${pid(id)}/reject`, { reason })
}

export function redFlushInvoice(id: Id, redInvoiceNo: string, reason: string): Promise<InvoiceRequestVo> {
  return post<InvoiceRequestVo>(`/v1/admin/invoices/${pid(id)}/red-flush`, { redInvoiceNo, reason })
}
