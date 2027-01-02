<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad, onPageScroll, onShow } from '@dcloudio/uni-app'
import { addFavorite, deleteFavorite, getStoreProductDetail, listFavorites, quoteProducts } from '@/api/product'
import type { StoreSkuDetailVo, StoreFavoriteVo, QuoteResultVo } from '@/types/product'
import { useAuthStore } from '@/stores/auth'
import { useCartStore } from '@/stores/cart'
import { ERROR_CODE, GIFT_RULE_TYPE, PRICE_TYPE } from '@/constants/enums'
import { ApiError } from '@/utils/request'
import { compareMoney, subtractMoney } from '@/utils/money'
import { isNumericId } from '@/types/api'
import PageHeader from '@/components/PageHeader.vue'
import PriceDisplay from '@/components/PriceDisplay.vue'
import Stepper from '@/components/Stepper.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const cart = useCartStore()

const skuId = ref('')
const loading = ref(true)
const detail = ref<StoreSkuDetailVo | null>(null)
const errorCode = ref('')
const errorMessage = ref('')
const scrolled = ref(false)
const galleryIndex = ref(0)
const activeTab = ref<'detail' | 'spec' | 'after'>('detail')

const qty = ref(0)
const quote = ref<QuoteResultVo | null>(null)
const quoteQty = ref(0)
const quoteLoading = ref(false)
const quoteError = ref('')

const favoriteId = ref('')
const favoriteBusy = ref(false)

let quoteSeq = 0
let initialized = false

const restricted = computed(() => errorCode.value === ERROR_CODE.PRODUCT_AREA_NOT_ALLOWED)
const priceVisible = computed(() => Boolean(detail.value?.wholesalePriceVisible && auth.wholesalePriceVisible))

