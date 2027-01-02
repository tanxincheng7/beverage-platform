<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { onShareAppMessage, onShow } from '@dcloudio/uni-app'
import {
  createAssistedOrder,
  listSfaStoreProducts,
  listSfaStores,
  quoteSfaStoreProducts
} from '@/api/sfa'
import type { AssistedOrderVo, SfaStoreVo } from '@/types/sfa'
import type { QuoteResultVo, StoreSkuVo } from '@/types/product'
import type { DeliveryType, PayChannel } from '@/types/order'
import { useAuthStore } from '@/stores/auth'
import { DELIVERY_TYPE, ERROR_CODE, ROLE_CODE, SETTLEMENT_TYPE, STORE_AUTH_STATUS } from '@/constants/enums'
import { availablePayChannels, defaultPayChannel } from '@/utils/platform'
import { statusLabel } from '@/utils/labels'
import { ApiError } from '@/utils/request'
import PriceDisplay from '@/components/PriceDisplay.vue'
import Stepper from '@/components/Stepper.vue'
import StatusBadge from '@/components/StatusBadge.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const isMpWeixinTip =
  '微信小程序内可点击右上角“…”转发分享卡片给门店店主；其他端请复制分享信息发送给门店主账号。'
const isSalesman = computed(() => auth.roles.includes(ROLE_CODE.SALESMAN))

// 名下门店列表
const storeKeyword = ref('')
const storeList = ref<SfaStoreVo[]>([])
const storeTotal = ref(0)
const storePage = ref(1)
const STORE_PAGE_SIZE = 20
const storesLoading = ref(false)
const storesLoadingMore = ref(false)
const storesError = ref('')
const store = ref<SfaStoreVo | null>(null)

// 商品与报价
const productKeyword = ref('')
const products = ref<StoreSkuVo[]>([])
const productsLoading = ref(false)
const productsError = ref('')
const qtyMap = reactive<Record<string, number>>({})
const quote = ref<QuoteResultVo | null>(null)
const quoteLoading = ref(false)
const quoteError = ref('')
let quoteSeq = 0

const DELIVERY_OPTIONS: Array<{ value: DeliveryType; label: string }> = [
  { value: DELIVERY_TYPE.OWN_DELIVERY, label: '自有货车配送' },
  { value: DELIVERY_TYPE.THIRD_PARTY_LOGISTICS, label: '第三方物流' },
  { value: DELIVERY_TYPE.STORE_PICKUP, label: '门店到仓自提' }
]
const deliveryType = ref<DeliveryType>(DELIVERY_TYPE.OWN_DELIVERY)
const settlementType = ref<'CASH' | 'CREDIT'>(SETTLEMENT_TYPE.CREDIT)
const payChannelOptions = computed(() => availablePayChannels())
const payChannel = ref<PayChannel>(defaultPayChannel())

const receiver = reactive({
  receiverName: '',
  receiverPhone: '',
  receiverAddress: '',
  remark: ''
})

const submitting = ref(false)
const submitError = ref('')
const result = ref<AssistedOrderVo | null>(null)

const selectedItems = computed(() =>
  Object.entries(qtyMap)
    .filter(([, qty]) => qty > 0)
    .map(([skuId, qty]) => ({ skuId, qty }))
)

const selectedCount = computed(() => selectedItems.value.reduce((sum, item) => sum + item.qty, 0))

const submitDisabled = computed(
  () =>
    submitting.value ||
    !store.value ||
    selectedItems.value.length === 0 ||
    quoteLoading.value ||
    Boolean(quoteError.value) ||
    !quote.value
)

function isImageUrl(value: string): boolean {
  return /^https?:\/\//i.test(value) || /^data:image\//i.test(value)
}

function productSpec(sku: StoreSkuVo): string {
  const parts: string[] = []
  if (sku.spec) parts.push(sku.spec)
  if (sku.boxQty) parts.push(`${sku.boxQty} 瓶/箱`)
  if (sku.moq && sku.moq > 1) parts.push(`${sku.moq} 箱起订`)
  return parts.length > 0 ? parts.join(' · ') : '整箱装'
}

function qtyOf(skuId: StoreSkuVo['skuId']): number {
  return qtyMap[String(skuId)] ?? 0
}

