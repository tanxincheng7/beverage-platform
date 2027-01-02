<script setup lang="ts">
import { computed, ref } from 'vue'
import { onPullDownRefresh, onShow } from '@dcloudio/uni-app'
import { listFavorites, listStoreProducts } from '@/api/product'
import type { Id } from '@/types/api'
import type { StoreFavoriteVo, StoreSkuVo } from '@/types/product'
import { useAuthStore } from '@/stores/auth'
import { useCartStore } from '@/stores/cart'
import { STORE_AUTH_STATUS } from '@/constants/enums'
import { getStatusBarHeight } from '@/utils/platform'
import { setPendingCategoryKeyword } from '@/utils/searchTransfer'
import PrivacyGate from '@/components/PrivacyGate.vue'
import PriceDisplay from '@/components/PriceDisplay.vue'
import Stepper from '@/components/Stepper.vue'

const auth = useAuthStore()
const cart = useCartStore()
const statusBarHeight = getStatusBarHeight()

const loading = ref(false)
const loaded = ref(false)
const errorMessage = ref('')
const products = ref<StoreSkuVo[]>([])
const favorites = ref<StoreFavoriteVo[]>([])
const keyword = ref('')

const storeName = computed(() => auth.currentStore?.storeName || '请选择门店')
const isVerified = computed(() => auth.storeContext?.storeAuthStatus === STORE_AUTH_STATUS.APPROVED)
const cartCount = computed(() => cart.totalQty)
const hasStore = computed(() => Boolean(auth.storeContext))

const productMap = computed<Record<string, StoreSkuVo>>(() => {
  const map: Record<string, StoreSkuVo> = {}
  products.value.forEach((item) => {
    map[String(item.skuId)] = item
  })
  return map
})

function favoriteSpec(fav: StoreFavoriteVo): string {
  const sku = productMap.value[String(fav.skuId)]
  if (!sku) {
    return '整箱装'
  }
  const parts: string[] = []
  if (sku.spec) {
    parts.push(sku.spec)
  }
  if (sku.boxQty) {
    parts.push(`${sku.boxQty} 瓶/箱`)
  }
  return parts.length > 0 ? parts.join(' · ') : '整箱装'
}

function productSpec(sku: StoreSkuVo): string {
  const parts = ['整箱']
  if (sku.boxQty) {
    parts.push(`${sku.boxQty} 瓶/箱`)
  }
  if (sku.spec) {
    parts.push(sku.spec)
  }
  return parts.join(' · ')
}

function skuImage(sku: StoreSkuVo | undefined): string {
  return sku?.mainImage || ''
}

function isImageUrl(value: string): boolean {
  return /^https?:\/\//i.test(value) || /^data:image\//i.test(value)
}

async function loadHome(showLoading = true): Promise<void> {
  if (!auth.isLoggedIn && !auth.token) {
    uni.reLaunch({ url: '/pages/login/index' })
    return
  }
  if (showLoading) {
    loading.value = true
  }
  errorMessage.value = ''
  try {
    await auth.ensureReady()
    if (!auth.storeContext) {
      await auth.refreshStoreContext().catch(() => undefined)
    }
    if (!auth.storeContext) {
      products.value = []
      favorites.value = []
      cart.reset()
      loaded.value = true
      return
    }
    const [productList, favoriteList] = await Promise.all([
      listStoreProducts(),
      listFavorites(true).catch(() => [] as StoreFavoriteVo[]),
      cart.fetchCart(true)
    ])
    products.value = productList
    favorites.value = favoriteList
    loaded.value = true
  } catch (err) {
    const message = err instanceof Error ? err.message : '加载失败'
    errorMessage.value = message
  } finally {
    loading.value = false
  }
}

onShow(() => {
  void loadHome(!loaded.value)
})

onPullDownRefresh(() => {
  void loadHome(false).finally(() => {
    uni.stopPullDownRefresh()
  })
})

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

function handleSearch(): void {
  // category 为 tabBar 页面，不能用 navigateTo 携带 query；关键词暂存后经 switchTab 跳转
  setPendingCategoryKeyword(keyword.value.trim())
  uni.switchTab({ url: '/pages/category/index' })
}

function goCategory(): void {
  setPendingCategoryKeyword('')
  uni.switchTab({ url: '/pages/category/index' })
}

function handlePrivacyAccepted(): void {
  if (!loaded.value) {
    void loadHome(true)
  }
}

function goCart(): void {
  uni.navigateTo({ url: '/pages/cart/index' })
}

