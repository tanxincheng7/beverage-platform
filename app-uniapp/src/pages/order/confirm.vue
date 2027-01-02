<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { createStoreOrder, previewFreight } from '@/api/order'
import { quoteProducts } from '@/api/product'
import { getStoreCreditAccount } from '@/api/credit'
import type { CartItemVo } from '@/types/cart'
import type { CreditAccountVo } from '@/types/credit'
import type { DeliveryType, OrderCreateRequest, PayChannel } from '@/types/order'
import type { PriceQuoteSnapshot, QuoteResultVo } from '@/types/product'
import type { FreightPreviewVo } from '@/types/payment'
import { useAuthStore } from '@/stores/auth'
import { useCartStore } from '@/stores/cart'
import {
  CREDIT_ACCOUNT_STATUS,
  DELIVERY_TYPE,
  ERROR_CODE,
  MEMBER_ROLE,
  SETTLEMENT_TYPE,
  STORE_AUTH_STATUS
} from '@/constants/enums'
import { ApiError } from '@/utils/request'
import {
  addMoney,
  compareMoney,
  maskPhone,
  percentOf,
  subtractMoney
} from '@/utils/money'
import { availablePayChannels, defaultPayChannel, isAppPlus, isH5, isMpWeixin } from '@/utils/platform'
import PageHeader from '@/components/PageHeader.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const cart = useCartStore()

const loading = ref(true)
const submitting = ref(false)
const quoteLoading = ref(false)
const quote = ref<QuoteResultVo | null>(null)
const quoteError = ref('')
const expanded = ref(false)
const freightLoading = ref(false)
const freightPreview = ref<FreightPreviewVo | null>(null)
const freightError = ref('')
let freightSeq = 0

const deliveryType = ref<DeliveryType>(DELIVERY_TYPE.OWN_DELIVERY)
const payChannel = ref<PayChannel>(defaultPayChannel())
type SettlementValue = typeof SETTLEMENT_TYPE.CASH | typeof SETTLEMENT_TYPE.CREDIT
const settlement = ref<SettlementValue>(SETTLEMENT_TYPE.CASH)

const receiverForm = reactive({
  receiverName: '',
  receiverPhone: '',
  receiverAddress: '',
  remark: ''
})
const receiverEditing = ref(false)

const creditLoading = ref(false)
const creditState = ref<'IDLE' | 'LOADED' | 'NO_ACCOUNT' | 'ERROR'>('IDLE')
const creditAccount = ref<CreditAccountVo | null>(null)

const conflictVisible = ref(false)
const conflictOld = ref<QuoteResultVo | null>(null)
const conflictNew = ref<QuoteResultVo | null>(null)
const conflictMessage = ref('')

const DELIVERY_OPTIONS: Array<{ value: DeliveryType; label: string; desc: string }> = [
  { value: DELIVERY_TYPE.OWN_DELIVERY, label: '自有货车配送', desc: '仓库配送至门店' },
  { value: DELIVERY_TYPE.THIRD_PARTY_LOGISTICS, label: '第三方物流', desc: '物流发货，发货需物流单号' },
  { value: DELIVERY_TYPE.STORE_PICKUP, label: '门店到仓自提', desc: '门店自行到仓库提货' }
]

/** 按端隔离可选的现结渠道：小程序不提供支付宝；App 不提供小程序 JSAPI；H5 仅对公转账 */
const payChannelOptions = computed(() => availablePayChannels())

// 按端渲染现结支付渠道说明：小程序仅微信支付/对公转账，App 含支付宝，H5 仅对公转账
const cashChannelDesc = computed(() => {
  if (isMpWeixin()) return '微信支付 / 对公转账'
  if (isAppPlus()) return '微信支付 / 支付宝 / 对公转账'
  if (isH5()) return '对公转账'
  return '微信支付 / 支付宝 / 对公转账'
})

const isVerified = computed(() => auth.storeContext?.storeAuthStatus === STORE_AUTH_STATUS.APPROVED)

const storeName = computed(() => auth.currentStore?.storeName || '当前门店')

const payableAmount = computed(() => freightPreview.value?.totalAmount ?? quote.value?.totalAmount ?? '0.00')

const freightAmount = computed(() => freightPreview.value?.freightAmount ?? '0.00')

interface OrderLine {
  key: string
  kind: 'item' | 'gift'
  name: string
  qty: number
  amount: string
  unitPrice: string | null
}

const allLines = computed<OrderLine[]>(() => {
  if (!quote.value) {
    return []
  }
  const lines: OrderLine[] = quote.value.items.map((item) => ({
    key: `item-${String(item.skuId)}`,
    kind: 'item',
    name: item.skuName,
    qty: item.qty,
    amount: item.lineAmount,
    unitPrice: item.unitPrice
  }))
  quote.value.gifts.forEach((gift, index) => {
    lines.push({
      key: `gift-${String(gift.promoRuleId)}-${String(gift.giftSkuId)}-${index}`,
      kind: 'gift',
      name: gift.giftSkuName,
      qty: gift.giftQty,
      amount: '0.00',
      unitPrice: null
    })
  })
  return lines
})

const visibleLines = computed<OrderLine[]>(() =>
  expanded.value || allLines.value.length <= 3 ? allLines.value : allLines.value.slice(0, 3)
)

const canExpand = computed(() => allLines.value.length > 3)

interface CreditEvaluation {
  eligible: boolean
  badge: string
  badgeClass: string
  reason: string
}