const images = computed<string[]>(() => {
  const image = detail.value?.mainImage
  if (image && (/^https?:\/\//i.test(image) || /^data:image\//i.test(image))) {
    return [image]
  }
  return []
})

const subtitle = computed(() => {
  const d = detail.value
  if (!d) {
    return ''
  }
  const parts = ['整箱']
  if (d.boxQty) parts.push(`${d.boxQty} ${d.unit || '瓶'}/箱`)
  if (d.spec) parts.push(`规格 ${d.spec}`)
  return parts.join(' · ')
})

const quoteItem = computed(() => {
  if (!quote.value) {
    return null
  }
  return quote.value.items.find((item) => String(item.skuId) === String(skuId.value)) ?? null
})

const currentPrice = computed<string | null>(() => {
  return quoteItem.value?.unitPrice ?? detail.value?.storeSpecificPrice ?? detail.value?.basePrice ?? null
})

const strikePrice = computed<string | null>(() => {
  if (!priceVisible.value || !currentPrice.value || !detail.value?.basePrice) {
    return null
  }
  const cmp = compareMoney(detail.value.basePrice, currentPrice.value)
  if (cmp === null || cmp <= 0) {
    return null
  }
  return detail.value.basePrice
})

const saveAmount = computed<string>(() => {
  if (!strikePrice.value || !currentPrice.value) {
    return ''
  }
  const diff = subtractMoney(strikePrice.value, currentPrice.value)
  const cmp = compareMoney(diff, '0.00')
  return cmp !== null && cmp > 0 ? diff : ''
})

interface PriceCell {
  key: string
  label: string
  price: string | null
  note: string
  active: boolean
}

const PRICE_TYPE_LABELS: Record<string, string> = {
  [PRICE_TYPE.STORE_SPECIFIC]: '单店专属价',
  [PRICE_TYPE.TIER_REGION]: '等级/区域价',
  [PRICE_TYPE.LADDER]: '整箱阶梯价',
  [PRICE_TYPE.BASE]: '整箱基础价'
}

const priceCells = computed<PriceCell[]>(() => {
  const d = detail.value
  if (!d) {
    return []
  }
  if (!priceVisible.value) {
    return [{ key: 'hidden', label: '价格说明', price: null, note: '认证后可见', active: true }]
  }
  const cells: PriceCell[] = []
  const currentType = quoteItem.value?.priceType
  const activePrice = quoteItem.value?.unitPrice
  if (currentType) {
    cells.push({
      key: 'current',
      label: PRICE_TYPE_LABELS[currentType] ?? currentType,
      price: activePrice ?? null,
      note: '当前生效',
      active: true
    })
  } else if (d.storeSpecificPrice) {
    cells.push({
      key: 'store-specific',
      label: '单店专属价',
      price: d.storeSpecificPrice,
      note: '门店专属',
      active: true
    })
  }
  if (d.storeSpecificPrice && !cells.some((cell) => cell.label === '单店专属价' && cell.price === d.storeSpecificPrice)) {
    cells.push({
      key: 'store',
      label: '单店专属价',
      price: d.storeSpecificPrice,
      note: '门店专属',
      active: false
    })
  }
  const ladderList = d.ladderPrices ?? []
  ladderList.forEach((ladder, index) => {
    if (cells.some((cell) => cell.label === '整箱阶梯价' && cell.price === ladder.price)) {
      return
    }
    cells.push({
      key: `ladder-${index}`,
      label: '整箱阶梯价',
      price: ladder.price,
      note: ladder.maxQty ? `${ladder.minQty}~${ladder.maxQty} 箱` : `${ladder.minQty} 箱起`,
      active: false
    })
  })
  if (d.basePrice && !cells.some((cell) => cell.label === '整箱基础价' && cell.price === d.basePrice)) {
    cells.push({
      key: 'base',
      label: '整箱基础价',
      price: d.basePrice,
      note: '基础价',
      active: false
    })
  }
  return cells
})

const gifts = computed(() => quote.value?.gifts ?? [])
const hasGift = computed(() => gifts.value.length > 0)

const giftText = computed(() => {
  if (gifts.value.length === 0) {
    return ''
  }
  const gift = gifts.value[0]
  if (gift.ruleType === GIFT_RULE_TYPE.BUY_X_GIFT_Y) {
    return `买 ${gift.triggerThreshold} 箱送 ${gift.giftQty} 箱 ${gift.giftSkuName}`
  }
  return `满 ¥${gift.triggerThreshold} 送 ${gift.giftQty} 件 ${gift.giftSkuName}`
})

const moq = computed(() => detail.value?.moq ?? 1)

const selectedTotal = computed<string>(() => {
  if (qty.value <= 0) {
    return '0.00'
  }
  if (quoteQty.value !== qty.value || !quoteItem.value) {
    return '—'
  }
  return quoteItem.value.lineAmount
})

const storeRegionText = computed(() => {
  const store = auth.currentStore
  if (!store) {
    return ''
  }
  const parts: string[] = []
  if (store.provinceName) parts.push(store.provinceName)
  if (store.cityName) parts.push(store.cityName)
  return parts.join(' ')
})

async function loadFavorite(): Promise<void> {
  try {
    const list = await listFavorites(true)
    const matched = list.find((item: StoreFavoriteVo) => String(item.skuId) === String(skuId.value))
    favoriteId.value = matched ? String(matched.favoriteId) : ''
  } catch {
    favoriteId.value = ''
  }
}

async function fetchQuote(): Promise<void> {
  quoteError.value = ''
  const d = detail.value
  if (!d) {
    return
  }
  if (!priceVisible.value) {
    quote.value = null
    quoteQty.value = 0
    return
  }
  const requestQty = qty.value > 0 ? qty.value : Math.max(1, d.moq ?? 1)
  const seq = ++quoteSeq
  quoteLoading.value = true
  try {
    const res = await quoteProducts({ items: [{ skuId: skuId.value, qty: requestQty }] }, true)
    if (seq !== quoteSeq) {
      return
    }
    quote.value = res
    quoteQty.value = requestQty
  } catch (err) {
    if (seq !== quoteSeq) {
      return
    }
    quote.value = null
    quoteQty.value = 0
    quoteError.value = err instanceof Error ? err.message : '报价计算失败'
  } finally {
    if (seq === quoteSeq) {
      quoteLoading.value = false
    }
  }
}

async function loadDetail(): Promise<void> {
  loading.value = true
  errorCode.value = ''
  errorMessage.value = ''
  try {
    await auth.ensureReady()
    await cart.fetchCart(true)
    if (!auth.storeContext) {
      errorCode.value = 'NO_STORE'
      errorMessage.value = '当前账号尚未关联门店，请先提交门店入驻资料'
      return
    }
    const data = await getStoreProductDetail(skuId.value)
    detail.value = data
    qty.value = cart.qtyOf(skuId.value)
    await Promise.all([loadFavorite(), fetchQuote()])
  } catch (err) {
    detail.value = null
    const apiErr = err as ApiError
    errorCode.value = apiErr.code ?? 'LOAD_ERROR'
    errorMessage.value = err instanceof Error ? err.message : '商品详情加载失败'
  } finally {
    loading.value = false
  }
}

onLoad((options) => {
  const raw = options?.skuId ? decodeURIComponent(options.skuId) : ''
  skuId.value = raw
  if (!raw || !isNumericId(raw)) {
    loading.value = false
    errorCode.value = 'INVALID'
    errorMessage.value = '商品参数不合法'
  }
})

async function refreshOnReturn(): Promise<void> {
  await cart.fetchCart(true)
  qty.value = cart.qtyOf(skuId.value)
  await Promise.all([loadFavorite(), fetchQuote()])
}

onShow(() => {
  if (!skuId.value || !isNumericId(skuId.value)) {
    return
  }
  if (!initialized) {
    initialized = true
    void loadDetail()
    return
  }
  if (detail.value) {
    void refreshOnReturn()
  }
})

onPageScroll((e) => {
  scrolled.value = (e.scrollTop ?? 0) > 30
})

async function handleQtyChange(next: number): Promise<void> {
  if (restricted.value || !detail.value) {
    return
  }
  if (cart.pendingSku === String(skuId.value)) {
    return
  }
  const current = cart.qtyOf(skuId.value)
  let ok = false
  if (next <= 0) {
    ok = await cart.updateItem(skuId.value, 0)
  } else if (current <= 0) {
    ok = await cart.addItem(skuId.value, next)
  } else {
    ok = await cart.updateItem(skuId.value, next)
  }
  if (!ok) {
    return
  }
  qty.value = cart.qtyOf(skuId.value)
  await fetchQuote()
}

async function toggleFavorite(): Promise<void> {
  if (favoriteBusy.value) {
    return
  }
  favoriteBusy.value = true
  try {
    if (favoriteId.value) {
      await deleteFavorite(favoriteId.value)
      favoriteId.value = ''
      uni.showToast({ title: '已取消收藏', icon: 'none' })
    } else {
      const created = await addFavorite(skuId.value)
      favoriteId.value = String(created.favoriteId)
      uni.showToast({ title: '已加入常购清单', icon: 'none' })
    }
  } catch {
    // 请求层已提示
  } finally {
    favoriteBusy.value = false
  }
}

function handleGoConfirm(): void {
  if (!detail.value || restricted.value) {
    return
  }
  if (!auth.wholesalePriceVisible) {
    uni.showToast({ title: '门店未认证，请先提交认证资料', icon: 'none' })
    return
  }
  if (qty.value <= 0) {
    uni.showToast({ title: '请选择箱数', icon: 'none' })
    return
  }
  if (qty.value < moq.value) {
    uni.showToast({ title: `该商品 ${moq.value} 箱起订`, icon: 'none' })
    return
  }
  if (quoteLoading.value) {
    uni.showToast({ title: '价格计算中，请稍候', icon: 'none' })
    return
  }
  if (quoteError.value) {
    uni.showToast({ title: quoteError.value, icon: 'none' })
    return
  }
  uni.navigateTo({ url: '/pages/order/confirm' })
}

function notifyRestock(): void {
  uni.showToast({ title: '到货通知功能待后端接口接入', icon: 'none' })
}

function goCart(): void {
  uni.navigateTo({ url: '/pages/cart/index' })
}

function goRegister(): void {
  uni.navigateTo({ url: '/subpkg-store/register' })
}

function goHome(): void {
  uni.switchTab({ url: '/pages/index/index' })
}

function handlePrivacyAccepted(): void {
  if (skuId.value && isNumericId(skuId.value)) {
    void loadDetail()
  }
}

function onSwiperChange(event: { detail: { current: number } }): void {
  galleryIndex.value = event.detail.current
}
</script>

<template>
  <view class="page detail-page" :class="{ 'page--has-bottom-bar': !restricted }">
    <PageHeader title="商品详情" :transparent="!scrolled">
      <template #right>
        <view class="detail-nav-cart" @tap="goCart">
          <text class="detail-nav-cart__text">购物车</text>
          <text v-if="cart.totalQty > 0" class="detail-nav-cart__badge num">{{ cart.totalQty > 99 ? '99+' : cart.totalQty }}</text>
        </view>
      </template>
    </PageHeader>

    <view v-if="loading" class="detail-loading">
      <view class="skeleton detail-loading__gallery" />
      <view class="detail-loading__body">
        <view class="skeleton detail-loading__line detail-loading__line--lg" />
        <view class="skeleton detail-loading__line" />
        <view class="skeleton detail-loading__price" />
      </view>
    </view>

    <view v-else-if="restricted" class="detail-state">
      <view class="card detail-restricted-card">
        <view class="detail-restricted-card__badge badge-scrap">本区域限售</view>
        <view class="detail-restricted-card__title">该商品在您所在区域禁售</view>
        <view class="detail-restricted-card__desc">
          {{ storeRegionText || '当前门店区域' }} · 可联系业务员咨询可售替代商品或调整门店收货区域。
        </view>
      </view>
      <view v-if="auth.wholesalePriceVisible" class="card detail-info-card">
        <view class="detail-info-card__title">{{ detail?.skuName || '整箱商品' }}</view>
        <view class="muted">区域限售商品不展示批发价与加购入口</view>
      </view>
    </view>

    <view v-else-if="errorCode" class="detail-state">
      <view class="empty-state">
        <view class="empty-state__icon">!</view>
        <view class="muted">{{ errorMessage || '商品详情加载失败' }}</view>
        <view class="detail-state__actions">
          <view v-if="errorCode === 'NO_STORE'" class="btn-primary detail-state__btn" @tap="goRegister">
            <text>申请门店入驻</text>
          </view>
          <view v-else class="btn-ghost detail-state__btn" @tap="goHome">
            <text>返回首页</text>
          </view>
        </view>
      </view>
    </view>

    <template v-else-if="detail">
      <view class="detail-gallery-wrap">
        <swiper v-if="images.length > 0" class="detail-gallery" :current="galleryIndex" @change="onSwiperChange">
          <swiper-item v-for="(image, index) in images" :key="index">
            <view class="detail-gallery__slide">
              <image class="detail-gallery__image" :src="image" mode="aspectFill" />
              <view v-if="index === 0 && hasGift" class="detail-gallery__badge badge-gift">满赠</view>
            </view>
          </swiper-item>
        </swiper>
        <view v-else class="detail-gallery detail-gallery__placeholder">
          <text class="detail-gallery__placeholder-text">暂无商品图片</text>
          <view v-if="hasGift" class="detail-gallery__badge badge-gift">满赠</view>
        </view>
        <view v-if="images.length > 0" class="detail-gallery__dots">
          <view
            v-for="(_, index) in images"
            :key="index"
            class="detail-gallery__dot"
            :class="{ 'is-active': index === galleryIndex }"
          />
        </view>
      </view>

      <view class="detail-body">
        <view class="card detail-info-card">
          <view class="detail-title">{{ detail.skuName }}</view>
          <view class="detail-subtitle">{{ subtitle }}</view>
          <view v-if="detail.flavor || detail.brand" class="detail-subtitle detail-subtitle--sub">
            {{ [detail.brand, detail.flavor].filter(Boolean).join(' · ') }}
          </view>

          <view class="detail-price-row">
            <PriceDisplay :visible="priceVisible" :price="currentPrice" size="lg" suffix="/箱" />
            <view v-if="priceVisible && strikePrice" class="detail-price-row__extra">
              <text class="detail-price-row__strike num">¥{{ strikePrice }}</text>
              <text v-if="saveAmount" class="detail-price-row__save">省 ¥{{ saveAmount }}</text>
            </view>
          </view>
          <view v-if="quoteError" class="detail-quote-hint">{{ quoteError }}</view>
          <view v-else-if="quoteLoading" class="detail-quote-hint">正在按当前门店重算价格…</view>

          <view class="detail-fav-row">
            <view class="detail-fav-btn" :class="{ 'is-active': Boolean(favoriteId) }" @tap="toggleFavorite">
              <text class="detail-fav-btn__icon">{{ favoriteId ? '★' : '☆' }}</text>
              <text>{{ favoriteId ? '已收藏常购' : '收藏常购' }}</text>
            </view>
            <text v-if="detail.moq" class="detail-moq-hint">{{ detail.moq }} 箱起订</text>
          </view>
        </view>

        <view class="card detail-price-card">
          <view class="detail-price-card__head">
            <text class="detail-price-card__title">价格说明</text>
            <text v-if="!priceVisible" class="detail-price-card__hint">完成门店认证后显示 4 级专属价</text>
          </view>
          <scroll-view scroll-x class="price-strip" :show-scrollbar="false">
            <view class="price-strip__inner">
              <view
                v-for="cell in priceCells"
                :key="cell.key"
                class="price-cell"
                :class="{ 'is-active': cell.active }"
              >
                <view class="price-cell__label">{{ cell.label }}</view>
                <view v-if="cell.price !== null" class="price-cell__price num">¥{{ cell.price }}</view>
                <view v-else class="price-cell__price price-cell__price--placeholder num">??.? </view>
                <view class="price-cell__note">{{ cell.note }}</view>
                <view v-if="cell.active" class="price-cell__check">✓</view>
              </view>
            </view>
          </scroll-view>
        </view>

        <view v-if="hasGift" class="detail-gift-bar">
          <view class="detail-gift-bar__badge badge-gift">满赠</view>
          <text class="detail-gift-bar__text ellipsis">{{ giftText }}</text>
          <text class="detail-gift-bar__extra">结算自动生效</text>
        </view>

        <view class="detail-region-card">
          <view class="detail-region-card__left">
            <view class="detail-region-card__icon">
              <text class="detail-region-card__icon-text">位</text>
            </view>
            <view class="detail-region-card__info">
              <view class="detail-region-card__store ellipsis">
                {{ auth.currentStore?.storeName || '当前门店' }} · {{ storeRegionText || '门店区域' }}
              </view>
              <view class="detail-region-card__sub">当前门店可售 · 仓库按门店区域自动匹配</view>
            </view>
          </view>
          <view class="badge-done">可售</view>
        </view>

        <view class="card detail-tabs-card">
          <view class="detail-tabs">
            <view
              class="detail-tabs__item"
              :class="{ 'is-active': activeTab === 'detail' }"
              @tap="activeTab = 'detail'"
            >
              <text>图文详情</text>
            </view>
            <view
              class="detail-tabs__item"
              :class="{ 'is-active': activeTab === 'spec' }"
              @tap="activeTab = 'spec'"
            >
              <text>规格参数</text>
            </view>
            <view
              class="detail-tabs__item"
              :class="{ 'is-active': activeTab === 'after' }"
              @tap="activeTab = 'after'"
            >
              <text>售后说明</text>
            </view>
          </view>

          <view v-if="activeTab === 'detail'" class="detail-tab-content">
            <view v-if="detail.description" class="detail-desc">{{ detail.description }}</view>
            <view v-else class="muted">暂无图文详情</view>
          </view>

          <view v-else-if="activeTab === 'spec'" class="detail-tab-content">
            <view class="spec-row"><text class="spec-row__label">商品名称</text><text class="spec-row__value">{{ detail.spuName }} · {{ detail.skuName }}</text></view>
            <view class="spec-row"><text class="spec-row__label">SKU 编码</text><text class="spec-row__value num">{{ detail.skuCode }}</text></view>
            <view class="spec-row"><text class="spec-row__label">品牌</text><text class="spec-row__value">{{ detail.brand || '—' }}</text></view>
            <view class="spec-row"><text class="spec-row__label">口味</text><text class="spec-row__value">{{ detail.flavor || '—' }}</text></view>
            <view class="spec-row"><text class="spec-row__label">规格</text><text class="spec-row__value">{{ detail.spec || '—' }}</text></view>
            <view class="spec-row"><text class="spec-row__label">装箱数</text><text class="spec-row__value num">{{ detail.boxQty ?? '—' }} {{ detail.unit || '瓶' }}/箱</text></view>
            <view class="spec-row"><text class="spec-row__label">起订量</text><text class="spec-row__value num">{{ detail.moq ?? 1 }} 箱</text></view>
            <view class="spec-row"><text class="spec-row__label">混批组</text><text class="spec-row__value">{{ detail.mixGroup || '—' }}</text></view>
            <view class="spec-row"><text class="spec-row__label">计量单位</text><text class="spec-row__value">{{ detail.unit || '箱' }}</text></view>
          </view>

          <view v-else class="detail-tab-content">
            <view class="detail-desc">
              本平台按整箱销售饮料商品。如遇外包装破损、漏液或整箱退货需求，请在订单售后入口按平台规则提交凭证并等待审核；涉及买赠活动的赠品按买赠规则退回或折价扣减。
            </view>
          </view>
        </view>
      </view>
    </template>

    <view v-if="restricted" class="bottom-bar detail-bottom">
      <view class="btn-ghost detail-bottom__restock" @tap="notifyRestock">
        <text>到货通知我</text>
      </view>
    </view>

    <view v-else-if="detail && !errorCode" class="bottom-bar detail-bottom">
      <Stepper
        :value="qty"
        :loading="cart.pendingSku === String(skuId)"
        @change="handleQtyChange"
      />
      <view class="detail-bottom__summary">
        <view class="detail-bottom__selected">已选 {{ qty }} 箱</view>
        <view class="detail-bottom__total num">
          {{ selectedTotal === '—' ? '—' : `¥${selectedTotal}` }}
        </view>
      </view>
      <view
        class="btn-primary detail-bottom__submit"
        :class="{ 'is-disabled': qty <= 0 || !auth.wholesalePriceVisible || Boolean(quoteError) }"
        @tap="handleGoConfirm"
      >
        <text>{{ qty <= 0 ? '请选择箱数' : '去结算' }}</text>
      </view>
    </view>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.detail-page {
  background: $bg-page;
  min-height: 100vh;
}

.detail-nav-cart {
  position: relative;
  min-height: $hit-min;
  display: flex;
  align-items: center;
  padding-left: 16rpx;
}

.detail-nav-cart__text {
  font-size: $fs-sm;
  color: $brand-600;
  font-weight: $fw-medium;
}

.detail-nav-cart__badge {
  margin-left: 4rpx;
  min-width: 30rpx;
  height: 30rpx;
  padding: 0 8rpx;
  border-radius: $r-full;
  background: $danger-500;
  color: $gray-0;
  font-size: 20rpx;
  line-height: 30rpx;
  text-align: center;
}

.detail-loading__gallery {
  width: 750rpx;
  height: 750rpx;
  border-radius: 0;
}

.detail-loading__body {
  padding: 24rpx;
}

.detail-loading__line {
  height: 40rpx;
  margin-bottom: 16rpx;
}

.detail-loading__line--lg {
  height: 56rpx;
  width: 80%;
}

.detail-loading__price {
  height: 72rpx;
  width: 40%;
  margin-top: 24rpx;
}

.detail-state {
  padding: 24rpx $page-pad;
}

.detail-state__actions {
  display: flex;
  gap: 16rpx;
  margin-top: 24rpx;
}

.detail-state__btn {
  padding: 0 32rpx;
}

.detail-restricted-card {
  text-align: center;
  padding: 40rpx 24rpx;
  margin-bottom: 16rpx;
}

.detail-restricted-card__badge {
  margin: 0 auto 16rpx;
}

.detail-restricted-card__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
}

