<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listStoreProducts } from '@/api/product'
import type { Id } from '@/types/api'
import type { StoreSkuVo } from '@/types/product'
import { useAuthStore } from '@/stores/auth'
import { useCartStore } from '@/stores/cart'
import { getStatusBarHeight } from '@/utils/platform'
import { consumePendingCategoryKeyword } from '@/utils/searchTransfer'
import PriceDisplay from '@/components/PriceDisplay.vue'
import Stepper from '@/components/Stepper.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const cart = useCartStore()
const statusBarHeight = getStatusBarHeight()

const keyword = ref('')
const selectedCategory = ref<string>('ALL')
const categories = ref<string[]>([])
const products = ref<StoreSkuVo[]>([])
const loading = ref(false)
const initialized = ref(false)
const errorMessage = ref('')

const hasStore = computed(() => Boolean(auth.storeContext))
const cartCount = computed(() => cart.totalQty)

function isImageUrl(value: string): boolean {
  return /^https?:\/\//i.test(value) || /^data:image\//i.test(value)
}

function productSpec(sku: StoreSkuVo): string {
  const parts: string[] = []
  if (sku.spec) {
    parts.push(sku.spec)
  }
  if (sku.boxQty) {
    parts.push(`${sku.boxQty} 瓶/箱`)
  }
  if (sku.moq && sku.moq > 1) {
    parts.push(`${sku.moq} 箱起订`)
  }
  return parts.length > 0 ? parts.join(' · ') : '整箱装'
}

async function fetchProducts(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    const params: { categoryId?: Id; keyword?: string } = {}
    if (selectedCategory.value !== 'ALL') {
      params.categoryId = selectedCategory.value
    }
    if (keyword.value.trim()) {
      params.keyword = keyword.value.trim()
    }
    products.value = await listStoreProducts(params)
    initialized.value = true
  } catch (err) {
    errorMessage.value = err instanceof Error ? err.message : '加载失败'
  } finally {
    loading.value = false
  }
}

async function loadCategories(): Promise<void> {
  try {
    const all = await listStoreProducts()
    const ids: string[] = []
    all.forEach((sku) => {
      const id = String(sku.categoryId)
      if (id && !ids.includes(id)) {
        ids.push(id)
      }
    })
    categories.value = ids
  } catch {
    // 分类加载失败时仍允许搜索与“全部”列表
  }
}

async function loadAll(): Promise<void> {
  if (!auth.isLoggedIn && !auth.token) {
    uni.reLaunch({ url: '/pages/login/index' })
    return
  }
  try {
    await auth.ensureReady()
    if (!auth.storeContext && !auth.bootstrapped) {
      await auth.bootstrap()
    }
    if (!auth.storeContext) {
      products.value = []
      categories.value = []
      return
    }
    await Promise.all([loadCategories(), fetchProducts(), cart.fetchCart(true)])
  } catch (err) {
    errorMessage.value = err instanceof Error ? err.message : '加载失败'
  }
}

onShow(() => {
  const pendingKeyword = consumePendingCategoryKeyword()
  if (pendingKeyword !== null) {
    keyword.value = pendingKeyword
    selectedCategory.value = 'ALL'
  }
  if (!initialized.value) {
    void loadAll()
  } else {
    void cart.fetchCart(true)
    void fetchProducts()
  }
})

function handlePrivacyAccepted(): void {
  if (!initialized.value) {
    void loadAll()
  } else {
    void fetchProducts()
  }
}

function selectCategory(category: string): void {
  if (selectedCategory.value === category) {
    return
  }
  selectedCategory.value = category
  void fetchProducts()
}

function handleSearch(): void {
  void fetchProducts()
}

function resetSearch(): void {
  keyword.value = ''
  selectedCategory.value = 'ALL'
  void fetchProducts()
}

async function handleQtyChange(skuId: Id, next: number): Promise<void> {
  const current = cart.qtyOf(skuId)
  if (next <= 0) {
    await cart.updateItem(skuId, 0)
    return
  }
  if (current <= 0) {
    await cart.addItem(skuId, next)
    return
  }
  await cart.updateItem(skuId, next)
}

