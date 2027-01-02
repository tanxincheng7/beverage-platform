const PENDING_ORDER_STATUS_KEY = 'beverage_pending_order_status'

/** tabBar 订单页不能通过 navigateTo 传参：快捷宫格先暂存筛选状态，由订单页 onShow 消费 */
export function setPendingOrderStatus(status: string): void {
  try {
    uni.setStorageSync(PENDING_ORDER_STATUS_KEY, status)
  } catch {
    // ignore
  }
}

export function consumePendingOrderStatus(): string | null {
  try {
    const raw = uni.getStorageSync(PENDING_ORDER_STATUS_KEY)
    if (typeof raw === 'string' && raw) {
      uni.removeStorageSync(PENDING_ORDER_STATUS_KEY)
      return raw
    }
  } catch {
    // ignore
  }
  return null
}
