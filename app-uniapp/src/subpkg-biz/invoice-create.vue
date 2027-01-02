<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { listInvoiceTitles, createInvoiceRequest } from '@/api/invoice'
import { listStoreOrders } from '@/api/order'
import type { InvoiceTitleVo } from '@/types/invoice'
import type { OrderSummaryVo } from '@/types/order'
import { useAuthStore } from '@/stores/auth'
import {
  INVOICE_TITLE_TYPE,
  INVOICE_TYPE,
  ORDER_STATUS
} from '@/constants/enums'
import { addMoney, isValidMoneyString } from '@/utils/money'
import { statusLabel } from '@/utils/labels'
import { ApiError } from '@/utils/request'
import StatusBadge from '@/components/StatusBadge.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const isOwner = computed(() => auth.isOwner && Boolean(auth.storeContext))

const ELIGIBLE_STATUSES = [
  ORDER_STATUS.PAID_WAIT_PICK,
  ORDER_STATUS.PICKING,
  ORDER_STATUS.SHIPPED,
  ORDER_STATUS.RECEIVED,
  ORDER_STATUS.COMPLETED
]

const loading = ref(true)
const loadError = ref('')
const submitting = ref(false)
const submitError = ref('')

const titles = ref<InvoiceTitleVo[]>([])
const orders = ref<OrderSummaryVo[]>([])
const selectedTitleId = ref('')
const selectedOrderIds = ref<string[]>([])
const invoiceType = ref<'NORMAL' | 'SPECIAL'>(INVOICE_TYPE.NORMAL)
const remark = ref('')

const selectedOrders = computed(() => orders.value.filter((o) => selectedOrderIds.value.includes(String(o.id))))

const selectedAmount = computed(() => {
  let total = '0.00'
  for (const order of selectedOrders.value) {
    if (!isValidMoneyString(order.totalAmount)) return '—'
    total = addMoney(total, order.totalAmount)
  }
  return total
})

const selectedTitle = computed(() => titles.value.find((t) => String(t.id) === selectedTitleId.value) ?? null)