async function ensureLogin(): Promise<void> {
  try {
    await auth.ensureReady()
    if (!auth.bootstrapped) {
      await auth.bootstrap().catch(() => undefined)
    }
  } catch {
    // 请求层已处理登录失效
  }
}

async function loadStores(reset = true): Promise<void> {
  if (!isSalesman.value) return
  if (reset) {
    if (storesLoading.value) return
    storesLoading.value = true
    storesError.value = ''
  } else {
    if (storesLoadingMore.value || storeList.value.length >= storeTotal.value) return
    storesLoadingMore.value = true
  }
  try {
    const targetPage = reset ? 1 : storePage.value + 1
    const resp = await listSfaStores({
      keyword: storeKeyword.value.trim() || undefined,
      page: targetPage,
      size: STORE_PAGE_SIZE
    })
    if (reset) {
      storeList.value = resp.records
      storePage.value = 1
    } else {
      storeList.value = [...storeList.value, ...resp.records]
      storePage.value = targetPage
    }
    storeTotal.value = resp.total
  } catch (err) {
    const apiErr = err as ApiError
    if (reset) {
      storesError.value = apiErr?.message || '加载名下门店失败'
      storeList.value = []
      storeTotal.value = 0
    } else {
      uni.showToast({ title: apiErr?.message || '加载更多门店失败', icon: 'none' })
    }
  } finally {
    storesLoading.value = false
    storesLoadingMore.value = false
  }
}

async function loadProducts(): Promise<void> {
  if (!store.value) return
  productsLoading.value = true
  productsError.value = ''
  try {
    products.value = await listSfaStoreProducts(store.value.id, {
      keyword: productKeyword.value.trim() || undefined
    })
  } catch (err) {
    const apiErr = err as ApiError
    productsError.value = apiErr?.message || '加载商品失败'
    products.value = []
  } finally {
    productsLoading.value = false
  }
}

async function selectStore(item: SfaStoreVo): Promise<void> {
  store.value = item
  productKeyword.value = ''
  products.value = []
  productsError.value = ''
  quote.value = null
  quoteError.value = ''
  Object.keys(qtyMap).forEach((key) => {
    delete qtyMap[key]
  })
  await loadProducts()
}

async function refreshQuote(): Promise<void> {
  if (!store.value || selectedItems.value.length === 0) {
    quoteSeq += 1
    quote.value = null
    quoteError.value = ''
    quoteLoading.value = false
    return
  }
  const seq = quoteSeq + 1
  quoteSeq = seq
  quoteLoading.value = true
  quoteError.value = ''
  try {
    const resp = await quoteSfaStoreProducts(
      store.value.id,
      { items: selectedItems.value },
      true
    )
    if (seq === quoteSeq) {
      quote.value = resp
    }
  } catch (err) {
    if (seq === quoteSeq) {
      quote.value = null
      quoteError.value = err instanceof Error ? err.message : '报价试算失败'
    }
  } finally {
    if (seq === quoteSeq) {
      quoteLoading.value = false
    }
  }
}

function setQty(sku: StoreSkuVo, next: number): void {
  if (next <= 0) {
    delete qtyMap[String(sku.skuId)]
  } else {
    qtyMap[String(sku.skuId)] = next
  }
  void refreshQuote()
}

function selectPayChannel(channel: PayChannel): void {
  payChannel.value = channel
}

async function initPage(): Promise<void> {
  await ensureLogin()
  if (isSalesman.value) {
    await loadStores(true)
  }
}

onShow(() => {
  void initPage()
})

function handlePrivacyAccepted(): void {
  void initPage()
}

