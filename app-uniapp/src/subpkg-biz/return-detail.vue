<script setup lang="ts">
import { ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import { getStoreReturn, cancelStoreReturn, listStoreReturns } from '@/api/return'
import type { ReturnOrderVo } from '@/types/return'
import { useAuthStore } from '@/stores/auth'
import { GIFT_REFUND_MODE, ORDER_ITEM_TYPE, RETURN_STATUS, RETURN_TYPE } from '@/constants/enums'
import { compareMoney } from '@/utils/money'
import { statusLabel } from '@/utils/labels'
import { ApiError } from '@/utils/request'
import StatusBadge from '@/components/StatusBadge.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const returnId = ref('')
const loading = ref(true)
const loadError = ref('')
const detail = ref<ReturnOrderVo | null>(null)
const acting = ref(false)
const relatedList = ref<ReturnOrderVo[]>([])

function returnStatusLabel(status: string): string {
  if (status === RETURN_STATUS.PENDING) return '待审核'
  if (status === RETURN_STATUS.APPROVED) return '已通过'
  if (status === RETURN_STATUS.GOODS_RECEIVED) return '已收货'
  if (status === RETURN_STATUS.COMPLETED) return '已完成'
  if (status === RETURN_STATUS.REJECTED) return '已驳回'
  if (status === RETURN_STATUS.CANCELLED) return '已撤回'
  return statusLabel(status)
}

function typeLabel(type: string): string {
  if (type === RETURN_TYPE.RETURN_GOODS) return '整箱退货'
  if (type === RETURN_TYPE.DAMAGE_REFUND) return '破损仅退款'
  return type
}

function giftModeLabel(mode: string | null): string {
  if (mode === GIFT_REFUND_MODE.RETURN_GIFT) return '退回赠品（RETURN_GIFT）'
  if (mode === GIFT_REFUND_MODE.DEDUCT_REFUND) return '赠品折价扣减（DEDUCT_REFUND）'
  return '—'
}

function isImageUrl(value: string): boolean {
  return /^https?:\/\//i.test(value)
}

async function load(): Promise<void> {
  if (!returnId.value) return
  loading.value = true
  loadError.value = ''
  try {
    await auth.ensureReady()
    detail.value = await getStoreReturn(returnId.value, true)
    relatedList.value = await listStoreReturns(undefined, true).catch(() => [])
  } catch (err) {
    const apiErr = err as ApiError
    loadError.value = apiErr?.message || '加载售后详情失败'
    detail.value = null
  } finally {
    loading.value = false
  }
}

onLoad((options) => {
  returnId.value = String(options?.id ?? '')
  if (!returnId.value) {
    loading.value = false
    loadError.value = '缺少售后单参数'
  }
})

onShow(() => {
  if (returnId.value) void load()
})

function handlePrivacyAccepted(): void {
  void load()
}

function handleCancelReturn(): void {
  if (!detail.value || acting.value) return
  uni.showModal({
    title: '撤回售后申请',
    content: '仅待审核的售后申请可撤回，确认撤回？撤回后可在订单详情重新申请。',
    confirmText: '确认撤回',
    success: (res) => {
      if (!res.confirm) return
      void (async () => {
        acting.value = true
        try {
          await cancelStoreReturn(detail.value!.id, true)
          uni.showToast({ title: '已撤回售后申请', icon: 'none' })
          await load()
        } catch (err) {
          const apiErr = err as ApiError
          uni.showToast({ title: apiErr?.message || '撤回失败', icon: 'none', duration: 3000 })
          await load()
        } finally {
          acting.value = false
        }
      })()
    }
  })
}

function goOrderDetail(): void {
  if (!detail.value) return
  uni.navigateTo({ url: `/subpkg-biz/order-detail?id=${encodeURIComponent(String(detail.value.orderId))}` })
}
</script>

<template>
  <view class="page return-detail-page">
    <view v-if="loading && !detail" class="return-detail-loading">
      <view class="skeleton return-detail-skeleton" />
    </view>

    <view v-else-if="loadError || !detail" class="empty-state">
      <view class="empty-state__icon">!</view>
      <view class="muted">{{ loadError || '售后单不存在' }}</view>
      <view class="btn-ghost return-detail-empty-btn" @tap="load">
        <text>重新加载</text>
      </view>
    </view>

    <template v-else>
      <view class="card return-hero">
        <view class="return-hero__head">
          <text class="return-hero__no num ellipsis">售后单 {{ detail.returnNo }}</text>
          <StatusBadge :status="detail.status" :label="returnStatusLabel(detail.status)" />
        </view>
        <view class="return-hero__meta">
          <text>{{ typeLabel(detail.returnType) }}</text>
          <text>·</text>
          <text>{{ returnStatusLabel(detail.status) }}</text>
          <text v-if="detail.wholeOrder">· 整单全退</text>
        </view>
        <view class="return-hero__hint">
          <text v-if="detail.status === RETURN_STATUS.PENDING">
            申请审核中，门店可在审核前撤回；审核通过后按类型进入退货收货或直接退款流程。
          </text>
          <text v-else-if="detail.status === RETURN_STATUS.APPROVED">
            审核已通过{{ detail.returnType === RETURN_TYPE.RETURN_GOODS ? '，请将退货商品交回仓库，仓库确认收货后完成退款。' : '，退款处理中，请留意账户/原支付渠道到账。' }}
          </text>
          <text v-else-if="detail.status === RETURN_STATUS.GOODS_RECEIVED">
            仓库已确认收货，退款处理中。
          </text>
          <text v-else-if="detail.status === RETURN_STATUS.COMPLETED">
            售后已完成，退款与赠品处理已按规则结算。
          </text>
          <text v-else-if="detail.status === RETURN_STATUS.REJECTED">
            售后申请已被驳回{{ detail.auditRemark ? `：${detail.auditRemark}` : '' }}。
          </text>
          <text v-else>售后申请已撤回。</text>
        </view>
      </view>

      <!-- 赠品欠款提示 -->
      <view
        v-if="compareMoney(detail.giftDebtAmount, '0.00') === 1 || detail.giftDebts.length > 0"
        class="card return-debt-card"
      >
        <view class="return-debt-card__title">赠品欠款提示</view>
        <view class="return-debt-card__amount">
          赠品欠款金额：<text class="num">¥{{ detail.giftDebtAmount }}</text>
        </view>
        <view class="muted return-debt-card__desc">
          退货后未达满赠门槛将形成赠品欠款，平台将按规则从退款/授信/预存中抵扣或由门店补缴。
        </view>
        <view v-for="debt in detail.giftDebts" :key="String(debt.id)" class="return-debt-row">
          <view class="return-debt-row__main">
            <text>欠款 ¥{{ debt.debtAmount }} · 已处理 ¥{{ debt.paidAmount }}</text>
            <text class="muted">{{ debt.remark || debt.status }}</text>
          </view>
          <StatusBadge :status="debt.status" :label="statusLabel(debt.status)" />
        </view>
      </view>

      <!-- 金额 -->
      <view class="card return-amounts">
        <view class="return-amounts__title">金额明细（以后端重算为准）</view>
        <view class="return-amounts__row">
          <text>货款退款</text>
          <text class="num">¥{{ detail.goodsRefundAmount }}</text>
        </view>
        <view class="return-amounts__row">
          <text>运费退款{{ detail.wholeOrder ? '（整单退货）' : '（部分退货不退运费）' }}</text>
          <text class="num">¥{{ detail.freightRefundAmount }}</text>
        </view>
        <view class="return-amounts__row">
          <text>赠品扣减金额</text>
          <text class="num">¥{{ detail.giftDeductAmount }}</text>
        </view>
        <view class="return-amounts__row return-amounts__row--total">
          <text>实际退款金额</text>
          <text class="num-money return-amounts__total">¥{{ detail.actualRefundAmount }}</text>
        </view>
        <view class="return-amounts__row">
          <text>赠品欠款金额</text>
          <text class="num">¥{{ detail.giftDebtAmount }}</text>
        </view>
        <view class="return-amounts__row">
          <text>赠品处理方式</text>
          <text>{{ giftModeLabel(detail.giftRefundMode) }}</text>
        </view>
        <view v-if="detail.manualRefundVoucherNo" class="return-amounts__row">
          <text>线下退款凭证号</text>
          <text class="num">{{ detail.manualRefundVoucherNo }}</text>
        </view>
      </view>

      <!-- 明细 -->
      <view class="card return-items">
        <view class="return-section-title">退货/退款明细</view>
        <view v-for="item in detail.items" :key="String(item.id)" class="return-item">
          <view class="return-item__main">
            <view class="return-item__name-row">
              <text v-if="item.itemType === ORDER_ITEM_TYPE.GIFT" class="badge-gift">赠</text>
              <text class="return-item__name ellipsis">SKU {{ item.skuId }}</text>
            </view>
            <view class="return-item__sub">
              <text class="num">¥{{ item.unitPrice }}/箱</text>
              <text> × {{ item.qty }}</text>
              <text v-if="item.disposeType"> · {{ item.disposeType }}</text>
            </view>
          </view>
          <text class="return-item__amount num">¥{{ item.refundAmount }}</text>
        </view>
        <view v-if="detail.items.length === 0" class="muted return-items__empty">暂无明细</view>
      </view>

      <!-- 申请信息 -->
      <view class="card return-info">
        <view class="return-section-title">申请信息</view>
        <view class="return-info__row">
          <text class="return-info__label">关联订单</text>
          <text class="return-info__value num" @tap="goOrderDetail">{{ detail.orderId }} ›</text>
        </view>
        <view class="return-info__row">
          <text class="return-info__label">申请原因</text>
          <text class="return-info__value">{{ detail.reason || '—' }}</text>
        </view>
        <view class="return-info__row">
          <text class="return-info__label">问题描述</text>
          <text class="return-info__value return-info__value--wrap">{{ detail.description || '—' }}</text>
        </view>
        <view v-if="detail.evidenceImages.length > 0" class="return-info__row return-info__row--column">
          <text class="return-info__label">凭证照片（{{ detail.evidenceImages.length }} 张）</text>
          <view class="return-info__images">
            <template v-for="(img, index) in detail.evidenceImages" :key="index">
              <image v-if="isImageUrl(img)" class="return-info__img" :src="img" mode="aspectFill" />
              <view v-else class="return-info__img-key">
                <text class="ellipsis">凭证 {{ index + 1 }} 已上传</text>
                <text class="return-info__key-text ellipsis">{{ img }}</text>
              </view>
            </template>
          </view>
          <text class="muted return-info__image-tip">凭证对象 key 仅平台后台可预览，门店端展示上传状态与标识。</text>
        </view>
        <view class="return-info__row">
          <text class="return-info__label">提交时间</text>
          <text class="return-info__value">{{ detail.createTime || '—' }}</text>
        </view>
        <view v-if="detail.auditTime" class="return-info__row">
          <text class="return-info__label">审核时间</text>
          <text class="return-info__value">{{ detail.auditTime }}{{ detail.auditRemark ? `（${detail.auditRemark}）` : '' }}</text>
        </view>
        <view v-if="detail.receivedTime" class="return-info__row">
          <text class="return-info__label">仓库收货时间</text>
          <text class="return-info__value">{{ detail.receivedTime }}</text>
        </view>
        <view v-if="detail.completeTime" class="return-info__row">
          <text class="return-info__label">完成时间</text>
          <text class="return-info__value">{{ detail.completeTime }}</text>
        </view>
      </view>

      <view v-if="detail.status === RETURN_STATUS.PENDING" class="return-actions">
        <view class="return-action return-action--danger" :class="{ 'is-disabled': acting }" @tap="handleCancelReturn">
          <text>{{ acting ? '撤回中…' : '撤回售后申请' }}</text>
        </view>
      </view>
    </template>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.return-detail-page {
  padding: 20rpx $page-pad 64rpx;
}

.return-detail-skeleton {
  height: 260rpx;
  border-radius: $r-lg;
  margin-bottom: 16rpx;
}

.return-detail-empty-btn {
  margin-top: 24rpx;
}

.card {
  margin-bottom: 16rpx;
}

.return-hero__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.return-hero__no {
  flex: 1;
  min-width: 0;
  font-size: $fs-list;
  font-weight: $fw-semibold;
  color: $text-1;
}

.return-hero__meta {
  margin-top: 10rpx;
  display: flex;
  flex-wrap: wrap;
  gap: 8rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.return-hero__hint {
  margin-top: 14rpx;
  padding-top: 14rpx;
  border-top: 2rpx solid $border-subtle;
  font-size: $fs-sm;
  color: $brand-700;
  line-height: 1.6;
}

.return-debt-card {
  background: $danger-50;
  border: 2rpx solid $danger-200;
}

.return-debt-card__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $danger-700;
}

.return-debt-card__amount {
  margin-top: 10rpx;
  font-size: $fs-base;
  color: $danger-700;
}

.return-debt-card__desc {
  margin-top: 8rpx;
  line-height: 1.6;
}

.return-debt-row {
  margin-top: 14rpx;
  padding-top: 14rpx;
  border-top: 2rpx solid $danger-200;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.return-debt-row__main {
  display: flex;
  flex-direction: column;
  gap: 4rpx;
  font-size: $fs-sm;
  color: $text-2;
  flex: 1;
  min-width: 0;
}

.return-section-title,
.return-amounts__title {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 12rpx;
}

.return-amounts__row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16rpx;
  min-height: 60rpx;
  font-size: $fs-base;
  color: $text-3;
}

.return-amounts__row--total {
  border-top: 2rpx solid $border-subtle;
  margin-top: 8rpx;
  padding-top: 12rpx;
}

.return-amounts__row--total > text:first-child {
  color: $text-1;
  font-weight: $fw-semibold;
}

.return-amounts__total {
  font-size: $fs-card-title;
  color: $text-1;
}

.return-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
  padding: 16rpx 0;
  border-top: 2rpx solid $border-subtle;
}

