import type { Id } from './api'

export interface CartItemVo {
  skuId: Id
  skuName: string
  boxQty: number | null
  qty: number
  unitPrice: string | null
  priceType: string | null
  lineAmount: string | null
}

export interface CartVo {
  items: CartItemVo[]
  goodsAmount: string | null
  wholesalePriceVisible: boolean
}
