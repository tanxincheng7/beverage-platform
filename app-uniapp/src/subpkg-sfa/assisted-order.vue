<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { onShareAppMessage } from '@dcloudio/uni-app'
import { getStoreDetail } from '@/api/customer'
import { createAssistedOrder } from '@/api/sfa'
import type { StoreDetailVo } from '@/types/auth'
import type { AssistedOrderVo } from '@/types/sfa'
import type { DeliveryType, PayChannel } from '@/types/order'
import { useAuthStore } from '@/stores/auth'
import { DELIVERY_TYPE, ERROR_CODE, ROLE_CODE, SETTLEMENT_TYPE } from '@/constants/enums'
import { availablePayChannels, defaultPayChannel } from '@/utils/platform'
import { statusLabel } from '@/utils/labels'
import { ApiError } from '@/utils/request'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const isMpWeixinTip =
  '微信小程序内可点击右上角“…”转发分享卡片给门店店主；其他端请复制分享信息发送给门店主账号。'
const isSalesman = computed(() => auth.roles.includes(ROLE_CODE.SALESMAN))

const storeIdInput = ref('')
const storeLookupLoading = ref(false)
const storeLookupError = ref('')
const store = ref<StoreDetailVo | null>(null)

interface SkuRow {
  key: number
  skuId: string
  qty: string
}
let rowSeed = 1
const rows = ref<SkuRow[]>([{ key: rowSeed, skuId: '', qty: '1' }])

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

function addRow(): void {
  if (rows.value.length >= 20) {
    uni.showToast({ title: '最多添加 20 行商品', icon: 'none' })
    return
  }
  rowSeed += 1
  rows.value.push({ key: rowSeed, skuId: '', qty: '1' })
}

function removeRow(index: number): void {
  if (rows.value.length <= 1) {
    rows.value[0].skuId = ''
    rows.value[0].qty = '1'
    return
  }
  rows.value.splice(index, 1)
}

async function lookupStore(): Promise<void> {
  if (storeLookupLoading.value) return
  const raw = storeIdInput.value.trim()
  if (!/^\d+$/.test(raw)) {
    storeLookupError.value = '请输入数字门店 ID'
    store.value = null
    return
  }
  storeLookupLoading.value = true
  storeLookupError.value = ''
  try {
    await auth.ensureReady()
    if (!auth.bootstrapped) {
      await auth.bootstrap().catch(() => undefined)
    }
    if (!isSalesman.value) {
      storeLookupError.value = '仅业务员（SALESMAN）可使用代下单功能'
      store.value = null
      return
    }
    store.value = await getStoreDetail(raw, true)
  } catch (err) {
    const apiErr = err as ApiError
    store.value = null
    storeLookupError.value =
      apiErr?.status === 403 || apiErr?.code === ERROR_CODE.AUTH_NO_PERMISSION
        ? '未查询到名下归属门店（仅可为本人的归属门店代下单）'
        : apiErr?.message || '查询门店失败'
  } finally {
    storeLookupLoading.value = false
  }
}

function selectPayChannel(channel: PayChannel): void {
  payChannel.value = channel
}

function validateItems(): Array<{ skuId: string; qty: number }> | null {
  const items: Array<{ skuId: string; qty: number }> = []
  for (let i = 0; i < rows.value.length; i += 1) {
    const row = rows.value[i]
    const skuId = row.skuId.trim()
    if (!skuId) continue
    if (!/^\d+$/.test(skuId)) {
      uni.showToast({ title: `第 ${i + 1} 行 SKU ID 需为数字`, icon: 'none' })
      return null
    }
    const qtyNum = Number(row.qty)
    if (!Number.isInteger(qtyNum) || qtyNum < 1) {
      uni.showToast({ title: `第 ${i + 1} 行箱数需为大于 0 的整数`, icon: 'none' })
      return null
    }
    items.push({ skuId, qty: qtyNum })
  }
  if (items.length === 0) {
    uni.showToast({ title: '请至少填写一行 SKU ID 与箱数', icon: 'none' })
    return null
  }
  return items
}

async function handleSubmit(): Promise<void> {
  if (submitting.value) return
  submitError.value = ''
  if (!isSalesman.value) {
    uni.showToast({ title: '仅业务员（SALESMAN）可使用代下单', icon: 'none' })
    return
  }
  if (!store.value) {
    uni.showToast({ title: '请先查询并确认归属门店', icon: 'none' })
    return
  }
  const items = validateItems()
  if (!items) return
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
        items,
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
  rows.value = [{ key: ++rowSeed, skuId: '', qty: '1' }]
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
          当前后端未提供业务员名下门店列表与跨店 SKU 选品/报价查询接口，本页采用“手工输入归属门店 ID 查询 + 手工填写 SKU ID 与箱数”方式；价格、赠品、运费与应付金额全部由后端在提交时重算，最终以后端返回金额为准。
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
        <!-- 门店 -->
        <view class="card assisted-section">
          <view class="assisted-section__title">1. 选择归属门店</view>
          <view class="assisted-section__hint">
            输入归属门店 ID 查询（仅可为本人的归属门店代下单）；后端将校验门店归属业务员。
          </view>
          <view class="assisted-lookup">
            <input
              v-model="storeIdInput"
              class="assisted-input assisted-lookup__input"
              type="number"
              maxlength="20"
              placeholder="请输入归属门店 ID"
            />
            <view class="btn-primary assisted-lookup__btn" :class="{ 'is-disabled': storeLookupLoading }" @tap="lookupStore">
              <text>{{ storeLookupLoading ? '查询中…' : '查询门店' }}</text>
            </view>
          </view>
          <view v-if="storeLookupError" class="assisted-error">{{ storeLookupError }}</view>
          <view v-if="store" class="store-summary">
            <view class="store-summary__name">{{ store.storeName }}</view>
            <view class="store-summary__meta">
              <text class="num">{{ store.storeNo }}</text>
              <text> · ID {{ store.id }}</text>
              <text v-if="store.authStatus"> · {{ statusLabel(store.authStatus) }}</text>
            </view>
            <view class="store-summary__meta">
              {{ store.provinceName || '' }}{{ store.cityName || '' }}{{ store.address || '' }}
            </view>
          </view>
        </view>

        <!-- SKU 明细 -->
        <view class="card assisted-section">
          <view class="assisted-section__title">2. 填写 SKU 与箱数</view>
          <view class="assisted-section__hint">
            每行填写一个 SKU ID 与整箱数量（正整数）；后端提交时重算价格、赠品与运费，前端不展示/不提交任何金额。
          </view>
          <view v-for="(row, index) in rows" :key="row.key" class="sku-row">
            <view class="sku-row__index">{{ index + 1 }}</view>
            <input
              v-model="row.skuId"
              class="assisted-input sku-row__sku"
              type="number"
              maxlength="20"
              placeholder="SKU ID"
            />
            <input
              v-model="row.qty"
              class="assisted-input sku-row__qty"
              type="number"
              maxlength="6"
              placeholder="箱数"
            />
            <view class="sku-row__remove" @tap="removeRow(index)">
              <text>删除</text>
            </view>
          </view>
          <view class="btn-ghost sku-add" @tap="addRow">
            <text>+ 添加一行 SKU</text>
          </view>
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

        <view class="btn-primary assisted-submit" :class="{ 'is-disabled': submitting }" @tap="handleSubmit">
          <text>{{ submitting ? '生成中…' : settlementType === SETTLEMENT_TYPE.CREDIT ? '生成待确认代下单' : '生成待付款代下单' }}</text>
        </view>
      </template>
    </template>

    <PrivacyGate />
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
</style>
