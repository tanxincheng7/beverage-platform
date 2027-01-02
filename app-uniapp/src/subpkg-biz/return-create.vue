<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { getStoreOrder } from '@/api/order'
import { createReturnOrder } from '@/api/return'
import type { OrderDetailVo, OrderItemVo } from '@/types/order'
import type { GiftRefundMode, ReturnType } from '@/types/return'
import { useAuthStore } from '@/stores/auth'
import {
  ERROR_CODE,
  GIFT_REFUND_MODE,
  ORDER_ITEM_TYPE,
  ORDER_STATUS,
  RETURN_TYPE,
  SETTLEMENT_TYPE,
  UPLOAD_SCENE
} from '@/constants/enums'
import { captureCameraImage } from '@/utils/platform'
import { uploadImage } from '@/utils/upload'
import { ApiError } from '@/utils/request'
import Stepper from '@/components/Stepper.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const orderId = ref('')
const loading = ref(true)
const loadError = ref('')
const order = ref<OrderDetailVo | null>(null)
const submitting = ref(false)
const submitError = ref('')

const ALLOWED_ORDER_STATUS = new Set<string>([
  ORDER_STATUS.PAID_WAIT_PICK,
  ORDER_STATUS.PICKING,
  ORDER_STATUS.SHIPPED,
  ORDER_STATUS.RECEIVED,
  ORDER_STATUS.COMPLETED
])


const SHIPPED_STATUS = new Set<string>([ORDER_STATUS.SHIPPED, ORDER_STATUS.RECEIVED, ORDER_STATUS.COMPLETED])
const CREDIT_UNSHIPPED_STATUS = new Set<string>([ORDER_STATUS.PAID_WAIT_PICK, ORDER_STATUS.PICKING])

const returnType = ref<ReturnType | ''>('')
const giftMode = ref<GiftRefundMode | ''>('')
const reason = ref('')
const description = ref('')
const qtyMap = reactive<Record<string, number>>({})

interface EvidenceItem {
  localPath: string
  key: string
  uploading: boolean
}
const evidences = ref<EvidenceItem[]>([])
const uploadingEvidence = ref(false)

const isShipped = computed(() => (order.value ? SHIPPED_STATUS.has(order.value.status) : false))
const isCreditUnshipped = computed(
  () =>
    order.value?.settlementType === SETTLEMENT_TYPE.CREDIT &&
    CREDIT_UNSHIPPED_STATUS.has(order.value.status)
)
const isOrderEligible = computed(() =>
  order.value ? ALLOWED_ORDER_STATUS.has(order.value.status) && !isCreditUnshipped.value : false
)
const normalItems = computed<OrderItemVo[]>(() =>
  (order.value?.items ?? []).filter((item) => item.itemType !== ORDER_ITEM_TYPE.GIFT)
)
const hasGift = computed(() =>
  (order.value?.items ?? []).some((item) => item.itemType === ORDER_ITEM_TYPE.GIFT)
)

const isDamage = computed(() => returnType.value === RETURN_TYPE.DAMAGE_REFUND)

const selectedQty = (itemId: string | number): number => qtyMap[String(itemId)] ?? 0

function setQty(item: OrderItemVo, next: number): void {
  const max = item.qty
  if (next < 0) {
    qtyMap[String(item.id)] = 0
    return
  }
  if (next > max) {
    qtyMap[String(item.id)] = max
    uni.showToast({ title: `最多可退 ${max} 箱`, icon: 'none' })
    return
  }
  qtyMap[String(item.id)] = next
}

const selectedItems = computed(() =>
  normalItems.value
    .map((item) => ({ orderItemId: item.id, qty: selectedQty(item.id) }))
    .filter((item) => item.qty > 0)
)

async function loadOrder(): Promise<void> {
  if (!orderId.value) return
  loading.value = true
  loadError.value = ''
  try {
    await auth.ensureReady()
    const detail = await getStoreOrder(orderId.value, true)
    order.value = detail
    normalItems.value.forEach((item) => {
      qtyMap[String(item.id)] = 0
    })
    if (ALLOWED_ORDER_STATUS.has(detail.status) && !isCreditUnshipped.value) {
      if (SHIPPED_STATUS.has(detail.status)) {
        returnType.value = RETURN_TYPE.RETURN_GOODS
        giftMode.value = ''
      } else {
        returnType.value = RETURN_TYPE.DAMAGE_REFUND
        giftMode.value = GIFT_REFUND_MODE.DEDUCT_REFUND
      }
    }
  } catch (err) {
    const apiErr = err as ApiError
    loadError.value = apiErr?.message || '加载订单失败'
    order.value = null
  } finally {
    loading.value = false
  }
}

