<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import { getStoreOrder } from '@/api/order'
import { createOrderPayment, submitOfflineTransfer } from '@/api/payment'
import type { OrderDetailVo } from '@/types/order'
import type { PayChannel } from '@/types/order'
import { useAuthStore } from '@/stores/auth'
import {
  OFFLINE_VERIFY_STATUS,
  ORDER_STATUS,
  PAY_CHANNEL,
  UPLOAD_SCENE
} from '@/constants/enums'
import { availablePayChannels, isAppPlus, isH5, isMpWeixin, pickLocalImage, requestNativePayment } from '@/utils/platform'
import { uploadImage } from '@/utils/upload'
import { statusLabel } from '@/utils/labels'
import { ApiError } from '@/utils/request'
import StatusBadge from '@/components/StatusBadge.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const orderId = ref('')
const loading = ref(true)
const loadError = ref('')
const order = ref<OrderDetailVo | null>(null)
const acting = ref(false)
const payingChannel = ref('')

// 端隔离：小程序仅 JSAPI；App 为微信/支付宝 App 支付；H5 无线上渠道仅对公转账
const onlineChannels = computed(() =>
  availablePayChannels().filter((channel) => channel.value !== PAY_CHANNEL.OFFLINE_TRANSFER)
)

const showOnlineHint = computed(() => isH5() && onlineChannels.value.length === 0)
const offlineOnlyTip = computed(() =>
  isH5() ? 'H5 预览仅支持线下对公转账回单上传，线上支付请在 App 或微信小程序内完成' : ''
)

const canPay = computed(
  () => Boolean(order.value) && order.value!.status === ORDER_STATUS.WAIT_PAY
)

const offlineWaitVerify = computed(
  () =>
    order.value?.payChannel === PAY_CHANNEL.OFFLINE_TRANSFER &&
    order.value?.offlineVerifyStatus === OFFLINE_VERIFY_STATUS.WAIT_VERIFY
)

interface ReceiptItem {
  localPath: string
  key: string
  uploading: boolean
}
const receipts = ref<ReceiptItem[]>([])
const uploadingReceipt = ref(false)

function pad2(value: number): string {
  return `${value}`.padStart(2, '0')
}

function defaultDate(): string {
  const now = new Date()
  return `${now.getFullYear()}-${pad2(now.getMonth() + 1)}-${pad2(now.getDate())}`
}

function defaultTime(): string {
  const now = new Date()
  return `${pad2(now.getHours())}:${pad2(now.getMinutes())}`
}

const offlineForm = ref({
  payerAccountName: '',
  payerAccountNo: '',
  paidDate: defaultDate(),
  paidTime: defaultTime(),
  bankRemark: ''
})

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
  if (!orderId.value) {
    loading.value = false
    loadError.value = '缺少订单参数'
    return
  }
})

onShow(() => {
  if (orderId.value) {
    void loadOrder()
  }
})

function handlePrivacyAccepted(): void {
  void loadOrder()
}

async function handleOnlinePay(channel: PayChannel): Promise<void> {
  if (!order.value || acting.value || !canPay.value) return
  if (channel === PAY_CHANNEL.OFFLINE_TRANSFER) return
  acting.value = true
  payingChannel.value = channel
  try {
    const created = await createOrderPayment(
      { orderId: order.value.id, channel: channel as 'WECHAT_JSAPI' | 'WECHAT_APP' | 'ALIPAY_APP' },
      true
    )
    await requestNativePayment(channel, created.payParams || {})
    uni.showModal({
      title: '支付已完成',
      content: '支付结果以订单状态为准，请刷新查看最新状态。',
      showCancel: false,
      confirmText: '刷新订单',
      success: () => {
        void loadOrder()
      }
    })
  } catch (err) {
    const message = err instanceof Error ? err.message : '支付未完成'
    if (!/cancel|取消/i.test(message)) {
      uni.showToast({ title: message, icon: 'none', duration: 3000 })
    }
    void loadOrder()
  } finally {
    acting.value = false
    payingChannel.value = ''
  }
}

