<script setup lang="ts">
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getStoreOrder, cancelStoreOrder, confirmStoreOrderReceive, confirmStoreCreditOrder, reorderStoreOrder } from '@/api/order'
import type { OrderDetailVo } from '@/types/order'
import { useAuthStore } from '@/stores/auth'
import { useCartStore } from '@/stores/cart'
import {
  DELIVERY_TYPE,
  OFFLINE_VERIFY_STATUS,
  ORDER_ITEM_TYPE,
  ORDER_SOURCE,
  ORDER_STATUS,
  PAY_CHANNEL,
  SETTLEMENT_TYPE
} from '@/constants/enums'
import { compareMoney, maskPhone } from '@/utils/money'
import { statusLabel } from '@/utils/labels'
import { ApiError } from '@/utils/request'
import StatusBadge from '@/components/StatusBadge.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const cart = useCartStore()

const orderId = ref('')
const shareToken = ref('')
const loading = ref(true)
const loadError = ref('')
const acting = ref(false)
const order = ref<OrderDetailVo | null>(null)
const shareTokenInput = ref('')

const SHIPPED_STATUS = new Set<string>([
  ORDER_STATUS.SHIPPED,
  ORDER_STATUS.RECEIVED,
  ORDER_STATUS.COMPLETED
])
const RETURN_ELIGIBLE = new Set<string>([
  ORDER_STATUS.PAID_WAIT_PICK,
  ORDER_STATUS.PICKING,
  ORDER_STATUS.SHIPPED,
  ORDER_STATUS.RECEIVED,
  ORDER_STATUS.COMPLETED
])

const isOwner = () => auth.isOwner

function deliveryLabel(value: string): string {
  if (value === DELIVERY_TYPE.OWN_DELIVERY) return '自有货车配送'
  if (value === DELIVERY_TYPE.THIRD_PARTY_LOGISTICS) return '第三方物流'
  if (value === DELIVERY_TYPE.STORE_PICKUP) return '门店到仓自提'
  return value
}

function sourceLabel(value: string): string {
  return value === ORDER_SOURCE.ASSISTED
    ? '业务员代下单'
    : value === ORDER_SOURCE.SELF
      ? '自助下单'
      : value
}

function payChannelLabel(value: string | null): string {
  if (!value) return '—'
  if (value === PAY_CHANNEL.WECHAT_JSAPI) return '微信小程序支付'
  if (value === PAY_CHANNEL.WECHAT_APP) return '微信 App 支付'
  if (value === PAY_CHANNEL.ALIPAY_APP) return '支付宝 App 支付'
  if (value === PAY_CHANNEL.OFFLINE_TRANSFER) return '对公转账'
  return value
}

async function loadOrder(): Promise<void> {
  if (!orderId.value) return
  loading.value = true
  loadError.value = ''
  try {
    await auth.ensureReady()
    order.value = await getStoreOrder(orderId.value, true)
  } catch (err) {
    const apiErr = err as ApiError
    loadError.value = apiErr?.message || '加载订单失败'
    order.value = null
  } finally {
    loading.value = false
  }
}

onLoad((options) => {
  orderId.value = String(options?.id ?? '')
  shareToken.value = String(options?.shareToken ?? '')
  shareTokenInput.value = shareToken.value
  if (!orderId.value) {
    loading.value = false
    loadError.value = '缺少订单参数'
    return
  }
  void loadOrder()
})

function handlePrivacyAccepted(): void {
  void loadOrder()
}

function goPayment(): void {
  if (!order.value) return
  uni.navigateTo({ url: `/subpkg-biz/payment?id=${encodeURIComponent(String(order.value.id))}` })
}

function goReturnCreate(): void {
  if (!order.value) return
  uni.navigateTo({ url: `/subpkg-biz/return-create?orderId=${encodeURIComponent(String(order.value.id))}` })
}

function goReturnList(): void {
  uni.navigateTo({ url: '/subpkg-biz/return-list' })
}

function goCredit(): void {
  uni.navigateTo({ url: '/subpkg-biz/credit' })
}