.detail-restricted-card__desc {
  margin-top: 12rpx;
  font-size: $fs-sm;
  line-height: 1.7;
  color: $danger-700;
}

.detail-info-card__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
}

.detail-gallery-wrap {
  position: relative;
  width: 750rpx;
  height: 750rpx;
  background: $gray-50;
}

.detail-gallery {
  width: 750rpx;
  height: 750rpx;
}

.detail-gallery__slide {
  position: relative;
  width: 100%;
  height: 100%;
}

.detail-gallery__image {
  width: 100%;
  height: 100%;
}

.detail-gallery__placeholder {
  display: flex;
  align-items: center;
  justify-content: center;
  position: relative;
  background: $gray-100;
}

.detail-gallery__placeholder-text {
  font-size: $fs-base;
  color: $text-4;
}

.detail-gallery__badge {
  position: absolute;
  top: 24rpx;
  left: 24rpx;
}

.detail-gallery__dots {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 24rpx;
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 10rpx;
}

.detail-gallery__dot {
  width: 12rpx;
  height: 12rpx;
  border-radius: $r-full;
  background: rgba($gray-0, 0.65);
}

.detail-gallery__dot.is-active {
  width: 32rpx;
  height: 12rpx;
  border-radius: 8rpx;
  background: $brand-600;
}