async function handleSubmit(): Promise<void> {
  if (submitting.value) return
  submitError.value = ''
  if (!isSalesman.value) {
    uni.showToast({ title: '仅业务员（SALESMAN）可使用代下单', icon: 'none' })
    return
  }
  if (!store.value) {
    uni.showToast({ title: '请先选择归属门店', icon: 'none' })
    return
  }
  if (selectedItems.value.length === 0) {
    uni.showToast({ title: '请至少选择一件商品并设置箱数', icon: 'none' })
    return
  }
  if (quoteLoading.value) {
    uni.showToast({ title: '报价试算中，请稍候', icon: 'none' })
    return
  }
  if (!quote.value || quoteError.value) {
    uni.showToast({ title: quoteError.value || '请先完成后端报价校验', icon: 'none' })
    return
  }
  if (store.value.authStatus !== STORE_AUTH_STATUS.APPROVED) {
    uni.showToast({ title: '门店未认证，暂不可代下单', icon: 'none' })
    return
  }
  if (settlementType.value === SETTLEMENT_TYPE.CASH) {
    if (!payChannelOptions.value.some((option) => option.value === payChannel.value)) {
      uni.showToast({ title: '当前端不支持所选支付渠道，请重新选择', icon: 'none' })
      return
    }
  }
  submitting.value = true
  try {
    const vo = await createAssistedOrder(
      {
        storeId: store.value.id,
        items: selectedItems.value,
        deliveryType: deliveryType.value,
        settlementType: settlementType.value,
        payChannel: settlementType.value === SETTLEMENT_TYPE.CASH ? payChannel.value : undefined,
        receiverName: receiver.receiverName.trim() || undefined,
        receiverPhone: receiver.receiverPhone.trim() || undefined,
        receiverAddress: receiver.receiverAddress.trim() || undefined,
        remark: receiver.remark.trim() || undefined
      },
      true
    )
    result.value = vo
    uni.showToast({ title: '代下单已生成', icon: 'none' })
  } catch (err) {
    const apiErr = err as ApiError
    submitError.value = apiErr?.message || '代下单失败'
    if (apiErr?.code === ERROR_CODE.AUTH_NO_PERMISSION) {
      submitError.value = '当前账号无权执行该门店代下单'
    }
    uni.showToast({ title: submitError.value, icon: 'none', duration: 3000 })
  } finally {
    submitting.value = false
  }
}

const sharePath = computed(() => {
  if (!result.value) return ''
  return `/subpkg-biz/order-detail?id=${encodeURIComponent(String(result.value.orderId))}&shareToken=${encodeURIComponent(result.value.shareToken)}`
})

const shareText = computed(() => {
  if (!result.value) return ''
  return `【代下单待确认】订单号：${result.value.orderNo}，金额：¥${result.value.totalAmount}，结算方式：${result.value.settlementType === SETTLEMENT_TYPE.CREDIT ? '月结赊销' : '现结'}。请门店主账号打开小程序/App 进入订单详情确认，确认令牌：${result.value.shareToken}`
})

function copyShareText(): void {
  if (!result.value) return
  uni.setClipboardData({
    data: shareText.value,
    success: () => {
      uni.showToast({ title: '分享信息已复制', icon: 'none' })
    }
  })
}

function copyShareToken(): void {
  if (!result.value) return
  uni.setClipboardData({
    data: result.value.shareToken,
    success: () => {
      uni.showToast({ title: '确认令牌已复制', icon: 'none' })
    }
  })
}

function copySharePath(): void {
  if (!sharePath.value) return
  uni.setClipboardData({
    data: sharePath.value,
    success: () => {
      uni.showToast({ title: '小程序路径已复制', icon: 'none' })
    }
  })
}

function resetForNext(): void {
  result.value = null
  submitError.value = ''
  quote.value = null
  quoteError.value = ''
  Object.keys(qtyMap).forEach((key) => {
    delete qtyMap[key]
  })
}

onShareAppMessage(() => {
  if (!result.value) {
    return { title: '模式 A 代下单', path: '/pages/index/index' }
  }
  return {
    title: `代下单待确认 · 订单 ${result.value.orderNo} · ¥${result.value.totalAmount}`,
    path: sharePath.value
  }
})
</script>

