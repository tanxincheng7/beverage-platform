import { get, post } from '@/utils/request'
import { toPayloadId } from '@/types/api'
import type { Id, PageResultVo } from '@/types/api'
import type { OrderDetailVo, OrderSummaryVo } from '@/types/order'
import type { FreightPreviewVo, ReorderResultVo } from '@/types/payment'
import type { DeliveryType, OrderCreateRequest } from '@/types/order'

export function createStoreOrder(payload: OrderCreateRequest, silent = false): Promise<OrderDetailVo> {
  const items = payload.items.map((item) => ({ skuId: toPayloadId(item.skuId), qty: item.qty }))
  return post<OrderDetailVo>('/api/v1/store/orders', { ...payload, items }, silent)
}

export function previewFreight(
  payload: { items: Array<{ skuId: Id; qty: number }>; deliveryType: DeliveryType; freightTemplateId?: Id },
  silent = false
): Promise<FreightPreviewVo> {
  const items = payload.items.map((item) => ({ skuId: toPayloadId(item.skuId), qty: item.qty }))
  const body: Record<string, unknown> = { items, deliveryType: payload.deliveryType }
  if (payload.freightTemplateId !== undefined) {
    body.freightTemplateId = toPayloadId(payload.freightTemplateId)
  }
  return post<FreightPreviewVo>('/api/v1/store/orders/preview-freight', body, silent)
}

export function listStoreOrdersPage(params: {
  status?: string
  page?: number
  size?: number
}): Promise<PageResultVo<OrderSummaryVo>> {
  return get<PageResultVo<OrderSummaryVo>>('/api/v1/store/orders/page', { ...params })
}

export function listStoreOrders(status?: string): Promise<OrderSummaryVo[]> {
  return get<OrderSummaryVo[]>('/api/v1/store/orders', status ? { status } : undefined)
}

export function getStoreOrder(orderId: Id, silent = false): Promise<OrderDetailVo> {
  return get<OrderDetailVo>(`/api/v1/store/orders/${encodeURIComponent(String(orderId))}`, undefined, silent)
}

export function cancelStoreOrder(orderId: Id, silent = false): Promise<OrderDetailVo> {
  return post<OrderDetailVo>(`/api/v1/store/orders/${encodeURIComponent(String(orderId))}/cancel`, undefined, silent)
}

export function confirmStoreOrderReceive(orderId: Id): Promise<OrderDetailVo> {
  return post<OrderDetailVo>(`/api/v1/store/orders/${encodeURIComponent(String(orderId))}/confirm-receive`)
}

export function confirmStoreCreditOrder(orderId: Id, shareToken: string, silent = false): Promise<OrderDetailVo> {
  return post<OrderDetailVo>(
    `/api/v1/store/orders/${encodeURIComponent(String(orderId))}/confirm-credit`,
    { shareToken },
    silent
  )
}

export function reorderStoreOrder(orderId: Id, silent = false): Promise<ReorderResultVo> {
  return post<ReorderResultVo>(`/api/v1/store/orders/${encodeURIComponent(String(orderId))}/reorder`, undefined, silent)
}