.detail-body {
  padding: 20rpx $page-pad 0;
}

.detail-info-card {
  margin-bottom: 16rpx;
}

.detail-title {
  font-size: $fs-card-title;
  font-weight: $fw-semibold;
  color: $text-1;
  line-height: 52rpx;
}

.detail-subtitle {
  margin-top: 8rpx;
  font-size: $fs-sm;
  color: $text-4;
}

.detail-subtitle--sub {
  margin-top: 4rpx;
  font-size: $fs-aux;
}

.detail-price-row {
  margin-top: 16rpx;
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 16rpx;
}

.detail-price-row__extra {
  display: flex;
  align-items: baseline;
  gap: 12rpx;
}

.detail-price-row__strike {
  font-size: $fs-sm;
  color: $text-disabled;
  text-decoration: line-through;
}

.detail-price-row__save {
  font-size: $fs-sm;
  color: $promo-500;
}

.detail-quote-hint {
  margin-top: 8rpx;
  font-size: $fs-sm;
  color: $warning-500;
}

.detail-fav-row {
  margin-top: 12rpx;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.detail-fav-btn {
  min-height: $hit-min;
  padding: 0 24rpx;
  border-radius: $r-full;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  display: inline-flex;
  align-items: center;
  gap: 8rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.detail-fav-btn.is-active {
  background: $amber-50;
  border-color: $amber-200;
  color: $amber-700;
}

.detail-fav-btn__icon {
  font-size: 28rpx;
}

.detail-moq-hint {
  font-size: $fs-sm;
  color: $text-4;
}

.detail-price-card {
  margin-bottom: 16rpx;
}

.detail-price-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8rpx;
  margin-bottom: 12rpx;
}

.detail-price-card__title {
  font-size: 26rpx;
  font-weight: $fw-semibold;
  color: $text-1;
}

.detail-price-card__hint {
  font-size: $fs-aux;
  color: $text-4;
}

.price-strip {
  width: 100%;
  white-space: nowrap;
}

.price-strip__inner {
  display: flex;
  gap: 12rpx;
  padding-bottom: 4rpx;
}

.price-cell {
  position: relative;
  flex-shrink: 0;
  width: 240rpx;
  height: 132rpx;
  padding: 14rpx 16rpx;
  border-radius: $r-md;
  border: 2rpx solid $border-subtle;
  background: $bg-surface;
  box-sizing: border-box;
}

.price-cell.is-active {
  border-color: $brand-600;
  background: $brand-50;
}

.price-cell__label {
  font-size: 22rpx;
  color: $text-4;
}

.price-cell__price {
  margin-top: 4rpx;
  font-size: 36rpx;
  font-weight: $fw-semibold;
  color: $gray-900;
}

.price-cell__price--placeholder {
  color: $text-disabled;
}

.price-cell__note {
  margin-top: 2rpx;
  font-size: 20rpx;
  color: $text-4;
}

.price-cell__check {
  position: absolute;
  top: 4rpx;
  right: 10rpx;
  width: 28rpx;
  height: 28rpx;
  border-radius: $r-full;
  background: $brand-600;
  color: $gray-0;
  font-size: 20rpx;
  line-height: 28rpx;
  text-align: center;
}

.detail-gift-bar {
  display: flex;
  align-items: center;
  gap: 12rpx;
  min-height: 88rpx;
  padding: 0 20rpx;
  margin-bottom: 16rpx;
  border-radius: $r-md;
  background: $promo-50;
  border-left: 4rpx solid $promo-500;
}

.detail-gift-bar__text {
  flex: 1;
  min-width: 0;
  font-size: 26rpx;
  color: $text-2;
}

.detail-gift-bar__extra {
  flex-shrink: 0;
  font-size: $fs-sm;
  color: $promo-600;
}

.detail-region-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16rpx;
  min-height: 112rpx;
  padding: 16rpx 20rpx;
  margin-bottom: 16rpx;
  border-radius: $r-md;
  background: $gray-50;
}

