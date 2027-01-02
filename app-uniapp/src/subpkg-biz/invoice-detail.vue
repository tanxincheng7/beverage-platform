<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import { getInvoiceRequest } from '@/api/invoice'
import type { InvoiceRequestVo } from '@/types/invoice'
import { useAuthStore } from '@/stores/auth'
import { INVOICE_STATUS, INVOICE_TITLE_TYPE, INVOICE_TYPE } from '@/constants/enums'
import { statusLabel } from '@/utils/labels'
import { ApiError } from '@/utils/request'
import StatusBadge from '@/components/StatusBadge.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const requestId = ref('')
const loading = ref(true)
const loadError = ref('')
const detail = ref<InvoiceRequestVo | null>(null)

const isOwner = computed(() => auth.isOwner && Boolean(auth.storeContext))
const isRedFlushed = computed(() => detail.value?.status === INVOICE_STATUS.RED_FLUSHED)

function invoiceTypeLabel(type: string): string {
  if (type === INVOICE_TYPE.SPECIAL) return '增值税专用发票'
  if (type === INVOICE_TYPE.NORMAL) return '电子普通发票'
  return type
}

function titleTypeLabel(type: string | undefined): string {
  if (type === INVOICE_TITLE_TYPE.ENTERPRISE) return '企业'
  if (type === INVOICE_TITLE_TYPE.PERSONAL) return '个人'
  return type || '—'
}

async function load(): Promise<void> {
  if (!requestId.value) return
  loading.value = true
  loadError.value = ''
  try {
    await auth.ensureReady()
    if (!auth.storeContext) {
      await auth.bootstrap().catch(() => undefined)
    }
    if (!isOwner.value) {
      loading.value = false
      return
    }
    detail.value = await getInvoiceRequest(requestId.value)
  } catch (err) {
    const apiErr = err as ApiError
    loadError.value = apiErr?.message || '加载开票申请失败'
    detail.value = null
  } finally {
    loading.value = false
  }
}

onLoad((options) => {
  requestId.value = String(options?.id ?? '')
  if (!requestId.value) {
    loading.value = false
    loadError.value = '缺少开票申请参数'
  }
})

onShow(() => {
  if (requestId.value) void load()
})

function handlePrivacyAccepted(): void {
  void load()
}

function goBackList(): void {
  const pages = getCurrentPages()
  if (pages.length > 1) {
    uni.navigateBack({ delta: 1 })
  } else {
    uni.redirectTo({ url: '/subpkg-biz/invoice' })
  }
}
</script>