async function doCancel(): Promise<void> {
  if (!order.value || acting.value) return
  acting.value = true
  try {
    await cancelStoreOrder(order.value.id, true)
    uni.showToast({ title: '订单已取消', icon: 'none' })
    await loadOrder()
  } catch (err) {
    const apiErr = err as ApiError
    uni.showToast({ title: apiErr?.message || '取消订单失败', icon: 'none', duration: 3000 })
  } finally {
    acting.value = false
  }
}

function handleCancel(): void {
  if (!order.value) return
  const isInstantRefund = order.value.status === ORDER_STATUS.PAID_WAIT_PICK
  uni.showModal({
    title: isInstantRefund ? '申请自助秒退' : '取消订单',
    content: isInstantRefund
      ? '确认申请退款并取消订单？退款将按原支付渠道退回（赊销订单释放授信额度），请留意订单状态。'
      : '确认取消当前订单？',
    confirmText: isInstantRefund ? '确认秒退' : '确认取消',
    success: (res) => {
      if (res.confirm) void doCancel()
    }
  })
}

async function doConfirmCredit(): Promise<void> {
  if (!order.value || acting.value) return
  const token = shareTokenInput.value.trim()
  if (!token) {
    uni.showToast({ title: '请输入业务员提供的确认令牌（shareToken）', icon: 'none' })
    return
  }
  acting.value = true
  try {
    await confirmStoreCreditOrder(order.value.id, token, true)
    uni.showToast({ title: '已确认赊销下单', icon: 'none' })
    await loadOrder()
  } catch (err) {
    const apiErr = err as ApiError
    uni.showToast({ title: apiErr?.message || '确认赊销失败', icon: 'none', duration: 3000 })
  } finally {
    acting.value = false
  }
}

async function handleConfirmReceive(): Promise<void> {
  if (!order.value || acting.value) return
  acting.value = true
  try {
    await confirmStoreOrderReceive(order.value.id)
    uni.showToast({ title: '已确认收货', icon: 'none' })
    await loadOrder()
  } catch (err) {
    const apiErr = err as ApiError
    uni.showToast({ title: apiErr?.message || '确认收货失败', icon: 'none' })
  } finally {
    acting.value = false
  }
}

async function handleReorder(): Promise<void> {
  if (!order.value || acting.value) return
  acting.value = true
  try {
    const result = await reorderStoreOrder(order.value.id, true)
    await cart.fetchCart(true)
    if (result.cartSkuIds.length === 0) {
      uni.showToast({ title: '订单商品均已下架或不可购买', icon: 'none' })
      return
    }
    uni.showModal({
      title: '已加入购物车',
      content: `已按当前实时价格加入购物车${result.skippedSkuIds.length ? `（跳过 ${result.skippedSkuIds.length} 个失效商品）` : ''}`,
      confirmText: '去购物车',
      cancelText: '继续查看',
      success: (res) => {
        if (res.confirm) uni.navigateTo({ url: '/pages/cart/index' })
      }
    })
  } catch (err) {
    const apiErr = err as ApiError
    if (apiErr?.message) uni.showToast({ title: apiErr.message, icon: 'none' })
  } finally {
    acting.value = false
  }
}

const isOfflineVerified = (o: OrderDetailVo): boolean =>
  o.payChannel === PAY_CHANNEL.OFFLINE_TRANSFER && o.offlineVerifyStatus === OFFLINE_VERIFY_STATUS.VERIFIED

const canSelfRefund = (o: OrderDetailVo): boolean =>
  isOwner() && o.status === ORDER_STATUS.PAID_WAIT_PICK && !isOfflineVerified(o)

const canCancel = (o: OrderDetailVo): boolean => {
  if (!isOwner()) return false
  if (o.status === ORDER_STATUS.WAIT_PAY) {
    return !(
      o.payChannel === PAY_CHANNEL.OFFLINE_TRANSFER &&
      o.offlineVerifyStatus === OFFLINE_VERIFY_STATUS.WAIT_VERIFY
    )
  }
  if (o.status === ORDER_STATUS.WAIT_OWNER_CONFIRM) return true
  if (o.status === ORDER_STATUS.PAID_WAIT_PICK) {
    if (isOfflineVerified(o)) return false
    return true
  }
  return false
}

const showWaitOwnerConfirm = (o: OrderDetailVo): boolean =>
  o.status === ORDER_STATUS.WAIT_OWNER_CONFIRM &&
  o.settlementType === SETTLEMENT_TYPE.CREDIT &&
  o.source === ORDER_SOURCE.ASSISTED