async function addReceipt(): Promise<void> {
  if (uploadingReceipt.value) return
  if (receipts.value.length >= 9) {
    uni.showToast({ title: '最多上传 9 张回单', icon: 'none' })
    return
  }
  uploadingReceipt.value = true
  try {
    const picked = await pickLocalImage()
    const item: ReceiptItem = { localPath: picked.tempFilePath, key: '', uploading: true }
    receipts.value.push(item)
    try {
      const uploaded = await uploadImage(UPLOAD_SCENE.PAYMENT_PROOF, picked.tempFilePath, true)
      item.key = uploaded.key
      item.uploading = false
      uni.showToast({ title: '回单上传成功', icon: 'none' })
    } catch (err) {
      const apiErr = err as ApiError | Error
      item.uploading = false
      receipts.value = receipts.value.filter((r) => r !== item)
      uni.showToast({ title: apiErr.message || '回单上传失败', icon: 'none', duration: 3000 })
    }
  } catch (err) {
    const message = err instanceof Error ? err.message : '选择回单图片失败'
    if (!/cancel/i.test(message)) {
      uni.showToast({ title: message, icon: 'none' })
    }
  } finally {
    uploadingReceipt.value = false
  }
}

function removeReceipt(index: number): void {
  receipts.value.splice(index, 1)
}

async function handleOfflineSubmit(): Promise<void> {
  if (!order.value || acting.value) return
  if (!canPay.value) {
    uni.showToast({ title: '当前订单无需支付', icon: 'none' })
    return
  }
  const uploaded = receipts.value.filter((r) => r.key && !r.uploading)
  if (uploaded.length === 0) {
    uni.showToast({ title: '请至少上传一张对公转账回单', icon: 'none' })
    return
  }
  if (!offlineForm.value.paidDate || !offlineForm.value.paidTime) {
    uni.showToast({ title: '请选择线下转账时间', icon: 'none' })
    return
  }
  acting.value = true
  try {
    await submitOfflineTransfer(
      {
        orderId: order.value.id,
        receiptUrls: uploaded.map((r) => r.key),
        payerAccountName: offlineForm.value.payerAccountName.trim() || undefined,
        payerAccountNo: offlineForm.value.payerAccountNo.trim() || undefined,
        paidOfflineTime: `${offlineForm.value.paidDate} ${offlineForm.value.paidTime}:00`,
        bankRemark: offlineForm.value.bankRemark.trim() || undefined
      },
      true
    )
    receipts.value = []
    uni.showModal({
      title: '回单已提交',
      content: '对公转账回单已提交，等待平台财务核销；核销通过前订单保持待付款状态。',
      showCancel: false,
      confirmText: '查看订单',
      success: () => {
        void loadOrder()
      }
    })
  } catch (err) {
    const apiErr = err as ApiError
    uni.showToast({ title: apiErr?.message || '回单提交失败', icon: 'none', duration: 3000 })
  } finally {
    acting.value = false
  }
}

function onDateChange(event: { detail: { value: string } }): void {
  offlineForm.value.paidDate = String(event.detail.value)
}

function onTimeChange(event: { detail: { value: string } }): void {
  offlineForm.value.paidTime = String(event.detail.value)
}

function goOrderDetail(): void {
  if (!order.value) return
  uni.redirectTo({ url: `/subpkg-biz/order-detail?id=${encodeURIComponent(String(order.value.id))}` })
}
</script>