const creditEval = computed<CreditEvaluation>(() => {
  if (!auth.storeContext) {
    return { eligible: false, badge: '不可用', badgeClass: 'badge-void', reason: '未选择门店' }
  }
  if (auth.storeContext.memberRole !== MEMBER_ROLE.OWNER || !auth.storeContext.canViewBill) {
    return {
      eligible: false,
      badge: '仅店主',
      badgeClass: 'badge-frozen',
      reason: '仅门店主账号（OWNER）可使用月结赊销，店员请选择现结'
    }
  }
  if (creditState.value === 'IDLE' || creditLoading.value) {
    return { eligible: false, badge: '查询中', badgeClass: 'badge-void', reason: '正在查询授信账户…' }
  }
  if (creditState.value === 'NO_ACCOUNT') {
    return {
      eligible: false,
      badge: '未开户',
      badgeClass: 'badge-void',
      reason: '当前门店尚未开立授信账户，请联系平台财务开户'
    }
  }
  if (creditState.value === 'ERROR' || !creditAccount.value) {
    return {
      eligible: false,
      badge: '不可用',
      badgeClass: 'badge-scrap',
      reason: '授信账户查询失败，请稍后重试或选择现结'
    }
  }
  const account = creditAccount.value
  if (account.overdueLocked || account.status === CREDIT_ACCOUNT_STATUS.OVERDUE_LOCKED) {
    return {
      eligible: false,
      badge: '逾期锁定',
      badgeClass: 'badge-overdue',
      reason: '授信账户已逾期锁定，已暂停赊销下单，请先结清逾期账单'
    }
  }
  if (account.manualFrozen || account.status === CREDIT_ACCOUNT_STATUS.FROZEN) {
    return {
      eligible: false,
      badge: '人工冻结',
      badgeClass: 'badge-frozen',
      reason: '授信账户已被人工冻结，暂不可赊销下单'
    }
  }
  if (account.status !== CREDIT_ACCOUNT_STATUS.NORMAL) {
    return {
      eligible: false,
      badge: '账户异常',
      badgeClass: 'badge-frozen',
      reason: `授信账户状态异常（${account.status}），暂不可赊销下单`
    }
  }
  const cmp = compareMoney(account.availableAmount, payableAmount.value)
  if (cmp === null || cmp < 0) {
    return {
      eligible: false,
      badge: '额度不足',
      badgeClass: 'badge-scrap',
      reason: '可用额度不足以支付本单，请调整数量或选择现结'
    }
  }
  return {
    eligible: true,
    badge: '可用',
    badgeClass: 'badge-done',
    reason: '授信账户正常且额度充足，提交后由后端冻结额度并进入待配货（月结账单次月 15 日到期）'
  }
})

const creditRemaining = computed(() => {
  if (!creditAccount.value) {
    return ''
  }
  return subtractMoney(creditAccount.value.availableAmount, payableAmount.value)
})

const creditUsedAfter = computed(() => {
  if (!creditAccount.value) {
    return ''
  }
  return addMoney(creditAccount.value.usedAmount, payableAmount.value)
})

const creditPercent = computed(() => {
  if (!creditAccount.value) {
    return 0
  }
  const total = creditAccount.value.totalCredit
  if (compareMoney(total, '0.00') !== 1) {
    return 0
  }
  return percentOf(creditUsedAfter.value, total)
})

const creditBarWidth = computed(() => `${Math.min(100, Math.max(0, creditPercent.value))}%`)

const creditBarClass = computed(() => {
  if (creditPercent.value > 100) {
    return 'credit-bar__fill--danger'
  }
  if (creditPercent.value > 90) {
    return 'credit-bar__fill--warning'
  }
  return ''
})

interface ConflictRow {
  skuId: string
  name: string
  oldPrice: string
  newPrice: string | null
  direction: 'up' | 'down' | 'same' | 'unavailable'
}

const conflictRows = computed<ConflictRow[]>(() => {
  const oldQuote = conflictOld.value
  if (!oldQuote) {
    return []
  }
  const newMap = new Map<string, PriceQuoteSnapshot>()
  ;(conflictNew.value?.items ?? []).forEach((item) => {
    newMap.set(String(item.skuId), item)
  })
  return oldQuote.items.map((oldItem) => {
    const next = newMap.get(String(oldItem.skuId))
    if (!next) {
      return {
        skuId: String(oldItem.skuId),
        name: oldItem.skuName,
        oldPrice: oldItem.unitPrice,
        newPrice: null,
        direction: 'unavailable'
      }
    }
    const cmp = compareMoney(next.unitPrice, oldItem.unitPrice)
    return {
      skuId: String(oldItem.skuId),
      name: oldItem.skuName,
      oldPrice: oldItem.unitPrice,
      newPrice: next.unitPrice,
      direction: cmp === 0 ? 'same' : cmp === 1 ? 'up' : 'down'
    }
  })
})

const conflictTitle = computed(() => (conflictNew.value ? '价格已变动' : '商品已变化'))

const conflictConfirmLabel = computed(() => (conflictNew.value ? '接受新价格' : '返回购物车'))

const conflictDesc = computed(() => {
  if (conflictNew.value) {
    return '以下商品价格已调整，请确认后重新提交'
  }
  return conflictMessage.value || '部分商品已下架或不可购买，请返回购物车调整'
})

const submitDisabled = computed(
  () =>
    submitting.value ||
    !isVerified.value ||
    !quote.value ||
    Boolean(quoteError.value) ||
    cart.items.length === 0 ||
    freightLoading.value
)

function toPayloadItems(list: CartItemVo[]): Array<{ skuId: string; qty: number }> {
  return list.map((item) => ({ skuId: String(item.skuId), qty: item.qty }))
}

async function fetchQuote(): Promise<void> {
  quoteError.value = ''
  if (!isVerified.value) {
    quote.value = null
    freightPreview.value = null
    quoteError.value = '门店认证未通过，暂无法查看批发价与下单（400 STORE_400_001）'
    return
  }
  if (cart.items.length === 0) {
    quote.value = null
    freightPreview.value = null
    quoteError.value = '购物车为空，请先选购商品'
    return
  }
  quoteLoading.value = true
  try {
    quote.value = await quoteProducts({ items: toPayloadItems(cart.items) }, true)
    await fetchFreightPreview()
  } catch (err) {
    quote.value = null
    freightPreview.value = null
    quoteError.value = err instanceof Error ? err.message : '报价校验失败'
  } finally {
    quoteLoading.value = false
  }
}