.detail-region-card__left {
  display: flex;
  align-items: center;
  gap: 12rpx;
  min-width: 0;
  flex: 1;
}

.detail-region-card__icon {
  width: 44rpx;
  height: 44rpx;
  border-radius: $r-full;
  background: $brand-50;
  border: 2rpx solid $brand-200;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.detail-region-card__icon-text {
  font-size: $fs-aux;
  color: $brand-600;
  font-weight: $fw-semibold;
}

.detail-region-card__info {
  min-width: 0;
  flex: 1;
}

.detail-region-card__store {
  font-size: $fs-base;
  font-weight: $fw-medium;
  color: $text-1;
}

.detail-region-card__sub {
  margin-top: 4rpx;
  font-size: $fs-aux;
  color: $text-4;
}

.detail-tabs-card {
  margin-bottom: 16rpx;
  padding-top: 0;
}

.detail-tabs {
  display: flex;
  border-bottom: 2rpx solid $border-subtle;
}

.detail-tabs__item {
  flex: 1;
  height: 88rpx;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: $fs-base;
  color: $text-3;
  position: relative;
}

.detail-tabs__item.is-active {
  color: $brand-600;
  font-weight: $fw-semibold;
}

.detail-tabs__item.is-active::after {
  content: '';
  position: absolute;
  left: 50%;
  bottom: 0;
  width: 64rpx;
  height: 4rpx;
  margin-left: -32rpx;
  border-radius: 4rpx;
  background: $brand-600;
}

.detail-tab-content {
  padding-top: 20rpx;
}

.detail-desc {
  font-size: $fs-base;
  line-height: 1.7;
  color: $text-3;
  white-space: pre-wrap;
}

.spec-row {
  display: flex;
  align-items: flex-start;
  min-height: 64rpx;
  padding: 8rpx 0;
  border-bottom: 2rpx solid $border-subtle;
  font-size: $fs-sm;
}

.spec-row:last-child {
  border-bottom: 0;
}

.spec-row__label {
  width: 160rpx;
  flex-shrink: 0;
  color: $text-4;
}

.spec-row__value {
  flex: 1;
  color: $text-1;
  word-break: break-all;
}

.detail-bottom {
  display: flex;
  align-items: center;
  gap: 12rpx;
}

.detail-bottom__restock {
  flex: 1;
  height: $hit-min;
}

.detail-bottom__summary {
  flex: 1;
  min-width: 0;
  padding: 0 8rpx;
}

.detail-bottom__selected {
  font-size: $fs-aux;
  color: $text-4;
}

.detail-bottom__total {
  font-size: $fs-qty;
  font-weight: $fw-semibold;
  color: $gray-900;
  line-height: 1.2;
}

.detail-bottom__submit {
  width: 240rpx;
  height: $hit-min;
  flex-shrink: 0;
}
</style>