<template>
  <view class="page assisted-page">
    <view v-if="!isSalesman" class="card role-block">
      <view class="role-block__title">仅业务员（SALESMAN）可使用模式 A 代下单</view>
      <view class="muted">当前账号未具备业务员角色。</view>
    </view>

    <template v-else>
      <view class="card gap-note">
        <view class="strong">模式 A 代下单说明</view>
        <view class="muted gap-note__text">
          从名下归属门店列表选择门店，挑选商品并实时查看后端报价预览后生成代下单；价格、赠品、运费与应付金额全部由后端重算为准。
        </view>
      </view>

      <!-- 分享卡片 -->
      <view v-if="result" class="card share-card">
        <view class="share-card__head">
          <text class="share-card__title">代下单已生成</text>
          <text class="share-card__status">{{ statusLabel(result.status) }}</text>
        </view>
        <view class="share-card__row">
          <text class="share-card__label">订单号</text>
          <text class="share-card__value num">{{ result.orderNo }}</text>
        </view>
        <view class="share-card__row">
          <text class="share-card__label">订单金额（后端重算）</text>
          <text class="share-card__value share-card__amount num-money">¥{{ result.totalAmount }}</text>
        </view>
        <view class="share-card__row">
          <text class="share-card__label">结算方式</text>
          <text class="share-card__value">{{ result.settlementType === SETTLEMENT_TYPE.CREDIT ? '月结赊销（待店主确认）' : '现结（待付款）' }}</text>
        </view>
        <view v-if="result.lockExpireTime" class="share-card__row">
          <text class="share-card__label">锁单截止</text>
          <text class="share-card__value">{{ result.lockExpireTime }}</text>
        </view>
        <view class="share-card__row">
          <text class="share-card__label">确认令牌 shareToken</text>
          <text class="share-card__value share-card__token num">{{ result.shareToken }}</text>
        </view>
        <view class="share-card__row">
          <text class="share-card__label">小程序路径</text>
          <text class="share-card__value share-card__path num">{{ sharePath }}</text>
        </view>
        <view class="share-card__actions">
          <view class="btn-primary share-card__btn" @tap="copyShareText">
            <text>复制分享信息（订单号/金额/令牌）</text>
          </view>
          <view class="share-card__sub-actions">
            <view class="btn-ghost share-card__sub-btn" @tap="copyShareToken">
              <text>复制确认令牌</text>
            </view>
            <view class="btn-ghost share-card__sub-btn" @tap="copySharePath">
              <text>复制小程序路径</text>
            </view>
          </view>
          <view class="share-card__wx-tip">
            {{ isMpWeixinTip }}
          </view>
          <view class="btn-ghost share-card__btn" @tap="resetForNext">
            <text>继续新建下一单</text>
          </view>
        </view>
      </view>

      <template v-if="!result">
        <!-- 归属门店列表 -->
        <view class="card assisted-section">
          <view class="assisted-section__title">1. 选择归属门店</view>
          <view class="assisted-section__hint">
            仅展示本人名下负责门店，可按门店名称/编号搜索并分页加载。
          </view>
          <view class="assisted-lookup">
            <input
              v-model="storeKeyword"
              class="assisted-input assisted-lookup__input"
              maxlength="64"
              placeholder="搜索门店名称 / 编号"
              confirm-type="search"
              @confirm="loadStores(true)"
            />
            <view class="btn-primary assisted-lookup__btn" :class="{ 'is-disabled': storesLoading }" @tap="loadStores(true)">
              <text>{{ storesLoading ? '查询中…' : '搜索' }}</text>
            </view>
          </view>
          <view v-if="storesError" class="assisted-error">{{ storesError }}</view>
          <view v-else-if="storesLoading && storeList.length === 0" class="muted assisted-empty">正在加载名下门店…</view>
          <view v-else-if="storeList.length === 0" class="muted assisted-empty">暂无名下门店</view>
          <scroll-view v-else scroll-y class="assisted-store-list">
            <view
              v-for="item in storeList"
              :key="String(item.id)"
              class="assisted-store-option"
              :class="{ 'is-active': store && String(store.id) === String(item.id) }"
              @tap="selectStore(item)"
            >
              <view class="assisted-store-option__main">
                <view class="assisted-store-option__name ellipsis">{{ item.storeName }}</view>
                <view class="assisted-store-option__meta">
                  <text class="num">{{ item.storeNo }}</text>
                  <text v-if="item.provinceName || item.cityName"> · {{ item.provinceName || '' }}{{ item.cityName || '' }}</text>
                  <text> · {{ item.hasCoords ? '已录坐标' : '待录坐标' }}</text>
                </view>
              </view>
              <StatusBadge :status="item.authStatus" :label="statusLabel(item.authStatus)" />
            </view>
          </scroll-view>
          <view
            v-if="storeList.length > 0 && storeList.length < storeTotal"
            class="btn-ghost store-more"
            :class="{ 'is-disabled': storesLoadingMore }"
            @tap="loadStores(false)"
          >
            <text>{{ storesLoadingMore ? '加载中…' : `加载更多（${storeList.length}/${storeTotal}）` }}</text>
          </view>
          <view v-if="store" class="store-summary">
            <view class="store-summary__name">{{ store.storeName }}</view>
            <view class="store-summary__meta">
              <text class="num">{{ store.storeNo }}</text>
              <text> · ID {{ store.id }}</text>
              <text> · {{ statusLabel(store.authStatus) }}</text>
            </view>
            <view class="store-summary__meta">
              {{ store.provinceName || '' }}{{ store.cityName || '' }}{{ store.address || '' }}
            </view>
          </view>
        </view>

        <!-- 商品选择 -->
        <view v-if="store" class="card assisted-section">
          <view class="assisted-section__title">2. 选择商品（加入箱数自动报价）</view>
          <view class="assisted-section__hint">
            {{
              store.authStatus === STORE_AUTH_STATUS.APPROVED
                ? '商品受区域限售与上下架校验，价格由后端 4 级价重算；调整数量后自动试算报价预览。'
                : '当前门店未认证，价格暂不展示且无法报价/代下单，请先完成门店认证。'
            }}
          </view>
          <view class="assisted-lookup">
            <input
              v-model="productKeyword"
              class="assisted-input assisted-lookup__input"
              maxlength="64"
              placeholder="搜索商品名称 / 编码"
              confirm-type="search"
              @confirm="loadProducts"
            />
            <view class="btn-primary assisted-lookup__btn" @tap="loadProducts">
              <text>{{ productsLoading ? '加载中…' : '搜索' }}</text>
            </view>
          </view>
          <view v-if="productsError" class="assisted-error">{{ productsError }}</view>
          <view v-else-if="productsLoading && products.length === 0" class="muted assisted-empty">正在加载可售商品…</view>
          <view v-else-if="products.length === 0" class="muted assisted-empty">暂无可售商品</view>
          <view v-else class="assisted-products">
            <view v-for="sku in products" :key="String(sku.skuId)" class="assisted-product">
              <view class="assisted-product__img-wrap">
                <image
                  v-if="isImageUrl(sku.mainImage || '')"
                  class="assisted-product__img"
                  :src="sku.mainImage || ''"
                  mode="aspectFill"
                />
                <view v-else class="assisted-product__placeholder">
                  <text>箱</text>
                </view>
              </view>
              <view class="assisted-product__main">
                <view class="assisted-product__name ellipsis-2">{{ sku.skuName }}</view>
                <view class="assisted-product__spec ellipsis">{{ productSpec(sku) }}</view>
                <PriceDisplay :visible="sku.wholesalePriceVisible" :price="sku.basePrice" size="sm" />
              </view>
              <view class="assisted-product__stepper" @tap.stop>
                <Stepper :value="qtyOf(sku.skuId)" @change="(next) => setQty(sku, next)" />
              </view>
            </view>
          </view>
        </view>

        <!-- 报价预览 -->
        <view v-if="store && selectedItems.length > 0" class="card assisted-section">
          <view class="assisted-section__title">报价预览（已选 {{ selectedCount }} 箱）</view>
          <view v-if="quoteLoading" class="muted assisted-empty">正在试算报价…</view>
          <view v-else-if="quoteError" class="assisted-error">报价校验失败：{{ quoteError }}</view>
          <template v-else-if="quote">
            <view v-for="item in quote.items" :key="String(item.skuId)" class="quote-line">
              <view class="quote-line__main">
                <view class="quote-line__name ellipsis">{{ item.skuName }}</view>
                <view class="quote-line__sub num">¥{{ item.unitPrice }}/箱 × {{ item.qty }}</view>
              </view>
              <text class="quote-line__amount num">¥{{ item.lineAmount }}</text>
            </view>
            <view v-for="(gift, index) in quote.gifts" :key="index" class="quote-gift">
              <text class="badge-gift quote-gift__badge">赠</text>
              <text class="quote-gift__name ellipsis">{{ gift.giftSkuName }}</text>
              <text class="quote-gift__qty num">×{{ gift.giftQty }}</text>
            </view>
            <view class="quote-total">
              <text class="quote-total__label">商品合计（后端重算）</text>
              <text class="quote-total__amount num-money">¥{{ quote.totalAmount }}</text>
            </view>
            <view class="muted quote-tip">
              以上单价、赠品由后端报价接口实时计算；提交代下单时后端再次重算并校验库存、区域与购买规则。
            </view>
          </template>
        </view>

        <!-- 配送与结算 -->
        <view class="card assisted-section">
          <view class="assisted-section__title">3. 配送与结算方式</view>
          <view class="assisted-field">
            <text class="assisted-field__label">配送方式</text>
            <view class="option-chips">
              <view
                v-for="option in DELIVERY_OPTIONS"
                :key="option.value"
                class="option-chip"
                :class="{ 'is-active': deliveryType === option.value }"
                @tap="deliveryType = option.value"
              >
                <text>{{ option.label }}</text>
              </view>
            </view>
          </view>
          <view class="assisted-field">
            <text class="assisted-field__label">结算方式</text>
            <view class="option-chips">
              <view
                class="option-chip"
                :class="{ 'is-active': settlementType === SETTLEMENT_TYPE.CREDIT }"
                @tap="settlementType = SETTLEMENT_TYPE.CREDIT"
              >
                <text>月结赊销（待店主确认）</text>
              </view>
              <view
                class="option-chip"
                :class="{ 'is-active': settlementType === SETTLEMENT_TYPE.CASH }"
                @tap="settlementType = SETTLEMENT_TYPE.CASH"
              >
                <text>现结（待付款）</text>
              </view>
            </view>
          </view>
          <view v-if="settlementType === SETTLEMENT_TYPE.CASH" class="assisted-field">
            <text class="assisted-field__label">现结支付渠道</text>
            <view class="option-chips">
              <view
                v-for="channel in payChannelOptions"
                :key="channel.value"
                class="option-chip"
                :class="{ 'is-active': payChannel === channel.value }"
                @tap="selectPayChannel(channel.value)"
              >
                <text>{{ channel.label }}</text>
              </view>
            </view>
          </view>
          <view v-else class="assisted-info-note">
            赊销代下单生成后状态为“待确认（WAIT_OWNER_CONFIRM）”，需门店主账号（OWNER）使用确认令牌确认后才会冻结授信额度并进入待配货。
          </view>
        </view>

        <!-- 收货信息 -->
        <view class="card assisted-section">
          <view class="assisted-section__title">4. 收货与备注（可选）</view>
          <view class="assisted-field">
            <text class="assisted-field__label">收货人</text>
            <input v-model="receiver.receiverName" class="assisted-input" maxlength="64" placeholder="默认使用门店联系人" />
          </view>
          <view class="assisted-field">
            <text class="assisted-field__label">联系电话</text>
            <input v-model="receiver.receiverPhone" class="assisted-input" type="number" maxlength="20" placeholder="默认使用门店联系电话" />
          </view>
          <view class="assisted-field">
            <text class="assisted-field__label">收货地址</text>
            <input v-model="receiver.receiverAddress" class="assisted-input" maxlength="255" placeholder="默认使用门店地址" />
          </view>
          <view class="assisted-field">
            <text class="assisted-field__label">备注</text>
            <input v-model="receiver.remark" class="assisted-input" maxlength="500" placeholder="给门店/仓库的备注（可选）" />
          </view>
        </view>

        <view v-if="submitError" class="assisted-submit-error">{{ submitError }}</view>

        <view class="btn-primary assisted-submit" :class="{ 'is-disabled': submitDisabled }" @tap="handleSubmit">
          <text>{{ submitting ? '生成中…' : settlementType === SETTLEMENT_TYPE.CREDIT ? '生成待确认代下单' : '生成待付款代下单' }}</text>
        </view>
      </template>
    </template>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>


