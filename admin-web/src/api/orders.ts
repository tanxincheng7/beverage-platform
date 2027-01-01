import { get, post } from '@/utils/request'
import type { Id } from '@/types/api'
import type { DeliverySlipVo, OrderDetailVo, ShipPayload } from '@/types/order'

const BASE = '/v1/admin/orders'

function pid(id: Id): string {
  return encodeURIComponent(String(id))
}

export function getAdminOrder(id: Id): Promise<OrderDetailVo> {
  return get<OrderDetailVo>(`${BASE}/${pid(id)}`)
}

export function startPicking(id: Id): Promise<OrderDetailVo> {
  return post<OrderDetailVo>(`${BASE}/${pid(id)}/start-picking`)
}

export function reassignWarehouse(id: Id, warehouseId: Id): Promise<OrderDetailVo> {
  return post<OrderDetailVo>(`${BASE}/${pid(id)}/reassign-warehouse`, { warehouseId })
}

export function shipOrder(id: Id, payload: ShipPayload): Promise<OrderDetailVo> {
  return post<OrderDetailVo>(`${BASE}/${pid(id)}/ship`, payload)
}

export function getDeliverySlip(id: Id): Promise<DeliverySlipVo> {
  return get<DeliverySlipVo>(`${BASE}/${pid(id)}/delivery-slip`)
}

export function confirmDelivery(id: Id, deliveryProofUrl?: string): Promise<OrderDetailVo> {
  return post<OrderDetailVo>(`${BASE}/${pid(id)}/confirm-delivery`, { deliveryProofUrl })
}
