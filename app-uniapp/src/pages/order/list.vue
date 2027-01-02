<script setup lang="ts">
import { computed, ref } from 'vue'
import { onPullDownRefresh, onReachBottom, onShow } from '@dcloudio/uni-app'
import { listStoreOrdersPage } from '@/api/order'
import type { OrderSummaryVo } from '@/types/order'
import { useAuthStore } from '@/stores/auth'
import {
  DELIVERY_TYPE,
  ORDER_SOURCE,
  ORDER_STATUS,
  SETTLEMENT_TYPE
} from '@/constants/enums'
import { statusClass, statusLabel } from '@/utils/labels'
import { consumePendingOrderStatus } from '@/utils/transfer'
import StatusBadge from '@/components/StatusBadge.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()

const TABS: Array<{ value: string; label: string }> = [
  { value: '', label: '全部' },
  { value: ORDER_STATUS.WAIT_OWNER_CONFIRM, label: '待确认' },
  { value: ORDER_STATUS.WAIT_PAY, label: '待付款' },
  { value: ORDER_STATUS.PAID_WAIT_PICK, label: '待配货' },
  { value: ORDER_STATUS.SHIPPED, label: '已发货' },
  { value: ORDER_STATUS.COMPLETED, label: '已完成' },
  { value: ORDER_STATUS.CANCELLED, label: '已取消' }
]

const activeStatus = ref('')
const orders = ref<OrderSummaryVo[]>([])
const page = ref(1)
const size = 10
const total = ref(0)
const loading = ref(false)
const loadingMore = ref(false)
const initialized = ref(false)
const errorMessage = ref('')

const hasMore = computed(() => orders.value.length < total.value)

function sourceLabel(source: string): string {
  if (source === ORDER_SOURCE.ASSISTED) return '业务员代下单'
  if (source === ORDER_SOURCE.SELF) return '自助下单'
  return source || '—'
}

function settlementLabel(value: string): string {
  return value === SETTLEMENT_TYPE.CREDIT ? '月结赊销' : '现结'
}

function deliveryLabel(value: string): string {
  if (value === DELIVERY_TYPE.OWN_DELIVERY) return '自有配送'
  if (value === DELIVERY_TYPE.THIRD_PARTY_LOGISTICS) return '第三方物流'
  if (value === DELIVERY_TYPE.STORE_PICKUP) return '门店自提'
  return value || '—'
}

async function fetchPage(reset: boolean): Promise<void> {
  if (reset) {
    if (loading.value) return
    loading.value = true
  } else {
    if (loadingMore.value || !hasMore.value) return
    loadingMore.value = true
  }
  errorMessage.value = ''
  const targetPage = reset ? 1 : page.value + 1
  try {
    await auth.ensureReady()
    const result = await listStoreOrdersPage({
      status: activeStatus.value || undefined,
      page: targetPage,
      size
    })
    if (reset) {
      orders.value = result.records
      page.value = 1
    } else {
      orders.value = [...orders.value, ...result.records]
      page.value = targetPage
    }
    total.value = result.total
    initialized.value = true
  } catch (err) {
    errorMessage.value = err instanceof Error ? err.message : '加载订单失败'
  } finally {
    loading.value = false
    loadingMore.value = false
  }
}

function selectTab(value: string): void {
  if (activeStatus.value === value) {
    return
  }
  activeStatus.value = value
  orders.value = []
  total.value = 0
  void fetchPage(true)
}

function handleReachBottom(): void {
  void fetchPage(false)
}

async function handlePullDownRefresh(): Promise<void> {
  try {
    await fetchPage(true)
  } finally {
    uni.stopPullDownRefresh()
  }
}

onReachBottom(() => {
  handleReachBottom()
})

onPullDownRefresh(() => {
  void handlePullDownRefresh()
})

onShow(() => {
  if (!auth.isLoggedIn && !auth.token) {
    uni.reLaunch({ url: '/pages/login/index' })
    return
  }
  const pending = consumePendingOrderStatus()
  if (pending !== null) {
    activeStatus.value = pending
  }
  void fetchPage(true)
})

function handlePrivacyAccepted(): void {
  void fetchPage(true)
}

function goDetail(order: OrderSummaryVo): void {
  uni.navigateTo({ url: `/subpkg-biz/order-detail?id=${encodeURIComponent(String(order.id))}` })
}

function goHome(): void {
  uni.switchTab({ url: '/pages/index/index' })
}
</script>