async function load(): Promise<void> {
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
    const [titleRes, ...orderLists] = await Promise.all([
      listInvoiceTitles(),
      ...ELIGIBLE_STATUSES.map((status) => listStoreOrders(status))
    ])
    titles.value = titleRes
    const seen = new Set<string>()
    const merged: OrderSummaryVo[] = []
    orderLists.forEach((list) => {
      list.forEach((order) => {
        const key = String(order.id)
        if (!seen.has(key)) {
          seen.add(key)
          merged.push(order)
        }
      })
    })
    orders.value = merged
    if (!selectedTitleId.value) {
      const defaultTitle = titles.value.find((t) => t.isDefault === 1) ?? titles.value[0]
      if (defaultTitle) selectedTitleId.value = String(defaultTitle.id)
    }
  } catch (err) {
    loadError.value = err instanceof Error ? err.message : '加载开票数据失败'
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

function selectTitle(title: InvoiceTitleVo): void {
  selectedTitleId.value = String(title.id)
  submitError.value = ''
}

function toggleOrder(order: OrderSummaryVo): void {
  const id = String(order.id)
  const idx = selectedOrderIds.value.indexOf(id)
  if (idx >= 0) {
    selectedOrderIds.value.splice(idx, 1)
  } else {
    selectedOrderIds.value.push(id)
  }
  submitError.value = ''
}

function selectInvoiceType(type: 'NORMAL' | 'SPECIAL'): void {
  invoiceType.value = type
  submitError.value = ''
}

function validateSpecialTitle(title: InvoiceTitleVo | null): string | null {
  if (!title) return '请选择发票抬头'
  if (title.titleType !== INVOICE_TITLE_TYPE.ENTERPRISE) return '专票抬头须为企业抬头'
  if (!title.taxNo) return '专票抬头须填写税号'
  if (!title.bankName || !title.bankAccount) return '专票抬头须填写开户行与账号'
  if (!title.address || !title.phone) return '专票抬头须填写地址与电话'
  return null
}

async function handleSubmit(): Promise<void> {
  if (submitting.value) return
  submitError.value = ''
  if (!selectedTitleId.value) {
    submitError.value = '请选择发票抬头'
    return
  }
  if (selectedOrderIds.value.length === 0) {
    submitError.value = '请至少勾选一笔可开票订单'
    return
  }
  if (invoiceType.value === INVOICE_TYPE.SPECIAL) {
    const err = validateSpecialTitle(selectedTitle.value)
    if (err) {
      submitError.value = err
      return
    }
  }
  submitting.value = true
  try {
    const created = await createInvoiceRequest({
      titleId: selectedTitleId.value,
      orderIds: [...selectedOrderIds.value],
      invoiceType: invoiceType.value,
      remark: remark.value.trim() || undefined
    })
    uni.showModal({
      title: '开票申请已提交',
      content: `申请单号 ${created.requestNo}，开票金额 ¥${created.totalAmount}（后端重算）。`,
      showCancel: false,
      confirmText: '查看详情',
      success: () => {
        uni.redirectTo({ url: `/subpkg-biz/invoice-detail?id=${encodeURIComponent(String(created.id))}` })
      }
    })
  } catch (err) {
    const apiErr = err as ApiError
    submitError.value = apiErr?.message || '提交开票申请失败'
    uni.showToast({ title: submitError.value, icon: 'none', duration: 3000 })
  } finally {
    submitting.value = false
  }
}

function goInvoiceHome(): void {
  const pages = getCurrentPages()
  if (pages.length > 1) {
    uni.navigateBack({ delta: 1 })
  } else {
    uni.navigateTo({ url: '/subpkg-biz/invoice' })
  }
}
</script>

<template>
  <view class="page invoice-create-page">
    <view v-if="!loading && !isOwner" class="card owner-only">
      <view class="owner-only__title">仅门店主账号（OWNER）可提交开票申请</view>
      <view class="muted">当前账号为门店店员（STAFF）或未关联门店，请联系店主操作。</view>
    </view>

    <view v-else-if="loading" class="invoice-create-loading">
      <view class="skeleton invoice-create-skeleton" />
    </view>

    <view v-else-if="loadError" class="empty-state">
      <view class="empty-state__icon">!</view>
      <view class="muted">{{ loadError }}</view>
    </view>

    <template v-else>
      <!-- 发票抬头 -->
      <view class="card invoice-section">
        <view class="invoice-section__head">
          <text class="invoice-section__title">选择发票抬头</text>
          <text class="invoice-section__link" @tap="goInvoiceHome">管理抬头</text>
        </view>
        <view v-if="titles.length === 0" class="invoice-empty-tip">
          暂无发票抬头，请先返回发票管理新增抬头。
        </view>
        <view v-else class="title-options">
          <view
            v-for="title in titles"
            :key="String(title.id)"
            class="title-option"
            :class="{ 'is-active': selectedTitleId === String(title.id) }"
            @tap="selectTitle(title)"
          >
            <view class="title-option__radio">
              <text v-if="selectedTitleId === String(title.id)">✓</text>
            </view>
            <view class="title-option__main">
              <view class="title-option__name-row">
                <text class="title-option__name ellipsis">{{ title.titleName }}</text>
                <text class="title-option__type">
                  {{ title.titleType === INVOICE_TITLE_TYPE.ENTERPRISE ? '企业' : '个人' }}
                </text>
                <text v-if="title.isDefault === 1" class="title-option__default">默认</text>
              </view>
              <view class="title-option__meta">
                <text class="num">{{ title.taxNo || '未填税号' }}</text>
                <text v-if="title.bankName"> · {{ title.bankName }}</text>
              </view>
            </view>
          </view>
        </view>
      </view>

      <!-- 发票类型 -->
      <view class="card invoice-section">
        <view class="invoice-section__title">发票类型</view>
        <view class="invoice-types">
          <view
            class="invoice-type"
            :class="{ 'is-active': invoiceType === INVOICE_TYPE.NORMAL }"
            @tap="selectInvoiceType(INVOICE_TYPE.NORMAL)"
          >
            <view class="invoice-type__name">电子普通发票（NORMAL）</view>
            <view class="invoice-type__desc">个人/企业抬头均可</view>
          </view>
          <view
            class="invoice-type"
            :class="{ 'is-active': invoiceType === INVOICE_TYPE.SPECIAL }"
            @tap="selectInvoiceType(INVOICE_TYPE.SPECIAL)"
          >
            <view class="invoice-type__name">增值税专用发票（SPECIAL）</view>
            <view class="invoice-type__desc">须为企业抬头，且税号/开户行/账号/地址/电话完整</view>
          </view>
        </view>
      </view>

      <!-- 可开票订单 -->
      <view class="card invoice-section">
        <view class="invoice-section__head">
          <text class="invoice-section__title">勾选可开票订单（{{ selectedOrderIds.length }}）</text>
          <text class="muted">已选合计 ¥{{ selectedAmount }}（后端重算）</text>
        </view>
        <view class="invoice-section__hint">
          仅已支付/已出库且未开票、无在途售后的订单可开票；同一订单重复开票将被后端拦截。
        </view>
        <view v-if="orders.length === 0" class="invoice-empty-tip">暂无可开票订单</view>
        <view v-else>
          <view
            v-for="order in orders"
            :key="String(order.id)"
            class="order-option"
            :class="{ 'is-active': selectedOrderIds.includes(String(order.id)) }"
            @tap="toggleOrder(order)"
          >
            <view class="order-option__check" :class="{ 'is-checked': selectedOrderIds.includes(String(order.id)) }">
              <text v-if="selectedOrderIds.includes(String(order.id))">✓</text>
            </view>
            <view class="order-option__main">
              <view class="order-option__head">
                <text class="order-option__no num ellipsis">单号 {{ order.orderNo }}</text>
                <StatusBadge :status="order.status" :label="statusLabel(order.status)" />
              </view>
              <view class="order-option__meta">
                <text>{{ order.createTime || '—' }}</text>
                <text> · 应付 ¥{{ order.totalAmount }}</text>
                <text v-if="order.refundedAmount && order.refundedAmount !== '0.00'"> · 已退 ¥{{ order.refundedAmount }}</text>
              </view>
            </view>
          </view>
        </view>
      </view>

      <!-- 备注 -->
      <view class="card invoice-section">
        <view class="invoice-section__title">备注（可选）</view>
        <textarea
          v-model="remark"
          class="invoice-remark"
          maxlength="255"
          placeholder="开票备注 / 邮寄说明等"
          auto-height
        />
      </view>

      <view v-if="submitError" class="invoice-submit-error">{{ submitError }}</view>

      <view class="btn-primary invoice-submit" :class="{ 'is-disabled': submitting }" @tap="handleSubmit">
        <text>{{ submitting ? '提交中…' : '提交开票申请' }}</text>
      </view>
      <view class="invoice-submit-tip">
        开票金额由后端按订单应付与已退金额重算，前端不提交金额；提交后进入平台开票处理。
      </view>
    </template>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.invoice-create-page {
  padding: 20rpx $page-pad 64rpx;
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

.invoice-create-skeleton {
  height: 320rpx;
  border-radius: $r-lg;
}

.card {
  margin-bottom: 16rpx;
}

.invoice-section__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
  margin-bottom: 12rpx;
}

.invoice-section__title {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 12rpx;
}

.invoice-section__head .invoice-section__title {
  margin-bottom: 0;
}

.invoice-section__link {
  min-height: $hit-min;
  display: flex;
  align-items: center;
  padding: 0 8rpx;
  font-size: $fs-sm;
  color: $brand-600;
}

.invoice-section__hint {
  font-size: $fs-aux;
  color: $text-4;
  line-height: 1.6;
  margin-bottom: 12rpx;
}

.invoice-empty-tip {
  padding: 24rpx 0;
  text-align: center;
  font-size: $fs-sm;
  color: $text-4;
}

.title-options,
.invoice-types {
  display: flex;
  flex-direction: column;
  gap: 12rpx;
}

.title-option {
  display: flex;
  align-items: flex-start;
  gap: 12rpx;
  padding: 18rpx;
  border-radius: $r-md;
  border: 2rpx solid $border-subtle;
  background: $gray-50;
  min-height: $hit-min;
}

.title-option.is-active {
  border-color: $brand-600;
  background: $brand-50;
}

.title-option__radio {
  width: 40rpx;
  height: 40rpx;
  border-radius: $r-full;
  border: 2rpx solid $border-strong;
  background: $bg-surface;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  margin-top: 4rpx;
  font-size: 24rpx;
  color: $gray-0;
}

.title-option.is-active .title-option__radio {
  background: $brand-600;
  border-color: $brand-600;
}

.title-option__main {
  flex: 1;
  min-width: 0;
}

.title-option__name-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8rpx;
}

