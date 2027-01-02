import { get, post } from '@/utils/request'
import type { Id, PageResultVo } from '@/types/api'
import type { AdminOrderListQuery, AdminOrderSummaryVo, DeliverySlipVo, OrderDetailVo, ShipPayload } from '@/types/order'

const BASE = '/v1/admin/orders'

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

/** GET /api/v1/admin/orders 后台订单分页列表（手机号已脱敏） */
export function listAdminOrders(query: AdminOrderListQuery = {}): Promise<PageResultVo<AdminOrderSummaryVo>> {
  return get<PageResultVo<AdminOrderSummaryVo>>(BASE, compact({ ...query }))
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