async function fetchFreightPreview(): Promise<void> {
  freightError.value = ''
  if (!isVerified.value || !quote.value || quote.value.items.length === 0) {
    freightPreview.value = null
    return
  }
  const seq = freightSeq + 1
  freightSeq = seq
  freightLoading.value = true
  try {
    const preview = await previewFreight(
      {
        items: quote.value.items.map((item) => ({ skuId: item.skuId, qty: item.qty })),
        deliveryType: deliveryType.value
      },
      true
    )
    if (seq === freightSeq) {
      freightPreview.value = preview
    }
  } catch (err) {
    if (seq === freightSeq) {
      freightPreview.value = null
      freightError.value = err instanceof Error ? err.message : '运费试算失败'
    }
  } finally {
    if (seq === freightSeq) {
      freightLoading.value = false
    }
  }
}

async function fetchCreditAccount(): Promise<void> {
  if (!auth.storeContext || auth.storeContext.memberRole !== MEMBER_ROLE.OWNER) {
    creditState.value = 'IDLE'
    return
  }
  creditLoading.value = true
  try {
    creditAccount.value = await getStoreCreditAccount(true)
    creditState.value = 'LOADED'
  } catch (err) {
    const apiErr = err as ApiError
    if (apiErr.code === ERROR_CODE.CREDIT_ACCOUNT_NOT_FOUND) {
      creditState.value = 'NO_ACCOUNT'
    } else {
      creditState.value = 'ERROR'
    }
    creditAccount.value = null
  } finally {
    creditLoading.value = false
  }
}

function initReceiver(): void {
  const store = auth.currentStore
  receiverForm.receiverName = store?.contactName || ''
  receiverForm.receiverPhone = store?.contactPhone || ''
  receiverForm.receiverAddress = store?.address || ''
  receiverForm.remark = ''
}

async function initPage(): Promise<void> {
  loading.value = true
  try {
    await auth.ensureReady()
    if (auth.storeContext) {
      await auth.refreshStoreContext().catch(() => undefined)
    }
    initReceiver()
    await cart.fetchCart(true)
    await Promise.all([fetchQuote(), fetchCreditAccount()])
  } catch {
    // 请求层已提示；401 会统一跳登录页
  } finally {
    loading.value = false
  }
}

onLoad(() => {
  void initPage()
})

function handlePrivacyAccepted(): void {
  void initPage()
}

function selectDelivery(value: DeliveryType): void {
  if (deliveryType.value === value) {
    return
  }
  deliveryType.value = value
  void fetchFreightPreview()
}

function selectPayChannel(value: PayChannel): void {
  payChannel.value = value
}

function selectCash(): void {
  settlement.value = SETTLEMENT_TYPE.CASH
}

function handleCreditClick(): void {
  if (creditEval.value.eligible) {
    settlement.value = SETTLEMENT_TYPE.CREDIT
    return
  }
  uni.showToast({ title: creditEval.value.reason, icon: 'none' })
}

function toggleReceiverEdit(): void {
  receiverEditing.value = !receiverEditing.value
}

function toggleExpand(): void {
  expanded.value = !expanded.value
}

async function submitOrder(): Promise<void> {
  if (submitting.value) {
    return
  }
  if (!auth.storeContext) {
    uni.showToast({ title: '请先选择门店', icon: 'none' })
    return
  }
  if (!isVerified.value) {
    uni.showToast({ title: '门店未认证，无法提交订单', icon: 'none' })
    return
  }
  if (settlement.value === SETTLEMENT_TYPE.CREDIT && !creditEval.value.eligible) {
    uni.showToast({ title: creditEval.value.reason, icon: 'none' })
    return
  }
  if (cart.items.length === 0 || !quote.value) {
    uni.showToast({ title: quoteError.value || '购物车为空', icon: 'none' })
    return
  }
  if (!receiverForm.receiverName.trim() || !receiverForm.receiverPhone.trim() || !receiverForm.receiverAddress.trim()) {
    uni.showToast({ title: '请完善收货人、联系电话与收货地址', icon: 'none' })
    return
  }
  if (settlement.value === SETTLEMENT_TYPE.CASH && !payChannelOptions.value.some((option) => option.value === payChannel.value)) {
    uni.showToast({ title: '当前端不支持所选支付渠道，请重新选择', icon: 'none' })
    return
  }
  const payload: OrderCreateRequest = {
    items: quote.value.items.map((item) => ({ skuId: item.skuId, qty: item.qty })),
    deliveryType: deliveryType.value,
    settlementType: settlement.value,
    expectedPayableAmount: payableAmount.value,
    receiverName: receiverForm.receiverName.trim(),
    receiverPhone: receiverForm.receiverPhone.trim(),
    receiverAddress: receiverForm.receiverAddress.trim(),
    remark: receiverForm.remark.trim() || undefined
  }
  if (settlement.value === SETTLEMENT_TYPE.CASH) {
    payload.payChannel = payChannel.value
  }
  submitting.value = true
  try {
    const order = await createStoreOrder(payload, true)
    cart.reset()
    const isCredit = settlement.value === SETTLEMENT_TYPE.CREDIT
    uni.showModal({
      title: '下单成功',
      content: isCredit
        ? `订单号 ${order.orderNo}\n应付金额 ¥${order.totalAmount}，赊销订单已冻结额度并进入待配货。`
        : `订单号 ${order.orderNo}\n应付金额 ¥${order.totalAmount}，请尽快完成支付。`,
      showCancel: false,
      confirmText: '查看订单',
      success: () => {
        uni.redirectTo({ url: `/subpkg-biz/order-detail?id=${encodeURIComponent(String(order.id))}` })
      }
    })
  } catch (err) {
    const apiErr = err as ApiError
    if (apiErr.code === ERROR_CODE.ORDER_PRICE_CHANGED) {
      await openConflict()
    } else if (
      apiErr.code === ERROR_CODE.WAREHOUSE_STOCK_NOT_ENOUGH ||
      apiErr.code === ERROR_CODE.PRODUCT_OFF_SHELF ||
      apiErr.code === ERROR_CODE.PRODUCT_NOT_FOUND
    ) {
      await openConflict(apiErr.code, apiErr.message)
    } else {
      uni.showToast({ title: apiErr.message || '提交订单失败，请稍后重试', icon: 'none' })
    }
  } finally {
    submitting.value = false
  }
}