onLoad((options) => {
  orderId.value = String(options?.orderId ?? '')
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

function selectReturnType(type: ReturnType): void {
  if (type === RETURN_TYPE.RETURN_GOODS && !isShipped.value) {
    uni.showToast({ title: '仅已出库订单可申请整箱退货', icon: 'none' })
    return
  }
  returnType.value = type
  if (type === RETURN_TYPE.DAMAGE_REFUND) {
    // 硬禁：破损仅退款不得搭配 RETURN_GIFT
    giftMode.value = GIFT_REFUND_MODE.DEDUCT_REFUND
    if (evidences.value.length === 0) {
      // 等待用户拍照
    }
  } else if (giftMode.value === GIFT_REFUND_MODE.DEDUCT_REFUND && !hasGift.value) {
    giftMode.value = ''
  }
  submitError.value = ''
}

function selectGiftMode(mode: GiftRefundMode): void {
  if (isDamage.value && mode === GIFT_REFUND_MODE.RETURN_GIFT) {
    uni.showToast({ title: '破损仅退款禁止搭配退回赠品（RETURN_GIFT）', icon: 'none' })
    return
  }
  if (isDamage.value && mode !== GIFT_REFUND_MODE.DEDUCT_REFUND) {
    uni.showToast({ title: '破损仅退款仅支持赠品折价扣减', icon: 'none' })
    return
  }
  giftMode.value = mode
}

async function addDamageEvidence(): Promise<void> {
  if (uploadingEvidence.value) return
  if (!isDamage.value) return
  if (evidences.value.length >= 9) {
    uni.showToast({ title: '最多上传 9 张凭证照片', icon: 'none' })
    return
  }
  uploadingEvidence.value = true
  try {
    // 破损仅退款强制相机现拍
    const picked = await captureCameraImage()
    const item: EvidenceItem = { localPath: picked.tempFilePath, key: '', uploading: true }
    evidences.value.push(item)
    try {
      const uploaded = await uploadImage(UPLOAD_SCENE.RETURN_DAMAGE, picked.tempFilePath, true)
      item.key = uploaded.key
      item.uploading = false
      uni.showToast({ title: '凭证上传成功', icon: 'none' })
    } catch (err) {
      const apiErr = err as ApiError | Error
      item.uploading = false
      evidences.value = evidences.value.filter((e) => e !== item)
      uni.showToast({ title: apiErr.message || '凭证上传失败', icon: 'none', duration: 3000 })
    }
  } catch (err) {
    const message = err instanceof Error ? err.message : '拍照失败'
    if (!/cancel/i.test(message)) {
      uni.showToast({ title: message, icon: 'none' })
    }
  } finally {
    uploadingEvidence.value = false
  }
}

function removeEvidence(index: number): void {
  evidences.value.splice(index, 1)
}

async function handleSubmit(): Promise<void> {
  if (submitting.value || !order.value) return
  submitError.value = ''
  if (!isOrderEligible.value) {
    uni.showToast({ title: '当前订单状态不允许提交售后', icon: 'none' })
    return
  }
  if (!returnType.value) {
    uni.showToast({ title: '请选择售后类型', icon: 'none' })
    return
  }
  if (returnType.value === RETURN_TYPE.RETURN_GOODS && !isShipped.value) {
    uni.showToast({ title: '仅已出库订单可申请整箱退货', icon: 'none' })
    return
  }
  if (selectedItems.value.length === 0) {
    uni.showToast({ title: '请选择需要退货/退款的主品数量', icon: 'none' })
    return
  }
  if (isDamage.value) {
    const uploaded = evidences.value.filter((e) => e.key && !e.uploading)
    if (uploaded.length === 0) {
      uni.showToast({ title: '破损仅退款必须拍照并上传至少 1 张凭证', icon: 'none' })
      return
    }
    if (giftMode.value !== GIFT_REFUND_MODE.DEDUCT_REFUND) {
      submitError.value = '破损仅退款只能选择赠品折价扣减（DEDUCT_REFUND），禁止搭配 RETURN_GIFT'
      return
    }
  } else if (!giftMode.value) {
    uni.showToast({ title: '请选择破门槛赠品处理方式（退回赠品 / 折价扣减）', icon: 'none' })
    return
  }
  const uploadedImages = isDamage.value
    ? evidences.value.filter((e) => e.key && !e.uploading).map((e) => e.key)
    : undefined
  submitting.value = true
  try {
    const created = await createReturnOrder(
      {
        orderId: order.value.id,
        returnType: returnType.value,
        reason: reason.value.trim() || undefined,
        description: description.value.trim() || undefined,
        evidenceImages: uploadedImages,
        giftRefundMode: giftMode.value || undefined,
        items: selectedItems.value
      },
      true
    )
    uni.showModal({
      title: '售后申请已提交',
      content: `售后单号 ${created.returnNo}，请留意审核进度。`,
      showCancel: false,
      confirmText: '查看售后详情',
      success: () => {
        uni.redirectTo({ url: `/subpkg-biz/return-detail?id=${encodeURIComponent(String(created.id))}` })
      }
    })
  } catch (err) {
    const apiErr = err as ApiError
    if (apiErr?.code === ERROR_CODE.AUTH_NO_PERMISSION) {
      submitError.value = apiErr.message
    } else {
      submitError.value = apiErr?.message || '提交售后申请失败'
    }
    uni.showToast({ title: submitError.value, icon: 'none', duration: 3000 })
    if (
      apiErr?.code === ERROR_CODE.RETURN_GIFT_MODE_INVALID ||
      apiErr?.code === ERROR_CODE.RETURN_QTY_EXCEEDED
    ) {
      await loadOrder()
    }
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <view class="page return-create-page">
    <view v-if="loading" class="return-create-loading">
      <view class="skeleton return-create-skeleton" />
    </view>

    <view v-else-if="loadError || !order" class="empty-state">
      <view class="empty-state__icon">!</view>
      <view class="muted">{{ loadError || '订单不存在' }}</view>
    </view>

    <view v-else-if="!isOrderEligible" class="card return-block">
      <view class="return-block__title">
        {{ isCreditUnshipped ? '赊销订单未出库，暂不可申请售后' : '当前订单状态不允许提交售后' }}
      </view>
      <view class="muted">
        {{
          isCreditUnshipped
            ? '赊销订单在未出库（未生成月结账单）时不可提交售后，请返回订单详情由门店主账号（OWNER）取消订单释放冻结额度；出库后可申请售后。'
            : '仅已支付/已出库订单（待配货、配货中、已发货、已收货、已完成）可申请售后；待付款、待确认或已取消订单请直接取消/重新下单。'
        }}
      </view>
    </view>

    <template v-else>
      <view class="card return-order-card">
        <view class="return-order-card__head">
          <text class="return-order-card__title">订单 {{ order.orderNo }}</text>
          <text class="return-order-card__status">{{ order.status }}</text>
        </view>
        <view class="return-order-card__meta">
          <text>应付 ¥{{ order.totalAmount }}</text>
          <text v-if="order.settlementType === SETTLEMENT_TYPE.CREDIT"> · 月结赊销</text>
          <text v-else> · 现结</text>
        </view>
        <view class="return-rule-tip">
          规则提示：整箱退货（RETURN_GOODS）仅已出库订单开放；破损仅退款（DAMAGE_REFUND）必须相机拍照上传凭证，且硬禁搭配 RETURN_GIFT（仅可选择 DEDUCT_REFUND）；仅整单全部退完才退运费，部分退货/破损仅退款不退运费；金额与赠品欠款均由后端按订单快照重算。
        </view>
      </view>

      <!-- 售后类型 -->
      <view class="card return-section">
        <view class="return-section__title">售后类型</view>
        <view class="return-types">
          <view
            class="return-type"
            :class="{
              'is-active': returnType === RETURN_TYPE.RETURN_GOODS,
              'is-disabled': !isShipped
            }"
            @tap="selectReturnType(RETURN_TYPE.RETURN_GOODS)"
          >
            <view class="return-type__name">整箱退货（RETURN_GOODS）</view>
            <view class="return-type__desc">
              {{ isShipped ? '仅已出库订单可申请，退回仓库后按规则退款' : '当前订单未出库，整箱退货不开放' }}
            </view>
          </view>
          <view
            class="return-type"
            :class="{ 'is-active': returnType === RETURN_TYPE.DAMAGE_REFUND }"
            @tap="selectReturnType(RETURN_TYPE.DAMAGE_REFUND)"
          >
            <view class="return-type__name">破损仅退款（DAMAGE_REFUND）</view>
            <view class="return-type__desc">无需退回货物，必须拍照上传破损凭证（仅可 DEDUCT_REFUND）</view>
          </view>
        </view>
      </view>

      <!-- 破损凭证上传 -->
      <view v-if="isDamage" class="card return-section">
        <view class="return-section__title">破损凭证照片 <text class="return-required">*</text></view>
        <view class="muted return-section__hint">
          破损仅退款必须相机现拍并上传至少 1 张凭证（scene=RETURN_DAMAGE，最多 9 张，单张 ≤5MB）。
        </view>
        <view class="evidence-list">
          <view v-for="(item, index) in evidences" :key="index" class="evidence-item">
            <image class="evidence-item__img" :src="item.localPath" mode="aspectFill" />
            <view v-if="item.uploading" class="evidence-item__mask">上传中…</view>
            <view v-else class="evidence-item__remove" @tap.stop="removeEvidence(index)">×</view>
          </view>
          <view v-if="evidences.length < 9" class="evidence-add" @tap="addDamageEvidence">
            <text class="evidence-add__plus">+</text>
            <text class="evidence-add__text">{{ uploadingEvidence ? '处理中…' : '相机拍照上传' }}</text>
          </view>
        </view>
      </view>

      <!-- 主品明细 -->
      <view class="card return-section">
        <view class="return-section__title">选择退货/退款商品与数量</view>
        <view v-if="normalItems.length === 0" class="muted">订单暂无可退主品</view>
        <view v-for="item in normalItems" :key="String(item.id)" class="return-item">
          <view class="return-item__main">
            <view class="return-item__name ellipsis">{{ item.skuName }}</view>
            <view class="return-item__sub">
              <text class="num">¥{{ item.unitPrice }}/箱</text>
              <text> · 共购 {{ item.qty }} 箱{{ item.spec ? ` · ${item.spec}` : '' }}</text>
            </view>
          </view>
          <Stepper :value="selectedQty(item.id)" @change="(next) => setQty(item, next)" />
        </view>
        <view class="return-selected-tip">
          已选 {{ selectedItems.length }} 种主品，共 {{ selectedItems.reduce((sum, item) => sum + item.qty, 0) }} 箱
        </view>
      </view>

      <!-- 破门槛赠品处理方式 -->
      <view class="card return-section">
        <view class="return-section__title">破门槛赠品处理方式 {{ isDamage ? '' : '（二选一）' }}</view>
        <view class="muted return-section__hint">
          {{
            isDamage
              ? '破损仅退款硬禁搭配 RETURN_GIFT，系统已锁定为 DEDUCT_REFUND；如订单无赠品或无破门槛情形由后端核验。'
              : hasGift
                ? '本单含满赠赠品：退货后若未达门槛，请选择退回赠品（RETURN_GIFT）或折价扣减（DEDUCT_REFUND）。'
                : '本单未含赠品，仍请确认赠品处理方式后提交。'
          }}
        </view>
        <view class="gift-modes">
          <view
            class="gift-mode"
            :class="{
              'is-active': giftMode === GIFT_REFUND_MODE.RETURN_GIFT,
              'is-disabled': isDamage
            }"
            @tap="selectGiftMode(GIFT_REFUND_MODE.RETURN_GIFT)"
          >
            <view class="gift-mode__name">退回赠品（RETURN_GIFT）</view>
            <view class="gift-mode__desc">
              {{ isDamage ? '破损仅退款禁止选择' : '审核通过后需退回相应赠品，仓库收货完成' }}
            </view>
          </view>
          <view
            class="gift-mode"
            :class="{ 'is-active': giftMode === GIFT_REFUND_MODE.DEDUCT_REFUND }"
            @tap="selectGiftMode(GIFT_REFUND_MODE.DEDUCT_REFUND)"
          >
            <view class="gift-mode__name">折价扣减（DEDUCT_REFUND）</view>
            <view class="gift-mode__desc">按赠品参考价折价扣减，可能形成赠品欠款（以后端重算为准）</view>
          </view>
        </view>
      </view>

      <!-- 原因与说明 -->
      <view class="card return-section">
        <view class="return-section__title">原因与说明</view>
        <view class="return-field">
          <text class="return-field__label">申请原因（可选）</text>
          <input v-model="reason" class="return-field__input" maxlength="255" placeholder="如：包装破损 / 临期 / 滞销等" />
        </view>
        <view class="return-field">
          <text class="return-field__label">详细描述（可选）</text>
          <textarea
            v-model="description"
            class="return-field__textarea"
            maxlength="500"
            placeholder="请描述具体问题，便于平台审核"
            auto-height
          />
        </view>
      </view>

      <view v-if="submitError" class="return-submit-error">{{ submitError }}</view>

      <view class="btn-primary return-submit" :class="{ 'is-disabled': submitting }" @tap="handleSubmit">
        <text>{{ submitting ? '提交中…' : '提交售后申请' }}</text>
      </view>
    </template>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.return-create-page {
  padding: 20rpx $page-pad 64rpx;
}

.return-create-skeleton {
  height: 260rpx;
  border-radius: $r-lg;
}

.return-block {
  margin-top: 40rpx;
  padding: 32rpx 24rpx;
  text-align: center;
}

.return-block__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 10rpx;
}

.card {
  margin-bottom: 16rpx;
}

.return-order-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.return-order-card__title {
  font-size: $fs-list;
  font-weight: $fw-semibold;
  color: $text-1;
}

.return-order-card__status {
  font-size: $fs-sm;
  color: $brand-700;
}

.return-order-card__meta {
  margin-top: 8rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.return-rule-tip {
  margin-top: 14rpx;
  padding: 16rpx 20rpx;
  border-radius: $r-md;
  background: $amber-50;
  color: $amber-700;
  font-size: $fs-aux;
  line-height: 1.7;
}

.return-section__title {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 10rpx;
}

.return-section__hint {
  line-height: 1.6;
  margin-bottom: 12rpx;
}

.return-required {
  color: $danger-500;
}

.return-types,
.gift-modes {
  display: flex;
  flex-direction: column;
  gap: 12rpx;
  margin-top: 12rpx;
}

.return-type,
.gift-mode {
  min-height: $hit-min;
  padding: 18rpx 20rpx;
  border-radius: $r-md;
  border: 2rpx solid $border-subtle;
  background: $gray-50;
}

.return-type.is-active,
.gift-mode.is-active {
  border-color: $brand-600;
  background: $brand-50;
}

.return-type.is-disabled,
.gift-mode.is-disabled {
  opacity: 0.55;
}

.return-type__name,
.gift-mode__name {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
}

.return-type__desc,
.gift-mode__desc {
  margin-top: 6rpx;
  font-size: $fs-sm;
  color: $text-3;
  line-height: 1.5;
}

.evidence-list {
  display: flex;
  flex-wrap: wrap;
  gap: 16rpx;
  margin-top: 12rpx;
}

.evidence-item {
  width: 180rpx;
  height: 180rpx;
  border-radius: $r-md;
  overflow: hidden;
  position: relative;
  border: 2rpx solid $border-subtle;
}

.evidence-item__img {
  width: 100%;
  height: 100%;
}

.evidence-item__mask {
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

.evidence-item__remove {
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

.evidence-add {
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

.evidence-add__plus {
  font-size: 48rpx;
  color: $brand-600;
  line-height: 1;
}

.evidence-add__text {
  font-size: $fs-aux;
  color: $text-3;
}

.return-item {
  display: flex;
  align-items: center;
  gap: 12rpx;
  padding: 16rpx 0;
  border-top: 2rpx solid $border-subtle;
}

.return-item__main {
  flex: 1;
  min-width: 0;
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

.return-selected-tip {
  margin-top: 12rpx;
  font-size: $fs-sm;
  color: $brand-700;
}

.return-field {
  margin-top: 14rpx;
}

.return-field__label {
  display: block;
  font-size: $fs-sm;
  color: $text-3;
  margin-bottom: 8rpx;
}

.return-field__input {
  height: $hit-min;
  padding: 0 24rpx;
  border-radius: $r-md;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  font-size: $fs-base;
  color: $text-1;
}

.return-field__textarea {
  width: 100%;
  min-height: 140rpx;
  padding: 20rpx 24rpx;
  border-radius: $r-md;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  font-size: $fs-base;
  color: $text-1;
  line-height: 1.5;
}

.return-submit-error {
  margin-bottom: 16rpx;
  padding: 16rpx 20rpx;
  border-radius: $r-md;
  background: $danger-50;
  border: 2rpx solid $danger-200;
  color: $danger-700;
  font-size: $fs-sm;
  line-height: 1.5;
}

.return-submit {
  margin-top: 8rpx;
}
</style>
