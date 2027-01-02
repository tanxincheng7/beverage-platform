import { get, post } from '@/utils/request'
import type { Id, PageResultVo } from '@/types/api'
import type { OfflinePaymentQuery, PaymentRecordVo } from '@/types/payment'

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

/** GET /api/v1/admin/payments/offline 对公转账回单分页列表（默认 offlineVerifyStatus=WAIT_VERIFY） */
export function listOfflinePayments(query: OfflinePaymentQuery = {}): Promise<PageResultVo<PaymentRecordVo>> {
  return get<PageResultVo<PaymentRecordVo>>('/v1/admin/payments/offline', compact({ ...query }))
}

export function approveOfflinePayment(id: Id, remark?: string): Promise<PaymentRecordVo> {
  return post<PaymentRecordVo>(`/v1/admin/payments/${pid(id)}/offline-approve`, { remark })
}

export function rejectOfflinePayment(id: Id, remark: string): Promise<PaymentRecordVo> {
  return post<PaymentRecordVo>(`/v1/admin/payments/${pid(id)}/offline-reject`, { remark })
}