async function openConflict(code?: string, message?: string): Promise<void> {
  conflictOld.value = quote.value
  conflictNew.value = null
  conflictMessage.value = message ?? ''
  // 仅价格/总额变动（ORDER_409_005）重新报价做原价/现价对比；库存不足、下架等直接以“商品已变化”强拦截
  if ((!code || code === ERROR_CODE.ORDER_PRICE_CHANGED) && cart.items.length > 0) {
    try {
      conflictNew.value = await quoteProducts({ items: toPayloadItems(cart.items) }, true)
    } catch (err) {
      conflictNew.value = null
      conflictMessage.value = err instanceof Error ? err.message : '商品已下架或库存不足，请返回购物车调整'
    }
  }
  conflictVisible.value = true
}

function acceptNewPrice(): void {
  if (conflictNew.value) {
    quote.value = conflictNew.value
    quoteError.value = ''
    conflictOld.value = null
    conflictNew.value = null
    conflictVisible.value = false
    uni.showToast({ title: '已按新价格更新，请确认后重新提交', icon: 'none' })
    void cart.fetchCart(true)
    void fetchFreightPreview()
    return
  }
  // 商品已变化（库存不足/下架）：不伪造新价格，关闭弹窗并回到购物车调整
  conflictVisible.value = false
  void cart.fetchCart(true)
  setTimeout(() => {
    const pages = getCurrentPages()
    if (pages.length > 1) {
      uni.navigateBack({ delta: 1 })
    } else {
      uni.redirectTo({ url: '/pages/cart/index' })
    }
  }, 120)
}

function cancelConflict(): void {
  conflictVisible.value = false
  setTimeout(() => {
    const pages = getCurrentPages()
    if (pages.length > 1) {
      uni.navigateBack({ delta: 1 })
    } else {
      uni.switchTab({ url: '/pages/index/index' })
    }
  }, 120)
}

function goCart(): void {
  const pages = getCurrentPages()
  if (pages.length > 1) {
    uni.navigateBack({ delta: 1 })
  } else {
    uni.redirectTo({ url: '/pages/cart/index' })
  }
}

function goRegister(): void {
  uni.navigateTo({ url: '/subpkg-store/register' })
}

function goHome(): void {
  uni.switchTab({ url: '/pages/index/index' })
}
</script>