<style scoped lang="scss">
.assisted-page {
  padding: 20rpx $page-pad 64rpx;
}

.role-block {
  margin-top: 40rpx;
  padding: 40rpx 28rpx;
  text-align: center;
}

.role-block__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 12rpx;
}

.gap-note {
  margin-bottom: 16rpx;
  background: $amber-50;
  border-left: 4rpx solid $amber-500;
  color: $amber-700;
}

.gap-note__text {
  margin-top: 6rpx;
  line-height: 1.6;
}

.card {
  margin-bottom: 16rpx;
}

.assisted-section__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 10rpx;
}

.assisted-section__hint {
  font-size: $fs-aux;
  color: $text-4;
  line-height: 1.6;
  margin-bottom: 14rpx;
}

.assisted-lookup {
  display: flex;
  gap: 12rpx;
  align-items: center;
}

.assisted-lookup__input {
  flex: 1;
  min-width: 0;
}

.assisted-lookup__btn {
  flex-shrink: 0;
  min-height: $hit-min;
  height: $hit-min;
  padding: 0 28rpx;
  font-size: $fs-sm;
}

.assisted-input {
  height: $hit-min;
  padding: 0 24rpx;
  border-radius: $r-md;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  font-size: $fs-base;
  color: $text-1;
  width: 100%;
}