const isCreditUnshipped = (o: OrderDetailVo): boolean =>
  o.settlementType === SETTLEMENT_TYPE.CREDIT &&
  (o.status === ORDER_STATUS.PAID_WAIT_PICK || o.status === ORDER_STATUS.PICKING)

const showReturnEntry = (o: OrderDetailVo): boolean => {
  if (isCreditUnshipped(o)) return false
  if (o.settlementType === SETTLEMENT_TYPE.CREDIT) return SHIPPED_STATUS.has(o.status)
  return RETURN_ELIGIBLE.has(o.status)
}
</script>

<template>
  <view class="page order-detail-page">
    <view v-if="loading" class="order-detail-loading">
      <view class="skeleton order-detail-skeleton" />
      <view class="skeleton order-detail-skeleton order-detail-skeleton--short" />
    </view>

    <view v-else-if="loadError || !order" class="empty-state">
      <view class="empty-state__icon">!</view>
      <view class="muted">{{ loadError || '订单不存在' }}</view>
      <view class="btn-ghost order-detail-empty-btn" @tap="loadOrder">
        <text>重新加载</text>
      </view>
    </view>

    <template v-else>
      <view class="card order-hero">
        <view class="order-hero__top">
          <text class="order-hero__title">订单 {{ order.orderNo }}</text>
          <StatusBadge :status="order.status" :label="statusLabel(order.status)" />
        </view>
        <view class="order-hero__meta">
          <text>{{ sourceLabel(order.source) }}</text>
          <text>·</text>
          <text>{{ order.settlementType === SETTLEMENT_TYPE.CREDIT ? '月结赊销' : '现结' }}</text>
          <text>·</text>
          <text>{{ deliveryLabel(order.deliveryType) }}</text>
        </view>
        <view v-if="order.status === ORDER_STATUS.WAIT_PAY" class="order-hero__hint">
          订单待付款，请前往收银台完成支付；对公转账需上传回单并等待财务核销。
        </view>
        <view v-else-if="order.status === ORDER_STATUS.WAIT_OWNER_CONFIRM" class="order-hero__hint">
          该订单为业务员代下单赊销单，需门店主账号（OWNER）使用确认令牌确认后生效。
        </view>
        <view v-else-if="order.status === ORDER_STATUS.PAID_WAIT_PICK" class="order-hero__hint">
          已支付/已冻结授信额度，等待仓库配货。{{
            isOfflineVerified(order)
              ? '对公转账已核销，如需退款请申请售后。'
              : isOwner()
                ? '门店主账号可申请自助秒退。'
                : '仅门店主账号（OWNER）可申请自助秒退。'
          }}
        </view>
      </view>

      <!-- 模式 A 待确认赊销单确认卡 -->
      <view v-if="showWaitOwnerConfirm(order)" class="card confirm-credit-card">
        <view class="confirm-credit-card__title">代下单赊销确认</view>
        <template v-if="isOwner()">
          <view class="muted confirm-credit-card__desc">
            请向业务员获取分享确认令牌（shareToken），确认后系统将冻结相应授信额度并进入待配货。
          </view>
          <input
            v-model="shareTokenInput"
            class="confirm-credit-card__input"
            maxlength="128"
            placeholder="请输入分享确认令牌 shareToken"
          />
          <view class="btn-primary confirm-credit-card__btn" :class="{ 'is-disabled': acting }" @tap="doConfirmCredit">
            <text>{{ acting ? '确认中…' : '确认赊销下单' }}</text>
          </view>
        </template>
        <view v-else class="confirm-credit-card__disabled">
          仅门店主账号（OWNER）可确认赊销订单；当前账号为店员（STAFF），请通知店主确认。
        </view>
      </view>

      <!-- 商品明细 -->
      <view class="card order-items">
        <view class="order-detail-section-title">商品明细</view>
        <view
          v-for="item in order.items"
          :key="String(item.id)"
          class="order-item"
          :class="{ 'order-item--gift': item.itemType === ORDER_ITEM_TYPE.GIFT }"
        >
          <view class="order-item__main">
            <view class="order-item__name-row">
              <text v-if="item.itemType === ORDER_ITEM_TYPE.GIFT" class="badge-gift order-item__gift">赠</text>
              <text class="order-item__name ellipsis">{{ item.skuName }}</text>
            </view>
            <view class="order-item__sub">
              <text v-if="item.itemType === ORDER_ITEM_TYPE.GIFT">满赠赠品</text>
              <text v-else class="num">¥{{ item.unitPrice }}/箱</text>
              <text v-if="item.spec"> · {{ item.spec }}</text>
            </view>
          </view>
          <view class="order-item__qty num">×{{ item.qty }}</view>
          <view class="order-item__amount num">¥{{ item.lineAmount }}</view>
        </view>
      </view>

      <!-- 金额 -->
      <view class="card order-amounts">
        <view class="order-amounts__row">
          <text>商品合计</text>
          <text class="num">¥{{ order.goodsAmount }}</text>
        </view>
        <view class="order-amounts__row">
          <text>运费</text>
          <text class="num">¥{{ order.freightAmount }}</text>
        </view>
        <view class="order-amounts__row">
          <text>赠品参考金额</text>
          <text class="num">¥{{ order.giftRefAmount }}</text>
        </view>
        <view class="order-amounts__row order-amounts__row--total">
          <text>应付总额</text>
          <text class="num-money order-amounts__total">¥{{ order.totalAmount }}</text>
        </view>
        <view class="order-amounts__row">
          <text>已付金额</text>
          <text class="num">¥{{ order.paidAmount }}</text>
        </view>
        <view v-if="compareMoney(order.refundedAmount, '0.00') === 1" class="order-amounts__row">
          <text>已退金额</text>
          <text class="num">¥{{ order.refundedAmount }}</text>
        </view>
        <view v-if="order.settlementType === SETTLEMENT_TYPE.CREDIT" class="order-amounts__row">
          <text>授信冻结金额</text>
          <text class="num">¥{{ order.creditFrozenAmount }}</text>
        </view>
        <view class="order-amounts__row">
          <text>支付渠道</text>
          <text>{{ payChannelLabel(order.payChannel) }}{{ order.offlineVerifyStatus ? `（${statusLabel(order.offlineVerifyStatus)}）` : '' }}</text>
        </view>
      </view>

      <!-- 配送与收货 -->
      <view class="card order-info">
        <view class="order-detail-section-title">配送与收货信息</view>
        <view class="order-info__row">
          <text class="order-info__label">配送方式</text>
          <text class="order-info__value">{{ deliveryLabel(order.deliveryType) }}</text>
        </view>
        <view v-if="order.logisticsNo" class="order-info__row">
          <text class="order-info__label">物流单号</text>
          <text class="order-info__value num">{{ order.logisticsNo }}</text>
        </view>
        <view v-if="order.driverName" class="order-info__row">
          <text class="order-info__label">配送司机</text>
          <text class="order-info__value">{{ order.driverName }}{{ order.driverPlate ? ` · ${order.driverPlate}` : '' }}</text>
        </view>
        <view v-if="order.receiverName" class="order-info__row">
          <text class="order-info__label">收货人</text>
          <text class="order-info__value">{{ order.receiverName }} {{ maskPhone(order.receiverPhone) }}</text>
        </view>
        <view v-if="order.receiverAddress" class="order-info__row">
          <text class="order-info__label">收货地址</text>
          <text class="order-info__value order-info__value--wrap">{{ order.receiverAddress }}</text>
        </view>
        <view v-if="order.remark" class="order-info__row">
          <text class="order-info__label">备注</text>
          <text class="order-info__value order-info__value--wrap">{{ order.remark }}</text>
        </view>
        <view class="order-info__row">
          <text class="order-info__label">下单时间</text>
          <text class="order-info__value">{{ order.createTime || '—' }}</text>
        </view>
        <view v-if="order.payTime" class="order-info__row">
          <text class="order-info__label">支付时间</text>
          <text class="order-info__value">{{ order.payTime }}</text>
        </view>
        <view v-if="order.shippedTime" class="order-info__row">
          <text class="order-info__label">发货时间</text>
          <text class="order-info__value">{{ order.shippedTime }}</text>
        </view>
        <view v-if="order.receivedTime" class="order-info__row">
          <text class="order-info__label">收货时间</text>
          <text class="order-info__value">{{ order.receivedTime }}</text>
        </view>
        <view v-if="order.cancelReason" class="order-info__row">
          <text class="order-info__label">取消原因</text>
          <text class="order-info__value order-info__value--wrap">{{ order.cancelReason }}</text>
        </view>
      </view>

      <!-- 操作区 -->
      <view class="order-actions">
        <view v-if="showWaitOwnerConfirm(order) && isOwner()" class="btn-primary order-action" :class="{ 'is-disabled': acting }" @tap="doConfirmCredit">
          <text>确认赊销下单</text>
        </view>
        <view
          v-if="order.status === ORDER_STATUS.WAIT_PAY && order.settlementType !== SETTLEMENT_TYPE.CREDIT"
          class="btn-primary order-action"
          @tap="goPayment"
        >
          <text>去支付</text>
        </view>
        <view
          v-if="order.status === ORDER_STATUS.CANCELLED && order.settlementType === SETTLEMENT_TYPE.CREDIT"
          class="btn-ghost order-action"
          @tap="goCredit"
        >
          <text>查看授信额度</text>
        </view>
        <view v-if="canSelfRefund(order)" class="order-action order-action--danger" @tap="handleCancel">
          <text>{{ acting ? '提交中…' : '申请自助秒退' }}</text>
        </view>
        <view
          v-else-if="order.status === ORDER_STATUS.PAID_WAIT_PICK && isOfflineVerified(order)"
          class="order-action order-action--outline"
          @tap="goReturnCreate"
        >
          <text>对公已核销，申请售后</text>
        </view>
        <view
          v-else-if="order.status === ORDER_STATUS.PAID_WAIT_PICK && !isOwner()"
          class="order-action order-action--disabled"
        >
          <text>仅门店主账号（OWNER）可申请自助秒退</text>
        </view>
        <view v-if="canCancel(order) && !canSelfRefund(order)" class="order-action order-action--outline" @tap="handleCancel">
          <text>{{ acting ? '提交中…' : order.status === ORDER_STATUS.WAIT_OWNER_CONFIRM ? '取消/拒绝订单' : '取消订单' }}</text>
        </view>
        <view v-if="order.status === ORDER_STATUS.WAIT_PAY && isOwner() && order.payChannel === PAY_CHANNEL.OFFLINE_TRANSFER && order.offlineVerifyStatus === OFFLINE_VERIFY_STATUS.WAIT_VERIFY" class="order-action order-action--disabled">
          <text>对公回单待财务核销，暂不可取消</text>
        </view>
        <view
          v-if="order.status === ORDER_STATUS.SHIPPED"
          class="btn-primary order-action"
          :class="{ 'is-disabled': acting }"
          @tap="handleConfirmReceive"
        >
          <text>{{ acting ? '提交中…' : '确认收货' }}</text>
        </view>
        <view v-if="isCreditUnshipped(order)" class="order-action order-action--disabled">
          <text>
            {{
              isOwner()
                ? '赊销订单未出库，暂不可申请售后；可取消订单释放冻结额度，出库后再申请'
                : '赊销订单未出库，暂不可申请售后；请通知店主取消订单释放冻结额度'
            }}
          </text>
        </view>
        <view v-if="showReturnEntry(order)" class="btn-ghost order-action" @tap="goReturnCreate">
          <text>申请售后（退货 / 破损仅退款）</text>
        </view>
        <view v-if="showReturnEntry(order) || order.status === ORDER_STATUS.REFUNDING" class="order-action order-action--outline" @tap="goReturnList">
          <text>查看售后记录</text>
        </view>
        <view
          v-if="order.status === ORDER_STATUS.COMPLETED || order.status === ORDER_STATUS.CANCELLED || order.status === ORDER_STATUS.REFUNDED || order.status === ORDER_STATUS.RECEIVED"
          class="order-action order-action--outline"
          :class="{ 'is-disabled': acting }"
          @tap="handleReorder"
        >
          <text>{{ acting ? '处理中…' : '一键再来一单' }}</text>
        </view>
      </view>
    </template>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.order-detail-page {
  padding: 20rpx $page-pad 64rpx;
}

