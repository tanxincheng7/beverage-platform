<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { quoteProducts } from '@/api/product'
import type { Id } from '@/types/api'
import type { CartItemVo } from '@/types/cart'
import type { QuoteResultVo } from '@/types/product'
import { useAuthStore } from '@/stores/auth'
import { useCartStore } from '@/stores/cart'
import { STORE_AUTH_STATUS } from '@/constants/enums'
import PriceDisplay from '@/components/PriceDisplay.vue'
import Stepper from '@/components/Stepper.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const cart = useCartStore()

const loading = ref(false)
const initialized = ref(false)
const previewLoading = ref(false)
const previewError = ref('')
const quote = ref<QuoteResultVo | null>(null)

const items = computed<CartItemVo[]>(() => cart.items)
const priceVisible = computed(() => Boolean(cart.wholesalePriceVisible && auth.wholesalePriceVisible))
const gifts = computed(() => quote.value?.gifts ?? [])
const hasStore = computed(() => Boolean(auth.storeContext))
const isVerified = computed(() => auth.storeContext?.storeAuthStatus === STORE_AUTH_STATUS.APPROVED)

async function fetchPreview(): Promise<void> {
  previewError.value = ''
  if (items.value.length === 0) {
    quote.value = null
    return
  }
  if (!isVerified.value) {
    quote.value = null
    previewError.value = '门店未认证，暂无法试算价格与赠品'
    return
  }
  previewLoading.value = true
  try {
    const res = await quoteProducts(
      { items: items.value.map((item) => ({ skuId: item.skuId, qty: item.qty })) },
      true
    )
    quote.value = res
  } catch (err) {
    quote.value = null
    previewError.value = err instanceof Error ? err.message : '购物车试算失败'
  } finally {
    previewLoading.value = false
  }
}

async function loadCart(): Promise<void> {
  if (!auth.isLoggedIn && !auth.token) {
    uni.reLaunch({ url: '/pages/login/index' })
    return
  }
  loading.value = true
  try {
    await auth.ensureReady()
    if (!auth.storeContext && !auth.bootstrapped) {
      await auth.bootstrap()
    }
    if (!auth.storeContext) {
      cart.reset()
      return
    }
    await cart.fetchCart()
    initialized.value = true
    await fetchPreview()
  } catch {
    // 请求层已提示
  } finally {
    loading.value = false
  }
}

onShow(() => {
  void loadCart()
})

function handlePrivacyAccepted(): void {
  void loadCart()
}

async function handleQtyChange(row: CartItemVo, next: number): Promise<void> {
  if (cart.pendingSku) {
    return
  }
  const ok = await cart.updateItem(row.skuId, next)
  if (ok) {
    await fetchPreview()
  }
}

async function handleRemove(row: CartItemVo): Promise<void> {
  if (cart.pendingSku) {
    return
  }
  const ok = await cart.removeItem(row.skuId)
  if (ok) {
    await fetchPreview()
  }
}

function handleClear(): void {
  if (items.value.length === 0) {
    return
  }
  uni.showModal({
    title: '清空购物车',
    content: '确认清空当前门店购物车中的全部商品？',
    confirmText: '清空',
    success: (res) => {
      if (!res.confirm) {
        return
      }
      void (async () => {
        const ok = await cart.clearAll()
        if (ok) {
          quote.value = null
          previewError.value = ''
          uni.showToast({ title: '购物车已清空', icon: 'none' })
        }
      })()
    }
  })
}

function handleCheckout(): void {
  if (items.value.length === 0) {
    uni.showToast({ title: '购物车为空', icon: 'none' })
    return
  }
  if (!auth.wholesalePriceVisible) {
    uni.showToast({ title: '门店未认证，请先提交认证资料', icon: 'none' })
    return
  }
  if (previewError.value) {
    uni.showToast({ title: previewError.value, icon: 'none' })
    return
  }
  if (previewLoading.value) {
    uni.showToast({ title: '价格计算中，请稍候', icon: 'none' })
    return
  }
  uni.navigateTo({ url: '/pages/order/confirm' })
}

function goDetail(skuId: Id): void {
  uni.navigateTo({ url: `/pages/product/detail?skuId=${encodeURIComponent(String(skuId))}` })
}

function goHome(): void {
  uni.switchTab({ url: '/pages/index/index' })
}

function goRegister(): void {
  uni.navigateTo({ url: '/subpkg-store/register' })
}
</script>