.assisted-error {
  margin-top: 12rpx;
  font-size: $fs-sm;
  color: $danger-700;
  line-height: 1.5;
}

.store-summary {
  margin-top: 16rpx;
  padding: 20rpx;
  border-radius: $r-md;
  background: $brand-50;
  border: 2rpx solid $brand-200;
}

.store-summary__name {
  font-size: $fs-list;
  font-weight: $fw-semibold;
  color: $text-1;
}

.store-summary__meta {
  margin-top: 6rpx;
  font-size: $fs-sm;
  color: $text-3;
  line-height: 1.5;
}

.sku-row {
  display: flex;
  align-items: center;
  gap: 10rpx;
  margin-bottom: 12rpx;
}

.sku-row__index {
  width: 44rpx;
  flex-shrink: 0;
  text-align: center;
  color: $text-4;
  font-size: $fs-sm;
}

.sku-row__sku {
  flex: 1;
  min-width: 0;
}

.sku-row__qty {
  width: 140rpx;
  flex-shrink: 0;
}

.sku-row__remove {
  flex-shrink: 0;
  min-height: $hit-min;
  padding: 0 16rpx;
  display: flex;
  align-items: center;
  color: $danger-700;
  font-size: $fs-sm;
}

.sku-add {
  margin-top: 8rpx;
}