.order-detail-skeleton {
  height: 240rpx;
  border-radius: $r-lg;
  margin-bottom: 16rpx;
}

.order-detail-skeleton--short {
  height: 120rpx;
}

.order-detail-empty-btn {
  margin-top: 24rpx;
}

.card {
  margin-bottom: 16rpx;
}

.order-hero__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.order-hero__title {
  font-size: $fs-list;
  font-weight: $fw-semibold;
  color: $text-1;
  flex: 1;
  min-width: 0;
}

.order-hero__meta {
  margin-top: 12rpx;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.order-hero__hint {
  margin-top: 14rpx;
  padding-top: 14rpx;
  border-top: 2rpx solid $border-subtle;
  font-size: $fs-sm;
  color: $brand-700;
  line-height: 1.6;
}

.confirm-credit-card {
  border: 2rpx solid $brand-200;
  background: $brand-50;
}

.confirm-credit-card__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $brand-700;
}

.confirm-credit-card__desc {
  margin-top: 8rpx;
  line-height: 1.6;
}

.confirm-credit-card__input {
  margin-top: 16rpx;
  height: $hit-min;
  padding: 0 24rpx;
  border-radius: $r-md;
  background: $bg-surface;
  border: 2rpx solid $border-strong;
  font-size: $fs-base;
  color: $text-1;
}