<template>
  <view class="page payment-page">
    <view v-if="loading && !order" class="payment-loading">
      <view class="skeleton payment-skeleton" />
    </view>

    <view v-else-if="loadError || !order" class="empty-state">
      <view class="empty-state__icon">!</view>
      <view class="muted">{{ loadError || '订单不存在' }}</view>
      <view class="btn-ghost payment-empty-btn" @tap="loadOrder">
        <text>重新加载</text>
      </view>
    </view>

    <template v-else>
      <view class="card payment-order">
        <view class="payment-order__head">
          <text class="payment-order__title">订单 {{ order.orderNo }}</text>
          <StatusBadge :status="order.status" :label="statusLabel(order.status)" />
        </view>
        <view class="payment-order__amount-row">
          <text class="muted">应付金额（元）</text>
          <text class="payment-order__amount num-money">¥{{ order.totalAmount }}</text>
        </view>
        <view class="payment-order__meta">
          <text>{{ order.storeName || '当前门店' }}</text>
          <text>·</text>
          <text>{{ order.settlementType === 'CREDIT' ? '月结赊销' : '现结' }}</text>
        </view>
      </view>

      <view v-if="!canPay" class="card payment-info">
        <view class="payment-info__title">当前订单暂无需支付</view>
        <view class="muted">
          订单当前状态为「{{ statusLabel(order.status) }}」{{
            offlineWaitVerify ? '，对公回单待财务核销。' : '。'
          }}
        </view>
        <view class="btn-primary payment-info__btn" @tap="goOrderDetail">
          <text>返回订单详情</text>
        </view>
      </view>

      <template v-else>
        <view v-if="offlineWaitVerify" class="card payment-verify-note">
          <view class="strong">对公转账回单待财务核销</view>
          <view class="muted">
            财务核销前订单保持待付款，请耐心等待；如回单被驳回，可在此重新上传回单。
          </view>
        </view>

        <!-- 线上支付（按端隔离） -->
        <view class="card payment-online">
          <view class="payment-section-title">线上支付</view>
          <view v-if="showOnlineHint" class="payment-h5-tip">{{ offlineOnlyTip }}</view>
          <template v-else>
            <view
              v-for="channel in onlineChannels"
              :key="channel.value"
              class="btn-primary payment-online-btn"
              :class="{ 'is-disabled': acting }"
              @tap="handleOnlinePay(channel.value)"
            >
              <text>{{ payingChannel === channel.value ? '支付调起中…' : channel.label }}</text>
            </view>
            <view class="payment-online-tip">
              支付金额由后端按订单应付金额确定，前端不传递金额；支付完成后以订单状态为准确认。
            </view>
          </template>
        </view>

        <!-- 线下对公转账回单 -->
        <view class="card payment-offline">
          <view class="payment-section-title">线下对公转账</view>
          <view class="muted payment-offline__hint">
            请完成对公转账后上传回单（最多 9 张，支持 JPEG/PNG/WEBP，单张 ≤5MB），由平台财务核销。
          </view>

          <view class="payment-receipts">
            <view v-for="(receipt, index) in receipts" :key="index" class="payment-receipt">
              <image class="payment-receipt__img" :src="receipt.localPath" mode="aspectFill" />
              <view v-if="receipt.uploading" class="payment-receipt__mask">上传中…</view>
              <view v-else class="payment-receipt__remove" @tap.stop="removeReceipt(index)">×</view>
            </view>
            <view v-if="receipts.length < 9" class="payment-receipt-add" @tap="addReceipt">
              <text class="payment-receipt-add__plus">+</text>
              <text class="payment-receipt-add__text">{{ uploadingReceipt ? '上传中…' : '上传回单' }}</text>
            </view>
          </view>

          <view class="payment-field">
            <text class="payment-field__label">付款账户名称（可选）</text>
            <input v-model="offlineForm.payerAccountName" class="payment-field__input" maxlength="128" placeholder="如：XX便利店" />
          </view>
          <view class="payment-field">
            <text class="payment-field__label">付款账号（可选）</text>
            <input v-model="offlineForm.payerAccountNo" class="payment-field__input" maxlength="64" placeholder="对公付款账号" />
          </view>
          <view class="payment-field">
            <text class="payment-field__label">线下转账时间 <text class="payment-required">*</text></text>
            <view class="payment-time-row">
              <picker class="payment-time-picker" mode="date" :value="offlineForm.paidDate" @change="onDateChange">
                <view class="payment-field__picker">{{ offlineForm.paidDate || '选择日期' }}</view>
              </picker>
              <picker class="payment-time-picker" mode="time" :value="offlineForm.paidTime" @change="onTimeChange">
                <view class="payment-field__picker">{{ offlineForm.paidTime || '选择时间' }}</view>
              </picker>
            </view>
          </view>
          <view class="payment-field">
            <text class="payment-field__label">银行备注（可选）</text>
            <input v-model="offlineForm.bankRemark" class="payment-field__input" maxlength="128" placeholder="银行转账附言 / 流水号" />
          </view>

          <view class="btn-primary payment-offline__submit" :class="{ 'is-disabled': acting || receipts.length === 0 }" @tap="handleOfflineSubmit">
            <text>{{ acting ? '提交中…' : '提交对公回单' }}</text>
          </view>
          <view class="payment-offline__note">
            {{
              isAppPlus()
                ? 'App 端支持微信 App 支付、支付宝 App 支付与对公转账。'
                : isMpWeixin()
                  ? '微信小程序仅支持微信小程序支付与对公转账（不提供支付宝支付）。'
                  : 'H5 仅支持对公转账回单上传。'
            }}
          </view>
        </view>
      </template>
    </template>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.payment-page {
  padding: 20rpx $page-pad 64rpx;
}