.assisted-field {
  margin-top: 16rpx;
}

.assisted-field__label {
  display: block;
  font-size: $fs-sm;
  color: $text-3;
  margin-bottom: 8rpx;
}

.option-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 12rpx;
}

.option-chip {
  min-height: $hit-min;
  padding: 0 22rpx;
  border-radius: $r-md;
  border: 2rpx solid $border-subtle;
  background: $gray-50;
  display: flex;
  align-items: center;
  font-size: $fs-sm;
  color: $text-3;
}

.option-chip.is-active {
  border-color: $brand-600;
  background: $brand-50;
  color: $brand-700;
  font-weight: $fw-semibold;
}

.assisted-info-note {
  margin-top: 16rpx;
  padding: 16rpx 20rpx;
  border-radius: $r-md;
  background: $brand-50;
  color: $brand-700;
  font-size: $fs-sm;
  line-height: 1.6;
}

.assisted-submit-error {
  margin-bottom: 16rpx;
  padding: 16rpx 20rpx;
  border-radius: $r-md;
  background: $danger-50;
  border: 2rpx solid $danger-200;
  color: $danger-700;
  font-size: $fs-sm;
  line-height: 1.5;
}

.assisted-submit {
  margin-top: 8rpx;
}

.share-card {
  border: 2rpx solid $brand-200;
  background: $brand-50;
}

.share-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12rpx;
}

.share-card__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $brand-700;
}

.share-card__status {
  @include badge($brand-50, $brand-700, $brand-200);
}

.share-card__row {
  display: flex;
  align-items: flex-start;
  gap: 16rpx;
  padding: 10rpx 0;
  border-top: 2rpx solid $brand-200;
  font-size: $fs-sm;
}