function goStoreSwitch(): void {
  uni.navigateTo({ url: '/subpkg-store/switch' })
}

function goRegister(): void {
  uni.navigateTo({ url: '/subpkg-store/register' })
}

function goDetail(skuId: Id): void {
  uni.navigateTo({ url: `/pages/product/detail?skuId=${encodeURIComponent(String(skuId))}` })
}

function refreshProducts(): void {
  // 门店端暂无独立“热销”排行接口：用真实商品列表轮换展示，避免展示任何伪造热销数据
  if (products.value.length > 4) {
    products.value = [...products.value.slice(4), ...products.value.slice(0, 4)]
    return
  }
  void loadHome(false)
}
</script>

<template>
  <view class="page home-page">
    <view class="home-top" :style="{ paddingTop: `${statusBarHeight}px` }">
      <view class="home-topbar">
        <view class="home-store" @tap="goStoreSwitch">
          <view class="home-store__icon">
            <text class="home-store__icon-text">店</text>
          </view>
          <text class="home-store__name ellipsis">{{ storeName }}</text>
          <text class="home-store__arrow">▾</text>
        </view>
        <view class="home-cart" @tap="goCart">
          <view class="home-cart__icon">
            <text class="home-cart__icon-text">车</text>
          </view>
          <view v-if="cartCount > 0" class="home-cart__badge num">{{ cartCount > 99 ? '99+' : cartCount }}</view>
        </view>
      </view>

      <view class="home-search">
        <view class="home-search__box">
          <text class="home-search__icon">⌕</text>
          <input
            v-model="keyword"
            class="home-search__input"
            confirm-type="search"
            placeholder="搜索饮料名称"
            placeholder-class="home-search__placeholder"
            @confirm="handleSearch"
          />
        </view>
        <view class="home-search__btn" @tap="handleSearch">
          <text class="home-search__btn-text">搜索</text>
        </view>
      </view>
    </view>

    <view v-if="hasStore && !isVerified" class="unverified-bar" @tap="goRegister">
      <view class="unverified-bar__content">
        <view class="unverified-bar__title">门店未认证，暂无法查看批发价</view>
        <view class="unverified-bar__sub">上传营业执照即可解锁</view>
      </view>
      <view class="unverified-bar__cta">
        <text>申请认证 →</text>
      </view>
    </view>

    <view v-if="!hasStore && loaded && !loading" class="home-empty-store">
      <view class="card home-empty-store__card">
        <view class="home-empty-store__title">尚未关联门店</view>
        <view class="muted">提交门店入驻资料并通过认证后，即可查看批发价与下单。</view>
        <view class="btn-primary home-empty-store__btn" @tap="goRegister">
          <text>申请门店入驻</text>
        </view>
      </view>
    </view>

    <view v-else class="home-body">
      <view v-if="loading && !loaded" class="home-skeleton">
        <view class="skeleton home-skeleton__block" />
        <view class="home-skeleton__grid">
          <view v-for="n in 4" :key="n" class="skeleton home-skeleton__card" />
        </view>
      </view>

      <view v-else-if="errorMessage && products.length === 0" class="empty-state">
        <view class="empty-state__icon">!</view>
        <view class="muted">{{ errorMessage }}</view>
        <view class="btn-ghost home-retry" @tap="loadHome(true)">
          <text>重新加载</text>
        </view>
      </view>

      <template v-else>
        <view v-if="favorites.length > 0" class="home-section">
          <view class="section-head">
            <text class="section-title">常购清单</text>
            <text class="section-more" @tap="goCategory">全部 ›</text>
          </view>
          <scroll-view scroll-x class="fav-scroll" :show-scrollbar="false">
            <view class="fav-list">
              <view
                v-for="fav in favorites"
                :key="String(fav.favoriteId)"
                class="fav-card"
                @tap="goDetail(fav.skuId)"
              >
                <view class="fav-card__image">
                  <image
                    v-if="isImageUrl(skuImage(productMap[String(fav.skuId)]))"
                    class="fav-card__img"
                    :src="skuImage(productMap[String(fav.skuId)])"
                    mode="aspectFill"
                  />
                  <view v-else class="fav-card__placeholder">
                    <text class="fav-card__placeholder-text">整箱</text>
                  </view>
                </view>
                <view class="fav-card__name ellipsis">{{ fav.skuName }}</view>
                <view class="fav-card__spec ellipsis">{{ favoriteSpec(fav) }}</view>
                <view class="fav-card__price">
                  <PriceDisplay :visible="auth.wholesalePriceVisible" :price="fav.basePrice" size="md" />
                </view>
                <view class="fav-card__stepper" @tap.stop>
                  <Stepper
                    :value="cart.qtyOf(fav.skuId)"
                    :loading="cart.pendingSku === String(fav.skuId)"
                    mini
                    @change="(next) => handleQtyChange(fav.skuId, next)"
                  />
                </view>
              </view>
            </view>
          </scroll-view>
        </view>

        <view class="home-section">
          <view class="section-head">
            <text class="section-title">热销整箱</text>
            <view class="home-refresh" @tap="refreshProducts">
              <text class="home-refresh__text">换一批 ⇅</text>
            </view>
          </view>

          <view v-if="products.length === 0" class="empty-state">
            <view class="empty-state__icon">空</view>
            <view class="muted">当前区域暂无可售商品</view>
            <view class="btn-ghost home-retry" @tap="goCategory">
              <text>去逛逛</text>
            </view>
          </view>

          <view v-else class="goods-grid">
            <view
              v-for="sku in products"
              :key="String(sku.skuId)"
              class="goods-card"
              @tap="goDetail(sku.skuId)"
            >
              <view class="goods-card__image-wrap">
                <image
                  v-if="isImageUrl(skuImage(sku))"
                  class="goods-card__image"
                  :src="skuImage(sku)"
                  mode="aspectFill"
                />
                <view v-else class="goods-card__placeholder">
                  <text class="goods-card__placeholder-text">整箱饮料</text>
                </view>
              </view>
              <view class="goods-card__name ellipsis-2">{{ sku.skuName }}</view>
              <view class="goods-card__spec ellipsis">{{ productSpec(sku) }}</view>
              <view class="goods-card__price">
                <PriceDisplay :visible="sku.wholesalePriceVisible" :price="sku.basePrice" size="lg" />
              </view>
              <view class="goods-card__foot" @tap.stop>
                <Stepper
                  :value="cart.qtyOf(sku.skuId)"
                  :loading="cart.pendingSku === String(sku.skuId)"
                  @change="(next) => handleQtyChange(sku.skuId, next)"
                />
              </view>
            </view>
          </view>
        </view>
      </template>
    </view>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.home-page {
  min-height: 100vh;
  background: $ice-50;
  padding-bottom: 48rpx;
}