.confirm-credit-card__btn {
  margin-top: 16rpx;
}

.confirm-credit-card__disabled {
  margin-top: 12rpx;
  padding: 20rpx;
  border-radius: $r-md;
  background: $amber-50;
  color: $amber-700;
  font-size: $fs-sm;
  line-height: 1.6;
}

.order-detail-section-title {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 12rpx;
}

.order-item {
  display: flex;
  align-items: center;
  gap: 12rpx;
  padding: 16rpx 0;
  border-top: 2rpx solid $border-subtle;
}

.order-item__main {
  flex: 1;
  min-width: 0;
}

.order-item__name-row {
  display: flex;
  align-items: center;
  gap: 8rpx;
}

.order-item__gift {
  flex-shrink: 0;
  height: 32rpx;
  padding: 0 8rpx;
  font-size: 20rpx;
}

.order-item__name {
  font-size: $fs-base;
  color: $text-1;
}

.order-item__sub {
  margin-top: 6rpx;
  font-size: $fs-sm;
  color: $text-4;
}

.order-item__qty {
  width: 96rpx;
  text-align: right;
  font-size: $fs-sm;
  color: $text-3;
}

.order-item__amount {
  width: 150rpx;
  text-align: right;
  font-size: $fs-base;
  color: $text-1;
  font-weight: $fw-medium;
}