<template>
  <view class="page cart-page page--has-bottom-bar">
    <view class="cart-top">
      <view class="cart-top__title">
        <text class="strong">{{ auth.currentStore?.storeName || '当前门店' }}</text>
        <text class="muted"> · 共 {{ cart.totalQty }} 箱</text>
      </view>
      <view v-if="items.length > 0" class="cart-top__clear" @tap="handleClear">
        <text>清空</text>
      </view>
    </view>

    <view v-if="hasStore && !isVerified" class="cart-verify-bar" @tap="goRegister">
      <view class="cart-verify-bar__text">
        <view class="strong">门店未认证，暂无法查看批发价与下单</view>
        <view class="muted">上传营业执照并通过审核后解锁真实批发价</view>
      </view>
      <view class="cart-verify-bar__cta">
        <text>申请认证 →</text>
      </view>
    </view>

    <view v-if="loading && !initialized" class="cart-content">
      <view v-for="n in 3" :key="n" class="skeleton cart-skeleton" />
    </view>

    <view v-else-if="!hasStore" class="empty-state">
      <view class="empty-state__icon">门店</view>
      <view class="muted">尚未关联门店，请先提交门店入驻资料</view>
      <view class="btn-primary cart-empty-btn" @tap="goRegister">
        <text>申请门店入驻</text>
      </view>
    </view>

    <view v-else-if="items.length === 0" class="empty-state">
      <view class="empty-state__icon">车</view>
      <view class="muted">购物车还是空的，去挑选整箱饮料吧</view>
      <view class="btn-ghost cart-empty-btn" @tap="goHome">
        <text>去逛逛</text>
      </view>
    </view>

    <view v-else class="cart-content">
      <view v-for="row in items" :key="String(row.skuId)" class="card cart-item">
        <view class="cart-item__top" @tap="goDetail(row.skuId)">
          <view class="cart-item__image">
            <text class="cart-item__image-text">整箱</text>
          </view>
          <view class="cart-item__info">
            <view class="cart-item__name ellipsis-2">{{ row.skuName }}</view>
            <view class="cart-item__spec">
              {{ row.boxQty ? `${row.boxQty} 瓶/箱` : '整箱装' }}
            </view>
            <view class="cart-item__price">
              <PriceDisplay
                :visible="priceVisible"
                :price="row.unitPrice"
                size="md"
                suffix="/箱"
              />
            </view>
          </view>
        </view>
        <view class="cart-item__foot">
          <view class="cart-item__line">
            <text class="muted">小计</text>
            <text v-if="priceVisible && row.lineAmount" class="cart-item__amount num">¥{{ row.lineAmount }}</text>
            <text v-else-if="!priceVisible" class="cart-item__amount cart-item__amount--placeholder num">??.? </text>
            <text v-else class="cart-item__amount num">—</text>
          </view>
          <view class="cart-item__actions">
            <view class="cart-item__delete" @tap="handleRemove(row)">
              <text>删除</text>
            </view>
            <Stepper
              :value="row.qty"
              :loading="cart.pendingSku === String(row.skuId)"
              @change="(next) => handleQtyChange(row, next)"
            />
          </view>
        </view>
      </view>

      <view v-if="previewLoading" class="cart-preview-tip muted">正在校验起订量、混批规则并试算赠品…</view>
      <view v-else-if="previewError" class="cart-preview-error">
        <text>{{ previewError }}</text>
      </view>

      <view v-if="gifts.length > 0" class="card cart-gifts">
        <view class="cart-gifts__head">
          <text class="cart-gifts__badge badge-gift">赠</text>
          <text class="cart-gifts__title">满赠赠品预览</text>
        </view>
        <view v-for="(gift, index) in gifts" :key="index" class="cart-gifts__row">
          <text class="cart-gifts__name ellipsis">{{ gift.giftSkuName }}</text>
          <text class="cart-gifts__qty num">×{{ gift.giftQty }}</text>
          <text class="cart-gifts__price num">¥0.00</text>
        </view>
        <view class="cart-gifts__hint">赠品数量与门槛以结算页后端实时重算为准，随订单锁定库存。</view>
      </view>

      <view class="cart-tip">
        起订量（MOQ）与跨口味混批规则将在结算时由后端校验；如不满足将提示具体原因。
      </view>
    </view>

    <view class="bottom-bar cart-bottom">
      <view class="cart-bottom__summary">
        <text class="cart-bottom__label">合计</text>
        <PriceDisplay
          :visible="priceVisible"
          :price="cart.goodsAmount"
          size="lg"
          suffix=""
        />
      </view>
      <view
        class="btn-primary cart-bottom__submit"
        :class="{ 'is-disabled': items.length === 0 || !isVerified }"
        @tap="handleCheckout"
      >
        <text>去结算</text>
      </view>
    </view>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.cart-page {
  min-height: 100vh;
}