.payment-loading {
  padding-top: 8rpx;
}

.payment-skeleton {
  height: 260rpx;
  border-radius: $r-lg;
  margin-bottom: 16rpx;
}

.payment-empty-btn {
  margin-top: 24rpx;
}

.card {
  margin-bottom: 16rpx;
}

.payment-order__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.payment-order__title {
  font-size: $fs-list;
  font-weight: $fw-semibold;
  color: $text-1;
  flex: 1;
  min-width: 0;
}

.payment-order__amount-row {
  margin-top: 20rpx;
  display: flex;
  align-items: baseline;
  justify-content: space-between;
}

.payment-order__amount {
  font-size: $fs-money;
  font-weight: $fw-bold;
  color: $text-1;
}

.payment-order__meta {
  margin-top: 10rpx;
  display: flex;
  flex-wrap: wrap;
  gap: 8rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.payment-info {
  text-align: center;
  padding: 32rpx 24rpx;
}

.payment-info__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 10rpx;
}

.payment-info__btn {
  margin-top: 20rpx;
}

.payment-verify-note {
  background: $amber-50;
  border-left: 4rpx solid $amber-500;
  color: $amber-700;
  line-height: 1.6;
}

.payment-section-title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 16rpx;
}

.payment-h5-tip {
  padding: 20rpx;
  border-radius: $r-md;
  background: $amber-50;
  color: $amber-700;
  font-size: $fs-sm;
  line-height: 1.6;
}

.payment-online-btn {
  margin-bottom: 16rpx;
}

.payment-online-tip {
  font-size: $fs-aux;
  color: $text-4;
  line-height: 1.6;
}

.payment-offline__hint {
  line-height: 1.6;
}

.payment-receipts {
  display: flex;
  flex-wrap: wrap;
  gap: 16rpx;
  margin: 20rpx 0;
}

.payment-receipt {
  width: 180rpx;
  height: 180rpx;
  border-radius: $r-md;
  overflow: hidden;
  position: relative;
  border: 2rpx solid $border-subtle;
}

.payment-receipt__img {
  width: 100%;
  height: 100%;
}

.payment-receipt__mask {
  position: absolute;
  left: 0;
  right: 0;
  top: 0;
  bottom: 0;
  background: rgba(14, 20, 28, 0.55);
  color: $gray-0;
  font-size: $fs-sm;
  display: flex;
  align-items: center;
  justify-content: center;
}

.payment-receipt__remove {
  position: absolute;
  top: 0;
  right: 0;
  width: 56rpx;
  height: 56rpx;
  background: rgba(14, 20, 28, 0.7);
  color: $gray-0;
  font-size: 32rpx;
  display: flex;
  align-items: center;
  justify-content: center;
}

.payment-receipt-add {
  width: 180rpx;
  height: 180rpx;
  border-radius: $r-md;
  border: 2rpx dashed $border-strong;
  background: $gray-50;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6rpx;
}

.payment-receipt-add__plus {
  font-size: 48rpx;
  color: $brand-600;
  line-height: 1;
}

.payment-receipt-add__text {
  font-size: $fs-aux;
  color: $text-3;
}

.payment-field {
  margin-bottom: 16rpx;
}

.payment-field__label {
  display: block;
  font-size: $fs-sm;
  color: $text-3;
  margin-bottom: 8rpx;
}

.payment-required {
  color: $danger-500;
}

.payment-field__input,
.payment-field__picker {
  height: $hit-min;
  padding: 0 24rpx;
  border-radius: $r-md;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  font-size: $fs-base;
  color: $text-1;
  display: flex;
  align-items: center;
}

.payment-time-row {
  display: flex;
  gap: 16rpx;
}

.payment-time-picker {
  flex: 1;
}

.payment-offline__submit {
  margin-top: 8rpx;
}

.payment-offline__note {
  margin-top: 16rpx;
  font-size: $fs-aux;
  color: $text-4;
  line-height: 1.6;
}
</style>
