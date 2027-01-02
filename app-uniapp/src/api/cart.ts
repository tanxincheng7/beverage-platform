import { get, post, put, del } from '@/utils/request'
import type { Id } from '@/types/api'
import { toPayloadId } from '@/types/api'
import type { CartVo } from '@/types/cart'

export function getCart(silent = false): Promise<CartVo> {
  return get<CartVo>('/api/v1/store/cart', undefined, silent)
}

export function addCartItem(skuId: Id, qty: number): Promise<CartVo> {
  return post<CartVo>('/api/v1/store/cart/items', { skuId: toPayloadId(skuId), qty })
}

export function updateCartItem(skuId: Id, qty: number): Promise<CartVo> {
  return put<CartVo>(`/api/v1/store/cart/items/${encodeURIComponent(String(skuId))}`, { qty })
}

export function removeCartItem(skuId: Id): Promise<CartVo> {
  return del<CartVo>(`/api/v1/store/cart/items/${encodeURIComponent(String(skuId))}`)
}

export function clearCart(): Promise<void> {
  return del<void>('/api/v1/store/cart')
}