<template>
  <view class="page confirm-page page--has-bottom-bar">
    <PageHeader title="确认订单" />

    <view v-if="loading" class="confirm-loading">
      <view class="skeleton confirm-skeleton__card" />
      <view class="skeleton confirm-skeleton__card" />
      <view class="skeleton confirm-skeleton__card" />
    </view>

    <template v-else>
      <view v-if="!isVerified" class="confirm-alert confirm-alert--amber">
        <view class="confirm-alert__text">
          <view class="strong">门店未认证，暂无法查看批发价与提交订单</view>
          <view class="confirm-alert__sub">请先提交门店认证资料并通过平台审核</view>
        </view>
        <view class="confirm-alert__cta" @tap="goRegister">
          <text>去认证</text>
        </view>
      </view>

      <!-- 收货卡 -->
      <view class="card confirm-receiver">
        <view class="confirm-receiver__head">
          <view class="confirm-receiver__main">
            <view class="confirm-receiver__store ellipsis">{{ storeName }}</view>
            <view v-if="!receiverEditing" class="confirm-receiver__meta">
              <text>{{ receiverForm.receiverName || '未填写收货人' }}</text>
              <text class="confirm-receiver__phone num">{{ maskPhone(receiverForm.receiverPhone) }}</text>
            </view>
            <view v-if="!receiverEditing" class="confirm-receiver__address ellipsis-2">
              {{ receiverForm.receiverAddress || '未填写收货地址' }}
            </view>
            <view v-else class="confirm-receiver__edit">
              <input v-model="receiverForm.receiverName" class="confirm-input" maxlength="64" placeholder="收货人姓名" />
              <input v-model="receiverForm.receiverPhone" class="confirm-input" type="number" maxlength="20" placeholder="收货联系电话" />
              <textarea
                v-model="receiverForm.receiverAddress"
                class="confirm-textarea"
                maxlength="255"
                placeholder="收货地址"
                auto-height
              />
              <input v-model="receiverForm.remark" class="confirm-input" maxlength="500" placeholder="订单备注（可选）" />
              <view class="confirm-receiver__edit-actions">
                <view class="confirm-receiver__save" @tap="toggleReceiverEdit">
                  <text>完成</text>
                </view>
              </view>
            </view>
          </view>
          <view class="confirm-receiver__edit-btn" @tap="toggleReceiverEdit">
            <text>{{ receiverEditing ? '收起' : '修改' }}</text>
          </view>
        </view>
      </view>

      <!-- 报价校验错误 -->
      <view v-if="quoteError" class="card confirm-error-card">
        <view class="confirm-error-card__title">无法结算</view>
        <view class="confirm-error-card__msg">{{ quoteError }}</view>
        <view class="confirm-error-card__actions">
          <view v-if="!isVerified" class="btn-primary confirm-error-card__btn" @tap="goRegister">
            <text>申请门店认证</text>
          </view>
          <template v-else>
            <view class="btn-ghost confirm-error-card__btn" @tap="goCart">
              <text>返回购物车修改</text>
            </view>
            <view class="btn-ghost confirm-error-card__btn" @tap="goHome">
              <text>回首页选购</text>
            </view>
          </template>
        </view>
      </view>

      <template v-else>
        <!-- 商品清单 -->
        <view class="card confirm-goods">
          <view class="confirm-section-title">商品清单</view>
          <view
            v-for="line in visibleLines"
            :key="line.key"
            class="confirm-line"
            :class="{ 'confirm-line--gift': line.kind === 'gift' }"
          >
            <view class="confirm-line__main">
              <view class="confirm-line__name-row">
                <view v-if="line.kind === 'gift'" class="badge-gift confirm-line__gift-badge">赠</view>
                <text class="confirm-line__name ellipsis">{{ line.name }}</text>
              </view>
              <view class="confirm-line__sub">
                <text v-if="line.unitPrice" class="num">¥{{ line.unitPrice }}/箱</text>
                <text v-else>满赠赠品</text>
              </view>
            </view>
            <view class="confirm-line__qty num">×{{ line.qty }}</view>
            <view class="confirm-line__amount num">¥{{ line.amount }}</view>
          </view>
          <view v-if="canExpand" class="confirm-expand" @tap="toggleExpand">
            <text>{{ expanded ? '收起 ▴' : `展开全部 ${allLines.length} 件 ▾` }}</text>
          </view>

          <view class="confirm-summary">
            <view class="confirm-summary__row">
              <text class="confirm-summary__label">商品合计</text>
              <text class="confirm-summary__value num">¥{{ quote?.goodsAmount ?? '0.00' }}</text>
            </view>
            <view class="confirm-summary__row">
              <text class="confirm-summary__label">运费</text>
              <text class="confirm-summary__value num">{{ freightLoading ? '试算中…' : `¥${freightAmount}` }}</text>
            </view>
            <view class="confirm-summary__row">
              <text class="confirm-summary__label">优惠</text>
              <text class="confirm-summary__value num">¥0.00</text>
            </view>
            <view class="confirm-summary__total-row">
              <text class="confirm-summary__total-label">应付总额</text>
              <text class="confirm-summary__total num">¥{{ payableAmount }}</text>
            </view>
            <view class="confirm-summary__hint">
              以上单价、赠品与应付金额均由后端报价接口实时重算；运费由运费试算接口按当前配送方式实时计算{{
                deliveryType === DELIVERY_TYPE.STORE_PICKUP ? '（到仓自提固定 0.00）' : ''
              }}，提交时由后端复核。
            </view>
            <view v-if="freightError" class="confirm-summary__hint confirm-summary__hint--danger">
              运费试算失败：{{ freightError }}（当前按商品合计展示，提交时以实际试算路径重试）
            </view>
          </view>
        </view>

        <!-- 配送方式 -->
        <view class="card confirm-block">
          <view class="confirm-section-title">配送方式</view>
          <view class="confirm-delivery">
            <view
              v-for="option in DELIVERY_OPTIONS"
              :key="option.value"
              class="confirm-delivery__item"
              :class="{ 'is-active': deliveryType === option.value }"
              @tap="selectDelivery(option.value)"
            >
              <view class="confirm-delivery__label">{{ option.label }}</view>
              <view class="confirm-delivery__desc">{{ option.desc }}</view>
            </view>
          </view>
        </view>

        <!-- 结算方式对比卡（上下堆叠） -->
        <view class="confirm-section-head">
          <text class="confirm-section-title confirm-section-title--plain">选择结算方式</text>
        </view>

        <view class="settle-card" :class="{ 'is-selected': settlement === SETTLEMENT_TYPE.CASH }" @tap="selectCash">
          <view class="settle-card__top">
            <view class="settle-radio" :class="{ 'is-checked': settlement === SETTLEMENT_TYPE.CASH }">
              <text v-if="settlement === SETTLEMENT_TYPE.CASH" class="settle-radio__tick">✓</text>
            </view>
            <view class="settle-card__title">现结</view>
            <view class="settle-card__tag settle-card__tag--cash">立即支付</view>
          </view>
          <view class="settle-card__desc">{{ cashChannelDesc }}</view>
          <view class="settle-card__sub">支付后进入待配货</view>
          <view class="settle-card__channels" @tap.stop>
            <view
              v-for="channel in payChannelOptions"
              :key="channel.value"
              class="settle-chip"
              :class="{ 'is-active': payChannel === channel.value }"
              @tap="selectPayChannel(channel.value)"
            >
              <text>{{ channel.label }}</text>
            </view>
          </view>
        </view>

        <view
          class="settle-card settle-card--credit"
          :class="{
            'is-disabled': !creditEval.eligible,
            'is-selected': settlement === SETTLEMENT_TYPE.CREDIT && creditEval.eligible
          }"
          @tap="handleCreditClick"
        >
          <view class="settle-card__top">
            <view class="settle-radio" :class="{ 'is-checked': settlement === SETTLEMENT_TYPE.CREDIT }">
              <text v-if="settlement === SETTLEMENT_TYPE.CREDIT" class="settle-radio__tick">✓</text>
            </view>
            <view class="settle-card__title">赊销（月结）</view>
            <view class="settle-card__tag settle-card__tag--credit">次月 15 号还</view>
            <view class="settle-card__badge" :class="creditEval.badgeClass">{{ creditEval.badge }}</view>
          </view>
          <view class="settle-card__desc">月结赊销 · 仅门店主账号（OWNER）可用</view>

          <template v-if="creditAccount">
            <view class="credit-numbers">
              <text class="credit-numbers__label">可用额度</text>
              <text class="credit-numbers__available num">¥{{ creditAccount.availableAmount }}</text>
              <text class="credit-numbers__total num">/ ¥{{ creditAccount.totalCredit }}</text>
            </view>
            <view class="credit-bar">
              <view class="credit-bar__fill" :class="creditBarClass" :style="{ width: creditBarWidth }" />
            </view>
            <view class="credit-occupy">
              <text>本单占用</text>
              <text class="num credit-occupy__num">¥{{ payableAmount }}</text>
              <text> → 剩余</text>
              <text class="num" :class="{ 'credit-occupy__negative': creditRemaining.startsWith('-') }">
                ¥{{ creditRemaining }}
              </text>
            </view>
            <view class="credit-used">已用 {{ creditAccount.usedAmount }} / 总额 {{ creditAccount.totalCredit }}</view>
          </template>
          <view v-else class="credit-empty">
            {{ creditState === 'IDLE' && !auth.isOwner ? '仅店主可查看授信额度' : '暂未获取到授信账户信息' }}
          </view>

          <view class="credit-risk">⚠ 逾期将锁定账户，暂停赊销下单</view>
          <view class="credit-reason">{{ creditEval.reason }}</view>
        </view>
      </template>
    </template>

    <view class="bottom-bar confirm-bottom">
      <view class="confirm-bottom__summary">
        <text class="confirm-bottom__label">应付</text>
        <text class="confirm-bottom__amount num">¥{{ payableAmount }}</text>
      </view>
      <view
        class="btn-primary confirm-bottom__submit"
        :class="{ 'is-disabled': submitDisabled }"
        @tap="submitOrder"
      >
        <text>{{ submitting ? '提交中…' : settlement === SETTLEMENT_TYPE.CREDIT ? '提交赊销订单' : '提交订单' }}</text>
      </view>
    </view>

    <!-- 价格变动强拦截弹窗：无右上角 ×、无“不再提示”，仅两个出口 -->
    <view v-if="conflictVisible" class="conflict-mask">
      <view class="conflict-dialog">
        <view class="conflict-dialog__icon">
          <text class="conflict-dialog__icon-text">!</text>
        </view>
        <view class="conflict-dialog__title">{{ conflictTitle }}</view>
        <view class="conflict-dialog__desc">{{ conflictDesc }}</view>

        <view v-if="conflictNew" class="conflict-table">
          <view class="conflict-table__head">
            <text class="conflict-table__col conflict-table__col--name">商品</text>
            <text class="conflict-table__col conflict-table__col--price">原价</text>
            <text class="conflict-table__col conflict-table__col--price">现价</text>
          </view>
          <scroll-view scroll-y class="conflict-table__body">
            <view v-for="row in conflictRows" :key="row.skuId" class="conflict-table__row">
              <text class="conflict-table__col conflict-table__col--name ellipsis">{{ row.name }}</text>
              <text class="conflict-table__old num">¥{{ row.oldPrice }}</text>
              <text
                v-if="row.newPrice !== null"
                class="conflict-table__new num"
                :class="{
                  'conflict-table__new--up': row.direction === 'up',
                  'conflict-table__new--down': row.direction === 'down',
                  'conflict-table__new--same': row.direction === 'same'
                }"
              >
                ¥{{ row.newPrice }}
              </text>
              <text v-else class="conflict-table__unavailable">不可购</text>
            </view>
          </scroll-view>
        </view>

        <view v-if="conflictNew" class="conflict-total">
          <text>原应付 ¥{{ conflictOld?.totalAmount }}</text>
          <text class="conflict-total__arrow">→</text>
          <text class="conflict-total__new num">新应付 ¥{{ conflictNew.totalAmount }}</text>
        </view>

        <view class="conflict-actions">
          <view class="conflict-btn conflict-btn--ghost" @tap="cancelConflict">
            <text>取消订单</text>
          </view>
          <view class="conflict-btn conflict-btn--primary" @tap="acceptNewPrice">
            <text>{{ conflictConfirmLabel }}</text>
          </view>
        </view>
      </view>
    </view>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.confirm-page {
  background: $bg-page;
  min-height: 100vh;
  padding: 20rpx $page-pad 0;
}

