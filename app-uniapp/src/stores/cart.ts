import { defineStore } from 'pinia'
import { addCartItem, clearCart as apiClearCart, getCart, removeCartItem, updateCartItem } from '@/api/cart'
import type { Id } from '@/types/api'
import type { CartItemVo, CartVo } from '@/types/cart'

interface CartState {
  cart: CartVo | null
  loaded: boolean
  loading: boolean
  pendingSku: string
}

export const useCartStore = defineStore('cart', {
  state: (): CartState => ({
    cart: null,
    loaded: false,
    loading: false,
    pendingSku: ''
  }),
  getters: {
    items(state): CartItemVo[] {
      return state.cart?.items ?? []
    },
    totalQty(state): number {
      return (state.cart?.items ?? []).reduce((sum, item) => sum + item.qty, 0)
    },
    goodsAmount(state): string | null {
      return state.cart?.goodsAmount ?? null
    },
    wholesalePriceVisible(state): boolean {
      return state.cart?.wholesalePriceVisible ?? false
    }
  },
  actions: {
    qtyOf(skuId: Id | string): number {
      const item = (this.cart?.items ?? []).find((row) => String(row.skuId) === String(skuId))
      return item?.qty ?? 0
    },
    async fetchCart(silent = false): Promise<void> {
      this.loading = true
      try {
        this.cart = await getCart(silent)
        this.loaded = true
      } catch {
        // 错误已由请求层提示（silent 时由调用方处理）
      } finally {
        this.loading = false
      }
    },
    async addItem(skuId: Id | string, qty: number): Promise<boolean> {
      const key = String(skuId)
      if (this.pendingSku === key) {
        return false
      }
      this.pendingSku = key
      try {
        this.cart = await addCartItem(skuId, qty)
        this.loaded = true
        return true
      } catch {
        return false
      } finally {
        this.pendingSku = ''
      }
    },
    async updateItem(skuId: Id | string, qty: number): Promise<boolean> {
      if (qty <= 0) {
        return this.removeItem(skuId)
      }
      const key = String(skuId)
      if (this.pendingSku === key) {
        return false
      }
      this.pendingSku = key
      try {
        this.cart = await updateCartItem(skuId, qty)
        this.loaded = true
        return true
      } catch {
        return false
      } finally {
        this.pendingSku = ''
      }
    },
    async removeItem(skuId: Id | string): Promise<boolean> {
      const key = String(skuId)
      if (this.pendingSku === key) {
        return false
      }
      this.pendingSku = key
      try {
        this.cart = await removeCartItem(skuId)
        this.loaded = true
        return true
      } catch {
        return false
      } finally {
        this.pendingSku = ''
      }
    },
    async clearAll(): Promise<boolean> {
      if (this.pendingSku) {
        return false
      }
      this.pendingSku = 'ALL'
      try {
        await apiClearCart()
        this.cart = { items: [], goodsAmount: '0.00', wholesalePriceVisible: this.wholesalePriceVisible }
        this.loaded = true
        return true
      } catch {
        return false
      } finally {
        this.pendingSku = ''
      }
    },
    reset(): void {
      this.cart = null
      this.loaded = false
      this.loading = false
      this.pendingSku = ''
    }
  }
})