.return-item__main {
  flex: 1;
  min-width: 0;
}

.return-item__name-row {
  display: flex;
  align-items: center;
  gap: 8rpx;
}

.return-item__name {
  font-size: $fs-base;
  color: $text-1;
}

.return-item__sub {
  margin-top: 6rpx;
  font-size: $fs-sm;
  color: $text-4;
}

.return-item__amount {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
}

.return-items__empty {
  padding: 16rpx 0;
}

.return-info__row {
  display: flex;
  align-items: flex-start;
  gap: 16rpx;
  padding: 12rpx 0;
  border-top: 2rpx solid $border-subtle;
  font-size: $fs-base;
}

.return-info__row--column {
  flex-direction: column;
  gap: 10rpx;
}

.return-info__label {
  width: 180rpx;
  flex-shrink: 0;
  font-size: $fs-sm;
  color: $text-4;
}

.return-info__value {
  flex: 1;
  color: $text-1;
  word-break: break-all;
}

.return-info__value--wrap {
  line-height: 1.6;
}

.return-info__images {
  display: flex;
  flex-wrap: wrap;
  gap: 12rpx;
  width: 100%;
}

.return-info__img {
  width: 160rpx;
  height: 160rpx;
  border-radius: $r-md;
  background: $gray-100;
}

.return-info__img-key {
  width: 220rpx;
  padding: 14rpx;
  border-radius: $r-md;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  display: flex;
  flex-direction: column;
  gap: 6rpx;
  font-size: $fs-aux;
  color: $text-3;
}

.return-info__key-text {
  font-size: 20rpx;
  color: $text-4;
}

.return-info__image-tip {
  line-height: 1.5;
}

.return-actions {
  margin-top: 24rpx;
}

.return-action {
  min-height: $hit-min;
  border-radius: $r-md;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: $fs-base;
  font-weight: $fw-semibold;
}

.return-action--danger {
  background: $danger-50;
  border: 2rpx solid $danger-200;
  color: $danger-700;
}

.return-action.is-disabled {
  opacity: 0.6;
}
</style>