<template>
  <view class="page invoice-detail-page">
    <view v-if="loading && !detail" class="invoice-detail-loading">
      <view class="skeleton invoice-detail-skeleton" />
    </view>

    <view v-else-if="!isOwner && !loading" class="card owner-only">
      <view class="owner-only__title">仅门店主账号（OWNER）可查看开票申请详情</view>
      <view class="muted">当前账号为门店店员（STAFF）或未关联门店。</view>
    </view>

    <view v-else-if="loadError || !detail" class="empty-state">
      <view class="empty-state__icon">!</view>
      <view class="muted">{{ loadError || '开票申请不存在' }}</view>
      <view class="btn-ghost invoice-detail-empty-btn" @tap="load">
        <text>重新加载</text>
      </view>
    </view>

    <template v-else>
      <view class="card invoice-hero" :class="{ 'invoice-hero--red': isRedFlushed }">
        <view class="invoice-hero__head">
          <text class="invoice-hero__no num ellipsis">申请单 {{ detail.requestNo }}</text>
          <StatusBadge :status="detail.status" :label="statusLabel(detail.status)" />
        </view>
        <view v-if="isRedFlushed" class="invoice-hero__red-badge">
          <text>已红冲（RED_FLUSHED）</text>
        </view>
        <view class="invoice-hero__amount-row">
          <text class="invoice-hero__label">开票金额（后端重算）</text>
          <text class="invoice-hero__amount num-money">¥{{ detail.totalAmount }}</text>
        </view>
        <view class="invoice-hero__meta">
          <text>{{ invoiceTypeLabel(detail.invoiceType) }}</text>
          <text>·</text>
          <text>{{ detail.orderIds.length }} 笔订单</text>
          <text>·</text>
          <text>{{ statusLabel(detail.status) }}</text>
        </view>
      </view>

      <!-- 红冲信息 -->
      <view v-if="isRedFlushed || detail.redInvoiceNo" class="card red-card">
        <view class="red-card__title">红冲信息</view>
        <view class="red-card__row">
          <text class="red-card__label">原发票号码</text>
          <text class="red-card__value num">{{ detail.invoiceNo || '—' }}</text>
        </view>
        <view class="red-card__row">
          <text class="red-card__label">红字发票号码</text>
          <text class="red-card__value num">{{ detail.redInvoiceNo || '—' }}</text>
        </view>
      </view>

      <!-- 抬头快照 -->
      <view class="card invoice-section">
        <view class="invoice-section__title">发票抬头快照</view>
        <template v-if="detail.titleSnapshot">
          <view class="invoice-row">
            <text class="invoice-row__label">抬头名称</text>
            <text class="invoice-row__value">{{ detail.titleSnapshot.titleName || '—' }}</text>
          </view>
          <view class="invoice-row">
            <text class="invoice-row__label">抬头类型</text>
            <text class="invoice-row__value">{{ titleTypeLabel(detail.titleSnapshot.titleType) }}</text>
          </view>
          <view class="invoice-row">
            <text class="invoice-row__label">税号</text>
            <text class="invoice-row__value num">{{ detail.titleSnapshot.taxNo || '—' }}</text>
          </view>
          <view class="invoice-row">
            <text class="invoice-row__label">开户行</text>
            <text class="invoice-row__value">{{ detail.titleSnapshot.bankName || '—' }}</text>
          </view>
          <view class="invoice-row">
            <text class="invoice-row__label">开户账号</text>
            <text class="invoice-row__value num">{{ detail.titleSnapshot.bankAccount || '—' }}</text>
          </view>
          <view class="invoice-row">
            <text class="invoice-row__label">地址电话</text>
            <text class="invoice-row__value">
              {{ detail.titleSnapshot.address || '—' }} {{ detail.titleSnapshot.phone || '' }}
            </text>
          </view>
          <view v-if="detail.titleSnapshot.email" class="invoice-row">
            <text class="invoice-row__label">邮箱</text>
            <text class="invoice-row__value">{{ detail.titleSnapshot.email }}</text>
          </view>
        </template>
        <template v-else>
          <view class="invoice-row">
            <text class="invoice-row__label">抬头 ID</text>
            <text class="invoice-row__value num">{{ detail.titleId }}</text>
          </view>
          <view class="muted invoice-section__empty">未返回抬头快照信息</view>
        </template>
      </view>

      <!-- 开票结果 -->
      <view class="card invoice-section">
        <view class="invoice-section__title">开票信息</view>
        <view class="invoice-row">
          <text class="invoice-row__label">发票号码</text>
          <text class="invoice-row__value num">{{ detail.invoiceNo || '—' }}</text>
        </view>
        <view class="invoice-row">
          <text class="invoice-row__label">红字发票号</text>
          <text class="invoice-row__value num">{{ detail.redInvoiceNo || '—' }}</text>
        </view>
        <view class="invoice-row">
          <text class="invoice-row__label">处理时间</text>
          <text class="invoice-row__value">{{ detail.handleTime || '—' }}</text>
        </view>
        <view class="invoice-row">
          <text class="invoice-row__label">提交时间</text>
          <text class="invoice-row__value">{{ detail.createTime || '—' }}</text>
        </view>
        <view v-if="detail.invoicePdfUrl" class="invoice-row">
          <text class="invoice-row__label">发票文件</text>
          <view class="invoice-row__value invoice-row__value--column">
            <text class="invoice-file-key num">{{ detail.invoicePdfUrl }}</text>
            <text class="muted invoice-file-tip">
              电子发票文件为受控对象 key，门店端暂不提供直接预览/下载，请联系平台或业务员获取。
            </text>
          </view>
        </view>
        <view v-if="detail.rejectReason" class="invoice-reject">
          <text class="invoice-reject__title">驳回原因</text>
          <text class="invoice-reject__text">{{ detail.rejectReason }}</text>
        </view>
        <view v-if="detail.remark" class="invoice-row">
          <text class="invoice-row__label">申请备注</text>
          <text class="invoice-row__value">{{ detail.remark }}</text>
        </view>
      </view>

      <!-- 关联订单 -->
      <view class="card invoice-section">
        <view class="invoice-section__title">关联订单（{{ detail.orderIds.length }} 笔）</view>
        <view v-if="detail.orderIds.length === 0" class="muted">暂无关联订单</view>
        <view v-for="orderId in detail.orderIds" :key="String(orderId)" class="invoice-order-row">
          <text class="invoice-order-row__label">订单 ID</text>
          <text class="invoice-order-row__value num">{{ orderId }}</text>
        </view>
      </view>

      <view class="btn-ghost invoice-back-btn" @tap="goBackList">
        <text>返回开票列表</text>
      </view>
    </template>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.invoice-detail-page {
  padding: 20rpx $page-pad 64rpx;
}