.title-option__name {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
  max-width: 100%;
}

.title-option__type,
.title-option__default {
  @include badge($gray-50, $text-3, $border-subtle);
}

.title-option__default {
  @include badge($brand-50, $brand-700, $brand-200);
}

.title-option__meta {
  margin-top: 6rpx;
  font-size: $fs-sm;
  color: $text-3;
  word-break: break-all;
}

.invoice-type {
  padding: 18rpx 20rpx;
  border-radius: $r-md;
  border: 2rpx solid $border-subtle;
  background: $gray-50;
  min-height: $hit-min;
}

.invoice-type.is-active {
  border-color: $brand-600;
  background: $brand-50;
}

.invoice-type__name {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
}

.invoice-type__desc {
  margin-top: 6rpx;
  font-size: $fs-sm;
  color: $text-3;
  line-height: 1.5;
}

.order-option {
  display: flex;
  align-items: flex-start;
  gap: 12rpx;
  padding: 16rpx 0;
  border-top: 2rpx solid $border-subtle;
  min-height: $hit-min;
}

.order-option__check {
  width: 40rpx;
  height: 40rpx;
  border-radius: $r-xs;
  border: 2rpx solid $border-strong;
  background: $bg-surface;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  margin-top: 4rpx;
  color: $gray-0;
  font-size: 28rpx;
}

.order-option__check.is-checked {
  background: $brand-600;
  border-color: $brand-600;
}

.order-option__main {
  flex: 1;
  min-width: 0;
}

.order-option__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.order-option__no {
  flex: 1;
  min-width: 0;
  font-size: $fs-sm;
  color: $text-2;
}

.order-option__meta {
  margin-top: 6rpx;
  font-size: $fs-aux;
  color: $text-4;
  line-height: 1.5;
}

.invoice-remark {
  width: 100%;
  min-height: 120rpx;
  padding: 20rpx 24rpx;
  border-radius: $r-md;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  font-size: $fs-base;
  color: $text-1;
  line-height: 1.5;
}

.invoice-submit-error {
  margin-bottom: 16rpx;
  padding: 16rpx 20rpx;
  border-radius: $r-md;
  background: $danger-50;
  border: 2rpx solid $danger-200;
  color: $danger-700;
  font-size: $fs-sm;
  line-height: 1.5;
}

.invoice-submit {
  margin-top: 8rpx;
}

.invoice-submit-tip {
  margin-top: 16rpx;
  font-size: $fs-aux;
  color: $text-4;
  line-height: 1.6;
}
</style>
