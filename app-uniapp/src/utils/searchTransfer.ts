const PENDING_CATEGORY_KEYWORD_KEY = 'beverage_pending_category_keyword'

/** tabBar 页面不能用 navigateTo 携带 query；首页搜索词经本地存储暂存后由分类页 onShow 消费 */
export function setPendingCategoryKeyword(keyword: string): void {
  try {
    uni.setStorageSync(PENDING_CATEGORY_KEYWORD_KEY, keyword)
  } catch {
    // 存储不可用时分类页仅回退为默认列表
  }
}

export function consumePendingCategoryKeyword(): string | null {
  try {
    const raw = uni.getStorageSync(PENDING_CATEGORY_KEYWORD_KEY)
    if (typeof raw === 'string') {
      uni.removeStorageSync(PENDING_CATEGORY_KEYWORD_KEY)
      return raw
    }
  } catch {
    // ignore
  }
  return null
}