.share-card__label {
  width: 210rpx;
  flex-shrink: 0;
  color: $text-3;
}

.share-card__value {
  flex: 1;
  color: $text-1;
  word-break: break-all;
}

.share-card__amount {
  font-size: $fs-card-title;
  font-weight: $fw-bold;
}

.share-card__token,
.share-card__path {
  font-size: $fs-aux;
}

.share-card__actions {
  margin-top: 16rpx;
  display: flex;
  flex-direction: column;
  gap: 12rpx;
}

.share-card__sub-actions {
  display: flex;
  gap: 12rpx;
}

.share-card__sub-btn {
  flex: 1;
  min-height: $hit-min;
  height: $hit-min;
  font-size: $fs-sm;
}

.share-card__wx-tip {
  font-size: $fs-aux;
  color: $text-3;
  line-height: 1.6;
}

.assisted-empty {
  padding: 16rpx 0;
  text-align: center;
}

.assisted-store-list {
  max-height: 480rpx;
  margin-top: 12rpx;
  border-radius: $r-md;
  border: 2rpx solid $border-subtle;
  overflow-y: auto;
}

.assisted-store-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
  min-height: $hit-min;
  padding: 16rpx 20rpx;
  border-bottom: 2rpx solid $border-subtle;
  background: $bg-surface;
}

.assisted-store-option:last-child {
  border-bottom: 0;
}

.assisted-store-option.is-active {
  background: $brand-50;
  border-left: 4rpx solid $brand-600;
}

.assisted-store-option__main {
  flex: 1;
  min-width: 0;
}

.assisted-store-option__name {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
}

.assisted-store-option__meta {
  margin-top: 6rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.store-more {
  margin-top: 14rpx;
}

.assisted-products {
  margin-top: 12rpx;
}

.assisted-product {
  display: flex;
  align-items: center;
  gap: 16rpx;
  padding: 16rpx 0;
  border-top: 2rpx solid $border-subtle;
}

.assisted-product__img-wrap {
  width: 128rpx;
  height: 128rpx;
  flex-shrink: 0;
  border-radius: $r-md;
  overflow: hidden;
  background: $gray-100;
  display: flex;
  align-items: center;
  justify-content: center;
}

.assisted-product__img {
  width: 100%;
  height: 100%;
}

.assisted-product__placeholder {
  font-size: $fs-sm;
  color: $gray-400;
}

.assisted-product__main {
  flex: 1;
  min-width: 0;
}

.assisted-product__name {
  font-size: $fs-base;
  font-weight: $fw-medium;
  color: $text-1;
}

.assisted-product__spec {
  margin: 6rpx 0;
  font-size: $fs-aux;
  color: $text-4;
}

.assisted-product__stepper {
  flex-shrink: 0;
}

.quote-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16rpx;
  padding: 14rpx 0;
  border-top: 2rpx solid $border-subtle;
}

.quote-line__main {
  flex: 1;
  min-width: 0;
}

.quote-line__name {
  font-size: $fs-base;
  color: $text-1;
}

.quote-line__sub {
  margin-top: 4rpx;
  font-size: $fs-aux;
  color: $text-4;
}

.quote-line__amount {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
}

.quote-gift {
  display: flex;
  align-items: center;
  gap: 10rpx;
  min-height: 64rpx;
  padding: 8rpx 0;
  border-top: 2rpx solid $border-subtle;
}

.quote-gift__badge {
  flex-shrink: 0;
  height: 32rpx;
  padding: 0 8rpx;
  font-size: 20rpx;
}

.quote-gift__name {
  flex: 1;
  min-width: 0;
  font-size: $fs-sm;
  color: $text-2;
}

.quote-gift__qty {
  font-size: $fs-sm;
  color: $text-3;
}

.quote-total {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-top: 12rpx;
  padding-top: 16rpx;
  border-top: 2rpx solid $border-subtle;
}

.quote-total__label {
  font-size: $fs-sm;
  color: $text-3;
}

.quote-total__amount {
  font-size: $fs-card-title;
  font-weight: $fw-semibold;
  color: $text-1;
}

.quote-tip {
  margin-top: 12rpx;
  line-height: 1.6;
}

</style>