<template>
  <view class="page order-list-page">
    <scroll-view scroll-x class="order-tabs" :show-scrollbar="false">
      <view class="order-tabs__inner">
        <view
          v-for="tab in TABS"
          :key="tab.value"
          class="order-tab"
          :class="{ 'is-active': activeStatus === tab.value }"
          @tap="selectTab(tab.value)"
        >
          <text class="order-tab__text">{{ tab.label }}</text>
        </view>
      </view>
    </scroll-view>

    <view v-if="loading && orders.length === 0" class="order-body">
      <view v-for="n in 3" :key="n" class="skeleton order-skeleton" />
    </view>

    <view v-else-if="errorMessage && orders.length === 0" class="empty-state">
      <view class="empty-state__icon">!</view>
      <view class="muted">{{ errorMessage }}</view>
      <view class="btn-ghost order-empty-btn" @tap="fetchPage(true)">
        <text>重新加载</text>
      </view>
    </view>

    <view v-else-if="orders.length === 0" class="empty-state">
      <view class="empty-state__icon">单</view>
      <view class="muted">暂无相关订单</view>
      <view class="btn-primary order-empty-btn" @tap="goHome">
        <text>去选购商品</text>
      </view>
    </view>

    <view v-else class="order-body">
      <view
        v-for="order in orders"
        :key="String(order.id)"
        class="card order-card"
        @tap="goDetail(order)"
      >
        <view class="order-card__head">
          <text class="order-card__no num ellipsis">单号 {{ order.orderNo }}</text>
          <StatusBadge :status="order.status" :label="statusLabel(order.status)" :class="statusClass(order.status)" />
        </view>
        <view class="order-card__meta">
          <text>{{ sourceLabel(order.source) }}</text>
          <text class="order-card__dot">·</text>
          <text>{{ settlementLabel(order.settlementType) }}</text>
          <text class="order-card__dot">·</text>
          <text>{{ deliveryLabel(order.deliveryType) }}</text>
        </view>
        <view class="order-card__amount-row">
          <view class="order-card__time muted">{{ order.createTime || '—' }}</view>
          <view class="order-card__amount">
            <text class="order-card__amount-label">应付</text>
            <text class="order-card__amount-value num-money">¥{{ order.totalAmount }}</text>
          </view>
        </view>
        <view v-if="order.status === ORDER_STATUS.WAIT_OWNER_CONFIRM" class="order-card__hint">
          门店店主确认后生效，点击查看详情
        </view>
        <view v-else-if="order.status === ORDER_STATUS.WAIT_PAY" class="order-card__hint">
          待付款，点击进入收银台
        </view>
        <view v-else-if="order.status === ORDER_STATUS.SHIPPED" class="order-card__hint">
          已发货{{ order.shippedTime ? ` · ${order.shippedTime}` : '' }}
        </view>
      </view>

      <view class="order-list-foot">
        <text v-if="loadingMore" class="muted">加载中…</text>
        <text v-else-if="hasMore" class="muted">上拉加载更多（{{ orders.length }}/{{ total }}）</text>
        <text v-else class="muted">没有更多了（共 {{ total }} 单）</text>
      </view>
    </view>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.order-list-page {
  padding-bottom: 32rpx;
}

.order-tabs {
  background: $bg-surface;
  border-bottom: 2rpx solid $border-subtle;
  white-space: nowrap;
  position: sticky;
  top: var(--window-top, 0);
  z-index: 10;
}

.order-tabs__inner {
  display: inline-flex;
  padding: 0 16rpx;
}

.order-tab {
  min-height: $hit-min;
  padding: 0 24rpx;
  display: flex;
  align-items: center;
  position: relative;
}

.order-tab__text {
  font-size: $fs-base;
  color: $text-3;
}

.order-tab.is-active .order-tab__text {
  color: $brand-600;
  font-weight: $fw-semibold;
}

.order-tab.is-active::after {
  content: '';
  position: absolute;
  left: 24rpx;
  right: 24rpx;
  bottom: 8rpx;
  height: 6rpx;
  border-radius: $r-full;
  background: $brand-600;
}

.order-body {
  padding: 20rpx $page-pad 0;
}

.order-skeleton {
  height: 220rpx;
  margin-bottom: 16rpx;
  border-radius: $r-lg;
}

.order-card {
  margin-bottom: 16rpx;
  border: 2rpx solid $border-subtle;
}

.order-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.order-card__no {
  font-size: $fs-sm;
  color: $text-3;
  flex: 1;
  min-width: 0;
}

.order-card__meta {
  margin-top: 12rpx;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.order-card__dot {
  color: $text-disabled;
}

.order-card__amount-row {
  margin-top: 16rpx;
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12rpx;
}

.order-card__time {
  font-size: $fs-aux;
}

.order-card__amount {
  display: flex;
  align-items: baseline;
  gap: 8rpx;
}

.order-card__amount-label {
  font-size: $fs-sm;
  color: $text-3;
}

.order-card__amount-value {
  font-size: $fs-card-title;
  font-weight: $fw-semibold;
  color: $text-1;
}

.order-card__hint {
  margin-top: 12rpx;
  padding-top: 12rpx;
  border-top: 2rpx solid $border-subtle;
  font-size: $fs-sm;
  color: $brand-600;
}

.order-list-foot {
  padding: 24rpx 0 16rpx;
  text-align: center;
}

.order-empty-btn {
  margin-top: 24rpx;
  min-width: 280rpx;
}
</style>
