<script setup lang="ts">
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listStoreReturns } from '@/api/return'
import type { ReturnOrderVo } from '@/types/return'
import { useAuthStore } from '@/stores/auth'
import { GIFT_REFUND_MODE, RETURN_STATUS, RETURN_TYPE } from '@/constants/enums'
import { compareMoney } from '@/utils/money'
import { statusLabel } from '@/utils/labels'
import StatusBadge from '@/components/StatusBadge.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()

const FILTERS: Array<{ value: string; label: string }> = [
  { value: '', label: '全部' },
  { value: RETURN_STATUS.PENDING, label: '待审核' },
  { value: RETURN_STATUS.APPROVED, label: '已通过' },
  { value: RETURN_STATUS.GOODS_RECEIVED, label: '已收货' },
  { value: RETURN_STATUS.COMPLETED, label: '已完成' },
  { value: RETURN_STATUS.REJECTED, label: '已驳回' },
  { value: RETURN_STATUS.CANCELLED, label: '已撤回' }
]

const statusFilter = ref('')
const loading = ref(true)
const loadError = ref('')
const list = ref<ReturnOrderVo[]>([])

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
  if (mode === GIFT_REFUND_MODE.RETURN_GIFT) return '退回赠品'
  if (mode === GIFT_REFUND_MODE.DEDUCT_REFUND) return '赠品折价扣减'
  return '—'
}

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    await auth.ensureReady()
    list.value = await listStoreReturns(statusFilter.value || undefined, true)
  } catch (err) {
    loadError.value = err instanceof Error ? err.message : '加载售后列表失败'
    list.value = []
  } finally {
    loading.value = false
  }
}

onShow(() => {
  void load()
})

function handlePrivacyAccepted(): void {
  void load()
}

function selectFilter(value: string): void {
  if (statusFilter.value === value) return
  statusFilter.value = value
  void load()
}

function goDetail(item: ReturnOrderVo): void {
  uni.navigateTo({ url: `/subpkg-biz/return-detail?id=${encodeURIComponent(String(item.id))}` })
}

function goOrders(): void {
  uni.switchTab({ url: '/pages/order/list' })
}
</script>

<template>
  <view class="page return-list-page">
    <scroll-view scroll-x class="return-tabs" :show-scrollbar="false">
      <view class="return-tabs__inner">
        <view
          v-for="filter in FILTERS"
          :key="filter.value"
          class="return-tab"
          :class="{ 'is-active': statusFilter === filter.value }"
          @tap="selectFilter(filter.value)"
        >
          <text>{{ filter.label }}</text>
        </view>
      </view>
    </scroll-view>

    <view v-if="loading && list.length === 0" class="return-body">
      <view v-for="n in 3" :key="n" class="skeleton return-skeleton" />
    </view>

    <view v-else-if="loadError && list.length === 0" class="empty-state">
      <view class="empty-state__icon">!</view>
      <view class="muted">{{ loadError }}</view>
      <view class="btn-ghost return-empty-btn" @tap="load">
        <text>重新加载</text>
      </view>
    </view>

    <view v-else-if="list.length === 0" class="empty-state">
      <view class="empty-state__icon">售</view>
      <view class="muted">暂无售后记录，可在订单详情中申请退货或破损仅退款</view>
      <view class="btn-primary return-empty-btn" @tap="goOrders">
        <text>查看我的订单</text>
      </view>
    </view>

    <view v-else class="return-body">
      <view v-for="item in list" :key="String(item.id)" class="card return-card" @tap="goDetail(item)">
        <view class="return-card__head">
          <text class="return-card__no num ellipsis">售后单 {{ item.returnNo }}</text>
          <StatusBadge :status="item.status" :label="returnStatusLabel(item.status)" />
        </view>
        <view class="return-card__meta">
          <text>{{ typeLabel(item.returnType) }}</text>
          <text>·</text>
          <text>{{ returnStatusLabel(item.status) }}</text>
          <text v-if="item.wholeOrder">· 整单退货</text>
          <text v-if="item.giftRefundMode">· {{ giftModeLabel(item.giftRefundMode) }}</text>
        </view>
        <view class="return-card__amounts">
          <view>
            <text class="return-card__label">预计退款</text>
            <text class="return-card__value num">¥{{ item.actualRefundAmount }}</text>
          </view>
          <view v-if="compareMoney(item.giftDebtAmount, '0.00') === 1" class="return-card__debt">
            <text>赠品欠款 ¥{{ item.giftDebtAmount }}</text>
          </view>
        </view>
        <view class="return-card__foot">
          <text class="muted">{{ item.createTime || '—' }}</text>
          <text class="return-card__link">查看进度 ›</text>
        </view>
      </view>
    </view>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.return-list-page {
  padding-bottom: 48rpx;
}

.return-tabs {
  background: $bg-surface;
  border-bottom: 2rpx solid $border-subtle;
  white-space: nowrap;
}

.return-tabs__inner {
  display: inline-flex;
  padding: 0 16rpx;
}

.return-tab {
  min-height: $hit-min;
  padding: 0 20rpx;
  display: flex;
  align-items: center;
  font-size: $fs-sm;
  color: $text-3;
  position: relative;
}

.return-tab.is-active {
  color: $brand-600;
  font-weight: $fw-semibold;
}

.return-tab.is-active::after {
  content: '';
  position: absolute;
  left: 20rpx;
  right: 20rpx;
  bottom: 8rpx;
  height: 6rpx;
  border-radius: $r-full;
  background: $brand-600;
}

.return-body {
  padding: 20rpx $page-pad 0;
}

.return-skeleton {
  height: 240rpx;
  border-radius: $r-lg;
  margin-bottom: 16rpx;
}

.return-card {
  margin-bottom: 16rpx;
  border: 2rpx solid $border-subtle;
}

.return-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.return-card__no {
  flex: 1;
  min-width: 0;
  font-size: $fs-sm;
  color: $text-3;
}

.return-card__meta {
  margin-top: 12rpx;
  display: flex;
  flex-wrap: wrap;
  gap: 8rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.return-card__amounts {
  margin-top: 16rpx;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.return-card__label {
  font-size: $fs-aux;
  color: $text-4;
  margin-right: 8rpx;
}

.return-card__value {
  font-size: $fs-card-title;
  font-weight: $fw-semibold;
  color: $text-1;
}

.return-card__debt {
  padding: 8rpx 14rpx;
  border-radius: $r-xs;
  background: $danger-50;
  border: 2rpx solid $danger-200;
  color: $danger-700;
  font-size: $fs-aux;
}

.return-card__foot {
  margin-top: 14rpx;
  padding-top: 14rpx;
  border-top: 2rpx solid $border-subtle;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.return-card__link {
  font-size: $fs-sm;
  color: $brand-600;
}

.return-empty-btn {
  margin-top: 24rpx;
  min-width: 280rpx;
}
</style>