.confirm-loading {
  padding-top: 8rpx;
}

.confirm-skeleton__card {
  height: 220rpx;
  margin-bottom: 16rpx;
}

.confirm-alert {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
  padding: 20rpx 24rpx;
  border-radius: $r-md;
  margin-bottom: 16rpx;
}

.confirm-alert--amber {
  background: $amber-50;
  border-left: 4rpx solid $amber-500;
}

.confirm-alert__text {
  flex: 1;
  min-width: 0;
  color: $amber-700;
  font-size: $fs-base;
}

.confirm-alert__sub {
  margin-top: 4rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.confirm-alert__cta {
  flex-shrink: 0;
  min-height: $hit-min;
  display: flex;
  align-items: center;
  padding: 0 8rpx;
  color: $amber-700;
  font-size: $fs-sm;
  font-weight: $fw-semibold;
}

.confirm-receiver {
  margin-bottom: 16rpx;
  padding: 20rpx 24rpx;
  min-height: 112rpx;
}

.confirm-receiver__head {
  display: flex;
  gap: 12rpx;
  align-items: flex-start;
}

.confirm-receiver__main {
  flex: 1;
  min-width: 0;
}

.confirm-receiver__store {
  font-size: 30rpx;
  font-weight: $fw-semibold;
  color: $text-1;
}

.confirm-receiver__meta {
  margin-top: 6rpx;
  display: flex;
  flex-wrap: wrap;
  gap: 12rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.confirm-receiver__address {
  margin-top: 4rpx;
  font-size: $fs-sm;
  color: $text-3;
  line-height: 1.5;
}

.confirm-receiver__edit-btn {
  flex-shrink: 0;
  min-height: $hit-min;
  display: flex;
  align-items: center;
  justify-content: flex-end;
  padding-left: 12rpx;
  font-size: $fs-sm;
  color: $brand-600;
}

.confirm-receiver__edit {
  margin-top: 12rpx;
}

.confirm-input {
  height: $hit-min;
  padding: 0 16rpx;
  border-radius: $r-sm;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  font-size: $fs-sm;
  color: $text-1;
  margin-bottom: 10rpx;
}

.confirm-textarea {
  width: 100%;
  min-height: 88rpx;
  padding: 14rpx 16rpx;
  border-radius: $r-sm;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  font-size: $fs-sm;
  color: $text-1;
  margin-bottom: 10rpx;
  box-sizing: border-box;
}

.confirm-receiver__edit-actions {
  display: flex;
  justify-content: flex-end;
}

.confirm-receiver__save {
  min-height: $hit-min;
  min-width: 120rpx;
  padding: 0 32rpx;
  border-radius: $r-full;
  background: $brand-600;
  color: $gray-0;
  font-size: $fs-sm;
  display: inline-flex;
  align-items: center;
}

.confirm-error-card {
  margin-bottom: 16rpx;
}

.confirm-error-card__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $danger-700;
  margin-bottom: 8rpx;
}

.confirm-error-card__msg {
  font-size: $fs-base;
  color: $text-3;
  line-height: 1.6;
}

.confirm-error-card__actions {
  display: flex;
  gap: 16rpx;
  margin-top: 20rpx;
  flex-wrap: wrap;
}

.confirm-error-card__btn {
  flex: 1;
  min-width: 260rpx;
  height: $hit-min;
}

.confirm-goods {
  margin-bottom: 16rpx;
}

.confirm-section-title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 12rpx;
}