.invoice-detail-skeleton {
  height: 260rpx;
  border-radius: $r-lg;
}

.owner-only {
  margin-top: 40rpx;
  padding: 40rpx 28rpx;
  text-align: center;
}

.owner-only__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 12rpx;
}

.invoice-detail-empty-btn {
  margin-top: 24rpx;
}

.card {
  margin-bottom: 16rpx;
}

.invoice-hero--red {
  border: 2rpx solid $danger-200;
  background: $danger-50;
}

.invoice-hero__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.invoice-hero__no {
  flex: 1;
  min-width: 0;
  font-size: $fs-list;
  font-weight: $fw-semibold;
  color: $text-1;
}

.invoice-hero__red-badge {
  margin-top: 12rpx;
  display: inline-flex;
  @include badge($danger-500, $gray-0, $danger-500, $solid: true);
  height: 44rpx;
  padding: 0 16rpx;
  font-size: $fs-aux;
}

.invoice-hero__amount-row {
  margin-top: 18rpx;
  display: flex;
  flex-direction: column;
  gap: 4rpx;
}

.invoice-hero__label {
  font-size: $fs-sm;
  color: $text-3;
}

.invoice-hero__amount {
  font-size: $fs-money;
  font-weight: $fw-bold;
  color: $text-1;
}

.invoice-hero__meta {
  margin-top: 10rpx;
  display: flex;
  flex-wrap: wrap;
  gap: 8rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.red-card {
  background: $danger-50;
  border: 2rpx solid $danger-200;
}

.red-card__title {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $danger-700;
  margin-bottom: 8rpx;
}

.red-card__row {
  display: flex;
  gap: 16rpx;
  padding: 8rpx 0;
  font-size: $fs-sm;
}

.red-card__label {
  width: 180rpx;
  flex-shrink: 0;
  color: $danger-700;
}

.red-card__value {
  flex: 1;
  color: $text-1;
  word-break: break-all;
}

.invoice-section__title {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 10rpx;
}

.invoice-section__empty {
  padding: 12rpx 0;
}

.invoice-row {
  display: flex;
  align-items: flex-start;
  gap: 16rpx;
  padding: 10rpx 0;
  border-top: 2rpx solid $border-subtle;
  font-size: $fs-base;
}

.invoice-row__label {
  width: 160rpx;
  flex-shrink: 0;
  font-size: $fs-sm;
  color: $text-4;
}

.invoice-row__value {
  flex: 1;
  color: $text-1;
  word-break: break-all;
}

.invoice-row__value--column {
  display: flex;
  flex-direction: column;
  gap: 6rpx;
}

.invoice-file-key {
  font-size: $fs-aux;
  color: $text-3;
  word-break: break-all;
}

.invoice-file-tip {
  line-height: 1.5;
}

.invoice-reject {
  margin-top: 12rpx;
  padding: 16rpx 20rpx;
  border-radius: $r-md;
  background: $danger-50;
  border: 2rpx solid $danger-200;
  display: flex;
  flex-direction: column;
  gap: 6rpx;
}

.invoice-reject__title {
  font-size: $fs-sm;
  font-weight: $fw-semibold;
  color: $danger-700;
}

.invoice-reject__text {
  font-size: $fs-base;
  color: $danger-700;
  line-height: 1.5;
}

.invoice-order-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: 72rpx;
  border-top: 2rpx solid $border-subtle;
  font-size: $fs-base;
}

.invoice-order-row__label {
  color: $text-4;
  font-size: $fs-sm;
}

.invoice-order-row__value {
  color: $text-1;
}

.invoice-back-btn {
  margin-top: 8rpx;
}
</style>
