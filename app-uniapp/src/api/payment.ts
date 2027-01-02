import { post } from '@/utils/request'
import type { PaymentCreateRequest, PaymentCreateVo, OfflineTransferRequest, PaymentRecordVo } from '@/types/payment'
import { toPayloadId } from '@/types/api'

export function createOrderPayment(payload: PaymentCreateRequest, silent = false): Promise<PaymentCreateVo> {
  return post<PaymentCreateVo>(
    '/api/v1/store/payments',
    { ...payload, orderId: toPayloadId(payload.orderId) },
    silent
  )
}

export function submitOfflineTransfer(payload: OfflineTransferRequest, silent = false): Promise<PaymentRecordVo> {
  return post<PaymentRecordVo>(
    '/api/v1/store/payments/offline-transfer',
    { ...payload, orderId: toPayloadId(payload.orderId) },
    silent
  )
}