.confirm-section-title--plain {
  margin-bottom: 0;
}

.confirm-section-head {
  margin: 8rpx 0 12rpx;
}

.confirm-line {
  display: flex;
  align-items: center;
  gap: 12rpx;
  min-height: 72rpx;
  padding: 12rpx 0;
  border-bottom: 2rpx solid $border-subtle;
}

.confirm-line--gift {
  background: $promo-50;
  border-radius: $r-sm;
  padding-left: 12rpx;
  padding-right: 12rpx;
  border-bottom-color: transparent;
  margin-bottom: 4rpx;
}

.confirm-line__main {
  flex: 1;
  min-width: 0;
}

.confirm-line__name-row {
  display: flex;
  align-items: center;
  gap: 8rpx;
  min-width: 0;
}

.confirm-line__gift-badge {
  flex-shrink: 0;
}

.confirm-line__name {
  font-size: $fs-base;
  color: $text-1;
  min-width: 0;
}

.confirm-line__sub {
  margin-top: 2rpx;
  font-size: $fs-aux;
  color: $text-4;
}

.confirm-line__qty {
  width: 80rpx;
  flex-shrink: 0;
  text-align: right;
  font-size: 26rpx;
  color: $text-3;
}

.confirm-line__amount {
  width: 128rpx;
  flex-shrink: 0;
  text-align: right;
  font-size: 30rpx;
  font-weight: $fw-semibold;
  color: $gray-900;
}

.confirm-expand {
  min-height: $hit-min;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: $fs-sm;
  color: $brand-600;
}

.confirm-summary {
  margin-top: 8rpx;
  padding-top: 16rpx;
  border-top: 2rpx solid $border-subtle;
}

.confirm-summary__row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: 48rpx;
  font-size: 26rpx;
}

.confirm-summary__label {
  color: $text-3;
}

.confirm-summary__value {
  color: $text-1;
  font-size: 28rpx;
}

.confirm-summary__total-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-top: 8rpx;
}

.confirm-summary__total-label {
  font-size: 30rpx;
  font-weight: $fw-semibold;
  color: $text-1;
}

.confirm-summary__total {
  font-size: $fs-money;
  font-weight: $fw-semibold;
  color: $gray-900;
}

.confirm-summary__hint {
  margin-top: 8rpx;
  font-size: $fs-aux;
  color: $text-4;
  line-height: 1.5;
}

.confirm-block {
  margin-bottom: 16rpx;
}

.confirm-delivery {
  display: flex;
  gap: 12rpx;
}

.confirm-delivery__item {
  flex: 1;
  min-height: $hit-min;
  padding: 14rpx 12rpx;
  border-radius: $r-md;
  border: 2rpx solid $border-subtle;
  background: $bg-surface;
  display: flex;
  flex-direction: column;
  justify-content: center;
}

.confirm-delivery__item.is-active {
  border-color: $brand-600;
  background: $brand-50;
}

.confirm-delivery__label {
  font-size: $fs-sm;
  font-weight: $fw-semibold;
  color: $text-1;
}

.confirm-delivery__desc {
  margin-top: 4rpx;
  font-size: 20rpx;
  color: $text-4;
  line-height: 1.35;
}

.settle-card {
  position: relative;
  min-height: 176rpx;
  padding: 24rpx;
  border-radius: $r-lg;
  border: 2rpx solid $border-subtle;
  background: $bg-surface;
  margin-bottom: 16rpx;
  box-sizing: border-box;
}

.settle-card.is-selected {
  border: 4rpx solid $brand-600;
  background: $brand-50;
}

.settle-card.is-disabled {
  opacity: 0.5;
}

.settle-card__top {
  display: flex;
  align-items: center;
  gap: 12rpx;
  flex-wrap: wrap;
}

.settle-radio {
  width: 40rpx;
  height: 40rpx;
  border-radius: $r-full;
  border: 2rpx solid $border-strong;
  background: $bg-surface;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.settle-radio.is-checked {
  border-color: $brand-600;
  background: $brand-600;
}

.settle-radio__tick {
  color: $gray-0;
  font-size: 24rpx;
  font-weight: $fw-bold;
  line-height: 1;
}

.settle-card__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
}

.settle-card__tag {
  margin-left: auto;
  padding: 6rpx 14rpx;
  border-radius: $r-full;
  font-size: $fs-aux;
  font-weight: $fw-medium;
}

.settle-card__tag--cash {
  background: $brand-100;
  color: $brand-700;
}

.settle-card__tag--credit {
  background: $amber-50;
  color: $amber-700;
  border: 2rpx solid $amber-200;
}

.settle-card__badge {
  margin-left: 8rpx;
}