function goDetail(skuId: Id): void {
  uni.navigateTo({ url: `/pages/product/detail?skuId=${encodeURIComponent(String(skuId))}` })
}

function goCart(): void {
  uni.navigateTo({ url: '/pages/cart/index' })
}

function goRegister(): void {
  uni.navigateTo({ url: '/pages/store/register' })
}

function goHome(): void {
  uni.switchTab({ url: '/pages/index/index' })
}
</script>

<template>
  <view class="page category-page">
    <view class="category-header" :style="{ paddingTop: `${statusBarHeight}px` }">
      <view class="category-topbar">
        <view class="category-topbar__title">分类与搜索</view>
        <view class="category-topbar__cart" @tap="goCart">
          <text class="category-topbar__cart-text">购物车</text>
          <text v-if="cartCount > 0" class="category-topbar__cart-badge num">{{ cartCount > 99 ? '99+' : cartCount }}</text>
        </view>
      </view>
      <view class="category-search">
        <input
          v-model="keyword"
          class="category-search__input"
          confirm-type="search"
          placeholder="搜索饮料名称 / SKU 编码"
          placeholder-class="category-search__placeholder"
          @confirm="handleSearch"
        />
        <view v-if="keyword" class="category-search__clear" @tap="resetSearch">
          <text>清空</text>
        </view>
        <view class="category-search__btn" @tap="handleSearch">
          <text>搜索</text>
        </view>
      </view>
    </view>

    <view v-if="!hasStore && initialized && !loading" class="empty-state">
      <view class="empty-state__icon">门店</view>
      <view class="muted">尚未关联门店，请先提交门店入驻资料</view>
      <view class="btn-primary category-empty-btn" @tap="goRegister">
        <text>申请门店入驻</text>
      </view>
    </view>

    <view v-else class="category-body">
      <scroll-view scroll-y class="category-side">
        <view
          class="category-side__item"
          :class="{ 'is-active': selectedCategory === 'ALL' }"
          @tap="selectCategory('ALL')"
        >
          <text class="category-side__text">全部</text>
        </view>
        <view
          v-for="categoryId in categories"
          :key="categoryId"
          class="category-side__item"
          :class="{ 'is-active': selectedCategory === categoryId }"
          @tap="selectCategory(categoryId)"
        >
          <text class="category-side__text category-side__text--wrap">分类 {{ categoryId }}</text>
        </view>
      </scroll-view>

      <scroll-view scroll-y class="category-main">
        <view class="category-main__inner">
          <view v-if="loading" class="category-skeleton">
            <view v-for="n in 4" :key="n" class="skeleton category-skeleton__card" />
          </view>

          <view v-else-if="products.length === 0" class="empty-state">
            <view class="empty-state__icon">空</view>
            <view class="muted">{{ errorMessage || '没有找到符合条件的整箱商品' }}</view>
            <view class="btn-ghost category-empty-btn" @tap="keyword ? resetSearch() : goHome()">
              <text>{{ keyword ? '清空条件' : '去逛逛' }}</text>
            </view>
          </view>

          <view v-else class="category-list">
            <view
              v-for="sku in products"
              :key="String(sku.skuId)"
              class="category-card"
              @tap="goDetail(sku.skuId)"
            >
              <view class="category-card__image-wrap">
                <image
                  v-if="isImageUrl(sku.mainImage || '')"
                  class="category-card__image"
                  :src="sku.mainImage || ''"
                  mode="aspectFill"
                />
                <view v-else class="category-card__placeholder">
                  <text class="category-card__placeholder-text">整箱</text>
                </view>
              </view>
              <view class="category-card__info">
                <view class="category-card__name ellipsis-2">{{ sku.skuName }}</view>
                <view class="category-card__spec ellipsis">{{ productSpec(sku) }}</view>
                <view class="category-card__price">
                  <PriceDisplay :visible="sku.wholesalePriceVisible" :price="sku.basePrice" size="md" />
                </view>
                <view class="category-card__foot" @tap.stop>
                  <Stepper
                    :value="cart.qtyOf(sku.skuId)"
                    :loading="cart.pendingSku === String(sku.skuId)"
                    @change="(next) => handleQtyChange(sku.skuId, next)"
                  />
                </view>
              </view>
            </view>
          </view>
        </view>
      </scroll-view>
    </view>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.category-page {
  height: calc(100vh - var(--window-top, 0px) - var(--window-bottom, 0px));
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.category-header {
  background: $bg-surface;
  padding: 0 $page-pad 16rpx;
  border-bottom: 2rpx solid $border-subtle;
  flex-shrink: 0;
}

.category-topbar {
  height: $nav-h;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.category-topbar__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
}

.category-topbar__cart {
  min-height: $hit-min;
  display: flex;
  align-items: center;
  gap: 8rpx;
  padding-left: 16rpx;
}

.category-topbar__cart-text {
  font-size: $fs-sm;
  color: $brand-600;
  font-weight: $fw-medium;
}

.category-topbar__cart-badge {
  min-width: 32rpx;
  height: 32rpx;
  padding: 0 8rpx;
  border-radius: $r-full;
  background: $danger-500;
  color: $gray-0;
  font-size: 20rpx;
  line-height: 32rpx;
  text-align: center;
}

.category-search {
  height: 72rpx;
  display: flex;
  align-items: center;
  background: $gray-50;
  border-radius: $r-full;
  padding-left: 24rpx;
}

.category-search__input {
  flex: 1;
  height: 72rpx;
  font-size: $fs-base;
  color: $text-1;
}

.category-search__placeholder {
  color: $text-disabled;
  font-size: 26rpx;
}

.category-search__clear {
  min-height: $hit-min;
  display: flex;
  align-items: center;
  padding: 0 12rpx;
  font-size: $fs-sm;
  color: $text-4;
}

.category-search__btn {
  min-width: 112rpx;
  min-height: $hit-min;
  margin: -14rpx 0;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: $fs-sm;
  color: $brand-600;
  font-weight: $fw-semibold;
}

.category-body {
  flex: 1;
  min-height: 0;
  display: flex;
}

.category-side {
  width: 180rpx;
  flex-shrink: 0;
  height: 100%;
  background: $gray-50;
  border-right: 2rpx solid $border-subtle;
}

.category-side__item {
  min-height: 104rpx;
  padding: 16rpx 12rpx;
  display: flex;
  align-items: center;
  justify-content: center;
  border-left: 6rpx solid transparent;
}

.category-side__item.is-active {
  background: $bg-surface;
  border-left-color: $brand-600;
}

.category-side__text {
  font-size: $fs-sm;
  color: $text-3;
  text-align: center;
}

.category-side__item.is-active .category-side__text {
  color: $brand-700;
  font-weight: $fw-semibold;
}

.category-side__text--wrap {
  word-break: break-all;
  line-height: 1.4;
}

.category-main {
  flex: 1;
  min-width: 0;
  height: 100%;
}

.category-main__inner {
  padding: 16rpx;
}

.category-skeleton__card {
  height: 220rpx;
  margin-bottom: 16rpx;
}

.category-empty-btn {
  margin-top: 24rpx;
  padding: 0 32rpx;
}

.category-list {
  display: flex;
  flex-direction: column;
  gap: 16rpx;
}

.category-card {
  display: flex;
  gap: 16rpx;
  padding: 16rpx;
  background: $bg-surface;
  border-radius: $r-lg;
  box-shadow: $shadow-sm;
}

.category-card__image-wrap {
  width: 160rpx;
  height: 160rpx;
  flex-shrink: 0;
  border-radius: $r-md;
  overflow: hidden;
  background: $gray-50;
}

.category-card__image {
  width: 100%;
  height: 100%;
}

.category-card__placeholder {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: $gray-100;
}

.category-card__placeholder-text {
  font-size: $fs-aux;
  color: $text-4;
}

.category-card__info {
  flex: 1;
  min-width: 0;
}

.category-card__name {
  font-size: $fs-base;
  font-weight: $fw-medium;
  color: $text-1;
  line-height: 40rpx;
}

.category-card__spec {
  margin-top: 4rpx;
  font-size: $fs-aux;
  color: $text-4;
}

.category-card__price {
  margin-top: 8rpx;
}

.category-card__foot {
  margin-top: 8rpx;
  display: flex;
  justify-content: flex-end;
}
</style>