.home-top {
  background: $ice-50;
  padding-left: $page-pad;
  padding-right: $page-pad;
}

.home-topbar {
  height: $nav-h;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.home-store {
  display: flex;
  align-items: center;
  min-width: 0;
  flex: 1;
  min-height: $hit-min;
}

.home-store__icon {
  width: 40rpx;
  height: 40rpx;
  border-radius: $r-xs;
  background: $brand-600;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.home-store__icon-text {
  color: $gray-0;
  font-size: $fs-badge;
  font-weight: $fw-semibold;
}

.home-store__name {
  margin-left: 12rpx;
  max-width: 440rpx;
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
}

.home-store__arrow {
  margin-left: 8rpx;
  font-size: 24rpx;
  color: $text-3;
}

.home-cart {
  position: relative;
  width: $hit-min;
  height: $hit-min;
  display: flex;
  align-items: center;
  justify-content: flex-end;
}

.home-cart__icon {
  width: 56rpx;
  height: 56rpx;
  border-radius: $r-full;
  background: $bg-surface;
  border: 2rpx solid $border-subtle;
  display: flex;
  align-items: center;
  justify-content: center;
}

.home-cart__icon-text {
  font-size: $fs-sm;
  color: $brand-700;
  font-weight: $fw-semibold;
}

.home-cart__badge {
  position: absolute;
  top: 8rpx;
  right: 0;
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

.home-search {
  display: flex;
  align-items: center;
  gap: 12rpx;
  padding-bottom: 16rpx;
}

.home-search__box {
  flex: 1;
  height: 72rpx;
  border-radius: $r-full;
  background: $gray-50;
  display: flex;
  align-items: center;
  padding: 0 24rpx;
}

.home-search__icon {
  font-size: 32rpx;
  color: $text-4;
  margin-right: 8rpx;
}

.home-search__input {
  flex: 1;
  height: 72rpx;
  font-size: $fs-base;
  color: $text-1;
}

.home-search__placeholder {
  color: $text-disabled;
  font-size: 26rpx;
}

.home-search__btn {
  min-width: 88rpx;
  min-height: $hit-min;
  display: flex;
  align-items: center;
  justify-content: center;
  margin-right: -16rpx;
}

.home-search__btn-text {
  font-size: $fs-sm;
  color: $brand-600;
  font-weight: $fw-medium;
}

.unverified-bar {
  position: relative;
  margin: 0 0 16rpx;
  min-height: 96rpx;
  padding: 16rpx 24rpx 16rpx 28rpx;
  background: $amber-50;
  border-left: 4rpx solid $amber-500;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.unverified-bar__content {
  flex: 1;
  min-width: 0;
}

.unverified-bar__title {
  font-size: 26rpx;
  font-weight: $fw-semibold;
  color: $amber-700;
}

.unverified-bar__sub {
  margin-top: 4rpx;
  font-size: $fs-aux;
  color: $text-3;
}

.unverified-bar__cta {
  min-height: $hit-min;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0 4rpx;
}

.unverified-bar__cta text {
  display: inline-flex;
  align-items: center;
  height: 56rpx;
  padding: 0 20rpx;
  border-radius: 28rpx;
  background: $amber-500;
  color: $gray-0;
  font-size: $fs-sm;
  font-weight: $fw-semibold;
}

.home-body {
  padding: 0 $page-pad;
}

.home-empty-store {
  padding: 24rpx $page-pad;
}

.home-empty-store__card {
  text-align: center;
  padding: 40rpx 24rpx;
}

.home-empty-store__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 12rpx;
}

.home-empty-store__btn {
  margin-top: 24rpx;
}

.home-skeleton {
  padding-top: 16rpx;
}

.home-skeleton__block {
  height: 160rpx;
  margin-bottom: 20rpx;
}

.home-skeleton__grid {
  display: flex;
  flex-wrap: wrap;
  gap: 16rpx;
}

.home-skeleton__card {
  width: $goods-col-w;
  height: 480rpx;
}

.home-section {
  margin-bottom: 24rpx;
}

.home-refresh {
  min-height: $hit-min;
  display: flex;
  align-items: center;
  padding: 0 8rpx;
}

.home-refresh__text {
  font-size: $fs-sm;
  color: $brand-600;
}

.home-retry {
  margin-top: 24rpx;
  padding: 0 32rpx;
}

.fav-scroll {
  width: 100%;
  white-space: nowrap;
}

.fav-list {
  display: flex;
  gap: 16rpx;
  padding-bottom: 8rpx;
}

.fav-card {
  flex-shrink: 0;
  width: 248rpx;
  padding: 8rpx;
  border-radius: $r-md;
  background: $bg-surface;
  box-shadow: $shadow-sm;
  scroll-snap-align: start;
}

.fav-card__image {
  width: 232rpx;
  height: 180rpx;
  border-radius: $r-sm;
  overflow: hidden;
  background: $gray-50;
}

.fav-card__img {
  width: 100%;
  height: 100%;
}

.fav-card__placeholder {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: $gray-100;
}

.fav-card__placeholder-text {
  font-size: $fs-aux;
  color: $text-4;
}

.fav-card__name {
  margin-top: 8rpx;
  font-size: 26rpx;
  font-weight: $fw-medium;
  color: $text-1;
}

.fav-card__spec {
  font-size: $fs-aux;
  color: $text-4;
}

.fav-card__price {
  margin-top: 4rpx;
}

.fav-card__stepper {
  margin-top: 4rpx;
  margin-left: -8rpx;
  margin-right: -8rpx;
}

.goods-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 16rpx;
}

.goods-card {
  width: $goods-col-w;
  padding: 16rpx;
  background: $bg-surface;
  border-radius: $r-lg;
  box-shadow: $shadow-sm;
}

.goods-card__image-wrap {
  width: 100%;
  height: 311rpx;
  border-radius: $r-md;
  overflow: hidden;
  background: $gray-50;
}

.goods-card__image {
  width: 100%;
  height: 100%;
}

.goods-card__placeholder {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: $gray-100;
}

.goods-card__placeholder-text {
  font-size: $fs-sm;
  color: $text-4;
}

.goods-card__name {
  margin-top: 12rpx;
  min-height: 80rpx;
  font-size: $fs-base;
  font-weight: $fw-medium;
  color: $text-1;
  line-height: 40rpx;
}

.goods-card__spec {
  margin-top: 4rpx;
  font-size: $fs-aux;
  color: $text-4;
}

.goods-card__price {
  margin-top: 8rpx;
  min-height: 56rpx;
}

.goods-card__foot {
  margin-top: 8rpx;
  display: flex;
  justify-content: flex-end;
}
</style>