.settle-card__desc {
  margin-top: 10rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.settle-card__sub {
  margin-top: 4rpx;
  font-size: $fs-aux;
  color: $text-4;
}

.settle-card__channels {
  display: flex;
  flex-wrap: wrap;
  gap: 12rpx;
  margin-top: 14rpx;
}

.settle-chip {
  min-height: $hit-min;
  padding: 0 24rpx;
  display: inline-flex;
  align-items: center;
  border-radius: $r-full;
  border: 2rpx solid $border-subtle;
  background: $bg-surface;
  font-size: $fs-sm;
  color: $text-3;
  display: inline-flex;
  align-items: center;
}

.settle-chip.is-active {
  border-color: $brand-600;
  color: $brand-700;
  background: $brand-50;
  font-weight: $fw-semibold;
}

.credit-numbers {
  margin-top: 12rpx;
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 8rpx;
}

.credit-numbers__label {
  font-size: $fs-sm;
  color: $text-3;
}

.credit-numbers__available {
  font-size: 32rpx;
  font-weight: $fw-semibold;
  color: $gray-900;
}

.credit-numbers__total {
  font-size: $fs-aux;
  color: $text-4;
}

.credit-bar {
  margin-top: 8rpx;
  height: 8rpx;
  border-radius: 4rpx;
  background: $gray-200;
  overflow: hidden;
}

.credit-bar__fill {
  height: 8rpx;
  border-radius: 4rpx;
  background: $brand-600;
}

.credit-bar__fill--warning {
  background: $warning-500;
}

.credit-bar__fill--danger {
  background: $danger-500;
}

.credit-occupy {
  margin-top: 10rpx;
  font-size: 26rpx;
  color: $text-3;
}

.credit-occupy__num {
  color: $text-1;
  font-weight: $fw-semibold;
}

.credit-occupy__negative {
  color: $danger-500;
}

.credit-used {
  margin-top: 4rpx;
  font-size: $fs-aux;
  color: $text-4;
}

.credit-empty {
  margin-top: 12rpx;
  font-size: $fs-sm;
  color: $text-4;
}

.credit-risk {
  margin-top: 10rpx;
  font-size: $fs-aux;
  color: $amber-700;
}

.credit-reason {
  margin-top: 6rpx;
  font-size: $fs-sm;
  color: $danger-700;
  line-height: 1.5;
}

.confirm-bottom {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16rpx;
}

.confirm-bottom__summary {
  display: flex;
  align-items: baseline;
  gap: 8rpx;
  flex: 1;
  min-width: 0;
}

.confirm-bottom__label {
  font-size: $fs-sm;
  color: $text-4;
}

.confirm-bottom__amount {
  font-size: $fs-money;
  font-weight: $fw-semibold;
  color: $gray-900;
}

.confirm-bottom__submit {
  width: 320rpx;
  height: $hit-min;
  flex-shrink: 0;
}

.conflict-mask {
  position: fixed;
  left: 0;
  right: 0;
  top: 0;
  bottom: 0;
  z-index: 900;
  background: rgba($gray-900, 0.55);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 32rpx;
}

.conflict-dialog {
  width: 622rpx;
  max-width: 100%;
  max-height: 86vh;
  overflow-y: auto;
  background: $bg-surface;
  border-radius: $r-xl;
  box-shadow: $shadow-lg;
  padding: 36rpx 28rpx 28rpx;
  box-sizing: border-box;
}

.conflict-dialog__icon {
  width: 64rpx;
  height: 64rpx;
  margin: 0 auto;
  border-radius: $r-full;
  background: $warning-50;
  border: 2rpx solid $amber-200;
  display: flex;
  align-items: center;
  justify-content: center;
}

.conflict-dialog__icon-text {
  color: $warning-500;
  font-size: 40rpx;
  font-weight: $fw-bold;
}

.conflict-dialog__title {
  margin-top: 12rpx;
  text-align: center;
  font-size: 36rpx;
  font-weight: $fw-semibold;
  color: $text-1;
}

.conflict-dialog__desc {
  margin-top: 8rpx;
  text-align: center;
  font-size: 26rpx;
  color: $text-3;
  line-height: 1.5;
}

.conflict-table {
  margin-top: 20rpx;
  border: 2rpx solid $border-subtle;
  border-radius: $r-md;
  overflow: hidden;
}

.conflict-table__head,
.conflict-table__row {
  display: flex;
  align-items: center;
  gap: 8rpx;
  padding: 12rpx 16rpx;
}

.conflict-table__head {
  background: $gray-50;
  border-bottom: 2rpx solid $border-subtle;
}

.conflict-table__head .conflict-table__col {
  color: $text-4;
  font-size: $fs-aux;
}

.conflict-table__body {
  max-height: 360rpx;
}

.conflict-table__row {
  border-bottom: 2rpx solid $border-subtle;
  min-height: 64rpx;
}

.conflict-table__row:last-child {
  border-bottom: 0;
}

.conflict-table__col {
  font-size: $fs-aux;
  color: $text-4;
}

.conflict-table__col--name {
  flex: 1;
  min-width: 0;
  font-size: $fs-sm;
  color: $text-1;
}

.conflict-table__col--price {
  width: 120rpx;
  text-align: right;
  flex-shrink: 0;
}

.conflict-table__old {
  width: 120rpx;
  text-align: right;
  flex-shrink: 0;
  font-size: 28rpx;
  color: $text-disabled;
  text-decoration: line-through;
}

.conflict-table__new {
  width: 120rpx;
  text-align: right;
  flex-shrink: 0;
  font-size: 32rpx;
  font-weight: $fw-semibold;
}

.conflict-table__new--up {
  color: $danger-500;
}

.conflict-table__new--down {
  color: $success-500;
}

.conflict-table__new--same {
  color: $text-3;
}

.conflict-table__unavailable {
  width: 120rpx;
  text-align: right;
  flex-shrink: 0;
  font-size: $fs-sm;
  color: $danger-700;
}

.conflict-total {
  margin-top: 16rpx;
  display: flex;
  align-items: baseline;
  justify-content: center;
  gap: 12rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.conflict-total__new {
  color: $danger-500;
  font-size: 32rpx;
  font-weight: $fw-semibold;
}

.conflict-actions {
  display: flex;
  gap: 16rpx;
  margin-top: 24rpx;
}

.conflict-btn {
  flex: 1;
  height: $hit-min;
  border-radius: $r-md;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: $fs-base;
  font-weight: $fw-semibold;
}

.conflict-btn--ghost {
  background: $brand-50;
  color: $brand-700;
  border: 2rpx solid $brand-200;
}

.conflict-btn--primary {
  background: $brand-600;
  color: $gray-0;
  box-shadow: $shadow-brand;
}
.confirm-summary__hint--danger {
  color: $danger-700;
}
</style>
