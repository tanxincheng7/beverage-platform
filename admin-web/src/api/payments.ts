import { post } from '@/utils/request'
import type { Id } from '@/types/api'
import type { PaymentRecordVo } from '@/types/payment'

function pid(id: Id): string {
  return encodeURIComponent(String(id))
}

export function approveOfflinePayment(id: Id, remark?: string): Promise<PaymentRecordVo> {
  return post<PaymentRecordVo>(`/v1/admin/payments/${pid(id)}/offline-approve`, { remark })
}

export function rejectOfflinePayment(id: Id, remark: string): Promise<PaymentRecordVo> {
  return post<PaymentRecordVo>(`/v1/admin/payments/${pid(id)}/offline-reject`, { remark })
}