.order-amounts__row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16rpx;
  min-height: 64rpx;
  font-size: $fs-base;
  color: $text-3;
}

.order-amounts__row--total {
  border-top: 2rpx solid $border-subtle;
  margin-top: 8rpx;
  padding-top: 12rpx;
}

.order-amounts__row--total > text:first-child {
  color: $text-1;
  font-weight: $fw-semibold;
}

.order-amounts__total {
  font-size: $fs-card-title;
  color: $text-1;
}

.order-info__row {
  display: flex;
  align-items: flex-start;
  gap: 20rpx;
  padding: 12rpx 0;
  border-top: 2rpx solid $border-subtle;
  font-size: $fs-base;
}

.order-info__label {
  width: 150rpx;
  flex-shrink: 0;
  color: $text-4;
  font-size: $fs-sm;
}

.order-info__value {
  flex: 1;
  color: $text-1;
  word-break: break-all;
}

.order-actions {
  margin-top: 24rpx;
  display: flex;
  flex-direction: column;
  gap: 16rpx;
}

.order-action {
  min-height: $hit-min;
  border-radius: $r-md;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: $fs-base;
  font-weight: $fw-semibold;
}

.order-action--danger {
  background: $danger-50;
  border: 2rpx solid $danger-200;
  color: $danger-700;
}

.order-action--outline {
  background: $bg-surface;
  border: 2rpx solid $border-strong;
  color: $text-2;
}

.order-action--disabled {
  background: $gray-100;
  color: $text-4;
  font-weight: $fw-regular;
}

.order-action.is-disabled {
  opacity: 0.6;
}
</style>