.cart-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16rpx 24rpx 8rpx;
}

.cart-top__title {
  font-size: $fs-base;
  color: $text-1;
  min-width: 0;
}

.cart-top__clear {
  min-height: $hit-min;
  display: flex;
  align-items: center;
  padding: 0 8rpx;
  font-size: $fs-sm;
  color: $danger-700;
}

.cart-verify-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
  padding: 16rpx 24rpx;
  background: $amber-50;
  border-left: 4rpx solid $amber-500;
  margin-bottom: 12rpx;
}

.cart-verify-bar__text {
  flex: 1;
  min-width: 0;
  color: $amber-700;
  font-size: $fs-sm;
}

.cart-verify-bar__cta {
  flex-shrink: 0;
  min-height: $hit-min;
  display: flex;
  align-items: center;
  padding: 0 8rpx;
  color: $amber-700;
  font-size: $fs-sm;
  font-weight: $fw-semibold;
}

.cart-content {
  padding: 8rpx 24rpx 0;
}

.cart-skeleton {
  height: 220rpx;
  margin-bottom: 16rpx;
}

.cart-empty-btn {
  margin-top: 24rpx;
  padding: 0 32rpx;
}

.cart-item {
  margin-bottom: 16rpx;
}

.cart-item__top {
  display: flex;
  gap: 16rpx;
}

.cart-item__image {
  width: 140rpx;
  height: 140rpx;
  border-radius: $r-md;
  background: $gray-100;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.cart-item__image-text {
  font-size: $fs-aux;
  color: $text-4;
}

.cart-item__info {
  flex: 1;
  min-width: 0;
}

.cart-item__name {
  font-size: $fs-list;
  font-weight: $fw-medium;
  color: $text-1;
  line-height: 42rpx;
}

.cart-item__spec {
  margin-top: 4rpx;
  font-size: $fs-aux;
  color: $text-4;
}

.cart-item__price {
  margin-top: 8rpx;
}

.cart-item__foot {
  margin-top: 16rpx;
  padding-top: 12rpx;
  border-top: 2rpx solid $border-subtle;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.cart-item__line {
  display: flex;
  align-items: baseline;
  gap: 8rpx;
}

.cart-item__amount {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $gray-900;
}

.cart-item__amount--placeholder {
  color: $text-disabled;
}

.cart-item__actions {
  display: flex;
  align-items: center;
  gap: 8rpx;
}

.cart-item__delete {
  min-height: $hit-min;
  display: flex;
  align-items: center;
  padding: 0 12rpx;
  font-size: $fs-sm;
  color: $danger-700;
}

.cart-preview-tip {
  padding: 8rpx 4rpx 16rpx;
}

.cart-preview-error {
  margin-bottom: 16rpx;
  padding: 16rpx 20rpx;
  border-radius: $r-md;
  background: $danger-50;
  border: 2rpx solid $danger-200;
  color: $danger-700;
  font-size: $fs-sm;
  line-height: 1.6;
}

.cart-gifts {
  margin-bottom: 16rpx;
  background: $promo-50;
  box-shadow: none;
}

.cart-gifts__head {
  display: flex;
  align-items: center;
  gap: 10rpx;
  margin-bottom: 8rpx;
}

.cart-gifts__title {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
}

.cart-gifts__row {
  display: flex;
  align-items: center;
  gap: 12rpx;
  min-height: 56rpx;
  font-size: $fs-sm;
  color: $text-2;
}

.cart-gifts__name {
  flex: 1;
  min-width: 0;
}

.cart-gifts__qty {
  color: $text-3;
}

.cart-gifts__price {
  width: 88rpx;
  text-align: right;
  color: $text-3;
}

.cart-gifts__hint {
  margin-top: 6rpx;
  font-size: $fs-aux;
  color: $text-3;
  line-height: 1.5;
}

.cart-tip {
  padding: 0 4rpx 16rpx;
  font-size: $fs-aux;
  color: $text-4;
  line-height: 1.6;
}

.cart-bottom {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16rpx;
}

.cart-bottom__summary {
  flex: 1;
  min-width: 0;
  display: flex;
  align-items: baseline;
  gap: 8rpx;
}

.cart-bottom__label {
  font-size: $fs-sm;
  color: $text-4;
}

.cart-bottom__submit {
  width: 280rpx;
  height: $hit-min;
  flex-shrink: 0;
}
</style>
