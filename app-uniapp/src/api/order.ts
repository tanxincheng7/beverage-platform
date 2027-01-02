import { post } from '@/utils/request'
import { toPayloadId } from '@/types/api'
import type { OrderCreateRequest, OrderDetailVo } from '@/types/order'

export function createStoreOrder(payload: OrderCreateRequest, silent = false): Promise<OrderDetailVo> {
  const items = payload.items.map((item) => ({ skuId: toPayloadId(item.skuId), qty: item.qty }))
  return post<OrderDetailVo>('/api/v1/store/orders', { ...payload, items }, silent)
}
