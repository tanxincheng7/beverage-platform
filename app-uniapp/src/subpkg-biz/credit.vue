<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import {
  getStoreCreditAccount,
  listCreditBills,
  getCreditBillDetail,
  listCreditLedger,
  getPrepayAccount,
  listPrepayLedger,
  listCreditRepayments,
  createOnlineRepayment,
  createOfflineRepayment
} from '@/api/credit'
import type {
  CreditAccountVo,
  CreditBillDetailVo,
  CreditBillVo,
  CreditLedgerVo,
  CreditRepaymentVo,
  PrepayAccountVo,
  PrepayLedgerVo
} from '@/types/credit'
import { useAuthStore } from '@/stores/auth'
import {
  CREDIT_ACCOUNT_STATUS,
  ERROR_CODE,
  PAY_CHANNEL,
  UPLOAD_SCENE
} from '@/constants/enums'
import { compareMoney, generateRequestNo, isPositiveMoney, percentOf } from '@/utils/money'
import { statusLabel } from '@/utils/labels'
import { availableOnlineRepayChannels, pickLocalImage, requestNativePayment } from '@/utils/platform'
import type { PayChannel } from '@/types/order'
import { uploadImage } from '@/utils/upload'
import { ApiError } from '@/utils/request'
import StatusBadge from '@/components/StatusBadge.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const isOwner = computed(() => auth.isOwner && Boolean(auth.storeContext))

const loading = ref(true)
const loadError = ref('')
const accountState = ref<'IDLE' | 'LOADED' | 'NO_ACCOUNT' | 'ERROR'>('IDLE')
const account = ref<CreditAccountVo | null>(null)

const prepay = ref<PrepayAccountVo | null>(null)
const prepayLoaded = ref(false)
const prepayUnavailable = ref(false)

const bills = ref<CreditBillVo[]>([])
const ledger = ref<CreditLedgerVo[]>([])
const prepayLedger = ref<PrepayLedgerVo[]>([])
const repayments = ref<CreditRepaymentVo[]>([])

const activeTab = ref<'bills' | 'creditLedger' | 'prepayLedger' | 'repayments'>('bills')

const expandedBillId = ref('')
const billDetail = ref<CreditBillDetailVo | null>(null)
const billDetailLoading = ref(false)

const TABS: Array<{ value: 'bills' | 'creditLedger' | 'prepayLedger' | 'repayments'; label: string }> = [
  { value: 'bills', label: '月结账单' },
  { value: 'creditLedger', label: '授信流水' },
  { value: 'prepayLedger', label: '预存流水' },
  { value: 'repayments', label: '还款记录' }
]

const creditDanger = computed(() => {
  const acc = account.value
  if (!acc) return false
  return (
    acc.manualFrozen ||
    acc.overdueLocked ||
    acc.status === CREDIT_ACCOUNT_STATUS.FROZEN ||
    acc.status === CREDIT_ACCOUNT_STATUS.OVERDUE_LOCKED
  )
})

const creditStatusText = computed(() => {
  const acc = account.value
  if (!acc) return ''
  if (acc.overdueLocked || acc.status === CREDIT_ACCOUNT_STATUS.OVERDUE_LOCKED) return '逾期锁定'
  if (acc.manualFrozen || acc.status === CREDIT_ACCOUNT_STATUS.FROZEN) return '人工冻结'
  if (acc.status === CREDIT_ACCOUNT_STATUS.NORMAL) return '账户正常'
  return acc.status
})

const creditUsedPercent = computed(() => {
  const acc = account.value
  if (!acc) return 0
  if ((compareMoney(acc.totalCredit, '0.00') ?? 0) <= 0) return 0
  return Math.min(100, Math.max(0, percentOf(acc.usedAmount, acc.totalCredit)))
})

function channelLabel(channel: string): string {
  if (channel === PAY_CHANNEL.WECHAT_JSAPI) return '微信小程序支付'
  if (channel === PAY_CHANNEL.WECHAT_APP) return '微信 App 支付'
  if (channel === PAY_CHANNEL.ALIPAY_APP) return '支付宝 App 支付'
  if (channel === PAY_CHANNEL.OFFLINE_TRANSFER) return '对公转账回单'
  return channel
}

function isNegativeAmount(value: string): boolean {
  return (compareMoney(value, '0.00') ?? 0) < 0
}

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
    try {
      account.value = await getStoreCreditAccount(true)
      accountState.value = 'LOADED'
    } catch (err) {
      const apiErr = err as ApiError
      account.value = null
      accountState.value = apiErr?.code === ERROR_CODE.CREDIT_ACCOUNT_NOT_FOUND ? 'NO_ACCOUNT' : 'ERROR'
    }
    const tasks: Array<Promise<unknown>> = [
      getPrepayAccount(true)
        .then((res) => {
          prepay.value = res
          prepayLoaded.value = true
          prepayUnavailable.value = false
        })
        .catch(() => {
          prepay.value = null
          prepayLoaded.value = true
          prepayUnavailable.value = true
        }),
      listPrepayLedger()
        .then((res) => {
          prepayLedger.value = res
        })
        .catch(() => {
          prepayLedger.value = []
        })
    ]
    if (accountState.value === 'LOADED') {
      tasks.push(
        listCreditBills()
          .then((res) => {
            bills.value = res
          })
          .catch(() => {
            bills.value = []
          }),
        listCreditLedger()
          .then((res) => {
            ledger.value = res
          })
          .catch(() => {
            ledger.value = []
          }),
        listCreditRepayments()
          .then((res) => {
            repayments.value = res
          })
          .catch(() => {
            repayments.value = []
          })
      )
    } else {
      bills.value = []
      ledger.value = []
      repayments.value = []
      loadError.value = accountState.value === 'NO_ACCOUNT' ? '' : '授信账户查询失败，请稍后重试'
    }
    await Promise.allSettled(tasks)
  } catch (err) {
    loadError.value = err instanceof Error ? err.message : '加载失败'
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

async function toggleBill(bill: CreditBillVo): Promise<void> {
  const id = String(bill.id)
  if (expandedBillId.value === id) {
    expandedBillId.value = ''
    billDetail.value = null
    return
  }
  expandedBillId.value = id
  billDetail.value = null
  billDetailLoading.value = true
  try {
    billDetail.value = await getCreditBillDetail(bill.id)
  } catch (err) {
    const apiErr = err as ApiError
    uni.showToast({ title: apiErr?.message || '加载账单明细失败', icon: 'none' })
    expandedBillId.value = ''
  } finally {
    billDetailLoading.value = false
  }
}

// ---------- 还款弹窗 ----------
const onlineChannels = computed(() =>
  availableOnlineRepayChannels().map((c) => ({ value: c.value as PayChannel, label: c.label }))
)

interface ReceiptItem {
  localPath: string
  key: string
  uploading: boolean
}

const repayVisible = ref(false)
const repayMode = ref<'ONLINE' | 'OFFLINE'>('OFFLINE')
const repayAmount = ref('')
const repayChannel = ref<PayChannel>(PAY_CHANNEL.WECHAT_JSAPI)
const repayRemark = ref('')
const repayRequestNo = ref('')
const repayReceipts = ref<ReceiptItem[]>([])
const repayUploading = ref(false)
const repaySubmitting = ref(false)
const repayError = ref('')

function openRepay(): void {
  if (accountState.value !== 'LOADED') {
    uni.showToast({ title: '当前门店未开立授信账户，暂不可还款', icon: 'none' })
    return
  }
  repayMode.value = onlineChannels.value.length > 0 ? 'ONLINE' : 'OFFLINE'
  repayAmount.value = ''
  repayRemark.value = ''
  repayReceipts.value = []
  repayError.value = ''
  repayChannel.value = onlineChannels.value[0]?.value ?? PAY_CHANNEL.WECHAT_JSAPI
  repayRequestNo.value = generateRequestNo('REPAY')
  repayVisible.value = true
}

function closeRepay(): void {
  if (repaySubmitting.value) return
  repayVisible.value = false
}

function selectRepayMode(mode: 'ONLINE' | 'OFFLINE'): void {
  if (mode === 'ONLINE' && onlineChannels.value.length === 0) {
    uni.showToast({ title: '当前端不支持线上还款，请使用对公回单', icon: 'none' })
    return
  }
  repayMode.value = mode
  repayError.value = ''
}

async function addRepayReceipt(): Promise<void> {
  if (repayUploading.value) return
  if (repayReceipts.value.length >= 9) {
    uni.showToast({ title: '最多上传 9 张回单', icon: 'none' })
    return
  }
  repayUploading.value = true
  try {
    const picked = await pickLocalImage()
    const item: ReceiptItem = { localPath: picked.tempFilePath, key: '', uploading: true }
    repayReceipts.value.push(item)
    try {
      const uploaded = await uploadImage(UPLOAD_SCENE.PAYMENT_PROOF, picked.tempFilePath, true)
      item.key = uploaded.key
      item.uploading = false
    } catch (err) {
      const apiErr = err as ApiError | Error
      repayReceipts.value = repayReceipts.value.filter((r) => r !== item)
      uni.showToast({ title: apiErr.message || '回单上传失败', icon: 'none', duration: 3000 })
    }
  } catch (err) {
    const message = err instanceof Error ? err.message : '选择回单图片失败'
    if (!/cancel/i.test(message)) {
      uni.showToast({ title: message, icon: 'none' })
    }
  } finally {
    repayUploading.value = false
  }
}

function removeRepayReceipt(index: number): void {
  repayReceipts.value.splice(index, 1)
}

async function submitRepay(): Promise<void> {
  if (repaySubmitting.value) return
  const amount = repayAmount.value.trim()
  if (!isPositiveMoney(amount)) {
    repayError.value = '请输入大于 0 的还款金额（最多两位小数）'
    return
  }
  if (!repayRequestNo.value) {
    repayRequestNo.value = generateRequestNo('REPAY')
  }
  repayError.value = ''
  if (repayMode.value === 'ONLINE') {
    if (!onlineChannels.value.some((c) => c.value === repayChannel.value)) {
      repayError.value = '当前端不支持所选线上还款渠道'
      return
    }
    repaySubmitting.value = true
    try {
      const vo = await createOnlineRepayment(
        {
          amount,
          channel: repayChannel.value as 'WECHAT_JSAPI' | 'WECHAT_APP' | 'ALIPAY_APP',
          requestNo: repayRequestNo.value
        },
        true
      )
      await requestNativePayment(repayChannel.value, vo.payParams || {})
      repayVisible.value = false
      uni.showModal({
        title: '还款已发起',
        content: `还款单 ${vo.repaymentNo} 支付结果以平台核销状态为准，可在还款记录查看。`,
        showCancel: false,
        confirmText: '我知道了',
        success: () => {
          void load()
        }
      })
    } catch (err) {
      const message = err instanceof Error ? err.message : '线上还款失败'
      if (/cancel|取消/i.test(message)) {
        repayError.value = '支付未完成，可重试或改用对公回单'
      } else {
        repayError.value = message
        uni.showToast({ title: message, icon: 'none', duration: 3000 })
      }
    } finally {
      repaySubmitting.value = false
    }
    return
  }
  const uploaded = repayReceipts.value.filter((r) => r.key && !r.uploading)
  if (uploaded.length === 0) {
    repayError.value = '请至少上传一张对公还款回单'
    return
  }
  repaySubmitting.value = true
  try {
    await createOfflineRepayment(
      {
        amount,
        requestNo: repayRequestNo.value,
        receiptUrls: uploaded.map((r) => r.key),
        remark: repayRemark.value.trim() || undefined
      },
      true
    )
    repayVisible.value = false
    uni.showModal({
      title: '还款回单已提交',
      content: '回单已提交，等待平台财务核销；核销通过后自动冲减欠款。',
      showCancel: false,
      confirmText: '我知道了',
      success: () => {
        void load()
      }
    })
  } catch (err) {
    const apiErr = err as ApiError
    repayError.value = apiErr?.message || '还款回单提交失败'
    uni.showToast({ title: repayError.value, icon: 'none', duration: 3000 })
  } finally {
    repaySubmitting.value = false
  }
}
</script>

<template>
  <view class="page credit-page">
    <view v-if="loading && accountState === 'IDLE'" class="credit-loading">
      <view class="skeleton credit-skeleton" />
      <view class="skeleton credit-skeleton credit-skeleton--short" />
    </view>

    <template v-else-if="!isOwner">
      <view class="card owner-only">
        <view class="owner-only__title">仅门店主账号（OWNER）可查看月结赊销与预存款</view>
        <view class="muted">当前账号为门店店员（STAFF）或未关联门店，请联系店主处理账单与还款。</view>
      </view>
    </template>

    <template v-else>
      <!-- 额度卡：实心 #0A72E0，冻结/逾期变 #E5484D -->
      <view class="credit-card" :class="{ 'credit-card--danger': creditDanger }">
        <view class="credit-card__head">
          <text class="credit-card__title">月结赊销额度</text>
          <text v-if="accountState === 'LOADED' && account" class="credit-card__badge">{{ creditStatusText }}</text>
          <text v-else-if="accountState === 'NO_ACCOUNT'" class="credit-card__badge">未开户</text>
          <text v-else-if="accountState === 'ERROR'" class="credit-card__badge">查询失败</text>
          <text v-else class="credit-card__badge">加载中</text>
        </view>
        <template v-if="accountState === 'LOADED' && account">
          <view class="credit-card__label">可用额度（元）</view>
          <view class="credit-card__available num">{{ account.availableAmount }}</view>
          <view class="credit-card__bar">
            <view class="credit-card__bar-fill" :style="{ width: `${creditUsedPercent}%` }" />
          </view>
          <view class="credit-card__grid">
            <view class="credit-card__cell">
              <text class="credit-card__cell-label">总额度</text>
              <text class="credit-card__cell-value num">¥{{ account.totalCredit }}</text>
            </view>
            <view class="credit-card__cell">
              <text class="credit-card__cell-label">已用</text>
              <text class="credit-card__cell-value num">¥{{ account.usedAmount }}</text>
            </view>
            <view class="credit-card__cell">
              <text class="credit-card__cell-label">冻结中</text>
              <text class="credit-card__cell-value num">¥{{ account.frozenAmount }}</text>
            </view>
          </view>
          <view v-if="creditDanger" class="credit-card__warning">
            {{
              account.overdueLocked || account.status === CREDIT_ACCOUNT_STATUS.OVERDUE_LOCKED
                ? '账户已逾期锁定，暂停赊销下单，请尽快结清逾期账单'
                : '账户已被人工冻结，暂不可赊销下单'
            }}
          </view>
          <view class="credit-card__actions">
            <view class="credit-card__btn" @tap="openRepay">
              <text>立即还款</text>
            </view>
          </view>
        </template>
        <template v-else-if="accountState === 'NO_ACCOUNT'">
          <view class="credit-card__empty">当前门店尚未开立授信账户，请联系平台财务开户后再使用月结赊销。</view>
        </template>
        <template v-else-if="accountState === 'ERROR'">
          <view class="credit-card__empty">授信账户查询失败，请稍后重试。</view>
          <view class="credit-card__actions">
            <view class="credit-card__btn" @tap="load">
              <text>重新加载</text>
            </view>
          </view>
        </template>
        <template v-else>
          <view class="credit-card__empty">正在查询授信账户…</view>
        </template>
      </view>

      <!-- 预存款余额 -->
      <view class="card prepay-card">
        <view class="prepay-card__head">
          <text class="prepay-card__title">预存款账户</text>
          <text v-if="prepayUnavailable" class="prepay-card__status">未开通</text>
          <text v-else-if="prepay" class="prepay-card__status">可用余额</text>
          <text v-else class="prepay-card__status">加载中</text>
        </view>
        <template v-if="prepay">
          <view class="prepay-card__balance num">¥{{ prepay.balance }}</view>
          <view class="prepay-card__meta">
            <text class="num">累计转入 ¥{{ prepay.totalIn }}</text>
            <text class="num">累计转出 ¥{{ prepay.totalOut }}</text>
          </view>
        </template>
        <view v-else-if="prepayUnavailable" class="muted prepay-card__empty">
          当前门店暂无预存款账户，如有预存需求请联系平台财务。
        </view>
        <view v-else class="muted prepay-card__empty">正在查询预存款账户…</view>
      </view>

      <view v-if="loadError" class="card credit-error">
        <text>{{ loadError }}</text>
      </view>

      <!-- 流水 / 账单 / 还款 Tab -->
      <scroll-view scroll-x class="credit-tabs" :show-scrollbar="false">
        <view class="credit-tabs__inner">
          <view
            v-for="tab in TABS"
            :key="tab.value"
            class="credit-tab"
            :class="{ 'is-active': activeTab === tab.value }"
            @tap="activeTab = tab.value"
          >
            <text>{{ tab.label }}</text>
          </view>
        </view>
      </scroll-view>

      <view v-if="activeTab === 'bills'" class="credit-panel">
        <view v-if="accountState !== 'LOADED'" class="empty-state">
          <view class="empty-state__icon">账</view>
          <view class="muted">未开立授信账户，暂无月结账单</view>
        </view>
        <view v-else-if="bills.length === 0" class="empty-state">
          <view class="empty-state__icon">账</view>
          <view class="muted">暂无月结账单</view>
        </view>
        <template v-else>
          <view v-for="bill in bills" :key="String(bill.id)" class="card bill-card">
            <view class="bill-card__head" @tap="toggleBill(bill)">
              <view class="bill-card__main">
                <view class="bill-card__title-row">
                  <text class="bill-card__title">账期 {{ bill.billMonth }}</text>
                  <StatusBadge :status="bill.status" :label="statusLabel(bill.status)" />
                  <StatusBadge v-if="bill.overdueFlag" status="OVERDUE_LOCKED" label="已逾期" />
                </view>
                <view class="bill-card__meta">
                  <text class="num">账单号 {{ bill.billNo }}</text>
                  <text>到期日 {{ bill.dueDate }}</text>
                </view>
              </view>
              <text class="bill-card__arrow">{{ expandedBillId === String(bill.id) ? '▴' : '▾' }}</text>
            </view>
            <view class="bill-card__amounts">
              <view class="bill-card__amount-item">
                <text class="bill-card__amount-label">应还</text>
                <text class="num bill-card__amount-value">¥{{ bill.totalAmount }}</text>
              </view>
              <view class="bill-card__amount-item">
                <text class="bill-card__amount-label">已还</text>
                <text class="num bill-card__amount-value">¥{{ bill.paidAmount }}</text>
              </view>
              <view class="bill-card__amount-item">
                <text class="bill-card__amount-label">未还</text>
                <text class="num bill-card__amount-value bill-card__amount-value--unpaid">¥{{ bill.unpaidAmount }}</text>
              </view>
            </view>

            <view v-if="expandedBillId === String(bill.id)" class="bill-detail">
              <view class="bill-detail__title">关联订单</view>
              <view v-if="billDetailLoading" class="muted bill-detail__empty">正在加载关联订单…</view>
              <view v-else-if="!billDetail || billDetail.orders.length === 0" class="muted bill-detail__empty">
                暂无关联订单
              </view>
              <view v-else>
                <view v-for="ord in billDetail.orders" :key="String(ord.id)" class="bill-order">
                  <view class="bill-order__main">
                    <text class="bill-order__no num">{{ ord.orderNo }}</text>
                    <text class="bill-order__amount num">¥{{ ord.amount }}</text>
                  </view>
                  <text class="bill-order__status" :class="{ 'is-paid': ord.paidOff }">
                    {{ ord.paidOff ? '已核销' : '未核销' }}
                  </text>
                </view>
              </view>
            </view>
          </view>
        </template>
      </view>

      <view v-else-if="activeTab === 'creditLedger'" class="credit-panel">
        <view v-if="ledger.length === 0" class="empty-state">
          <view class="empty-state__icon">流</view>
          <view class="muted">暂无授信流水</view>
        </view>
        <view v-else class="card ledger-card">
          <view v-for="item in ledger" :key="String(item.id)" class="ledger-row">
            <view class="ledger-row__main">
              <view class="ledger-row__title">
                <text>{{ item.bizType }}</text>
                <text v-if="item.bizNo" class="ledger-row__no num">{{ item.bizNo }}</text>
              </view>
              <view class="ledger-row__meta">
                <text>{{ item.createTime || '—' }}</text>
                <text v-if="item.remark"> · {{ item.remark }}</text>
              </view>
              <view class="ledger-row__after num">
                余可用 ¥{{ item.availableAmountAfter }} · 已用 ¥{{ item.usedAmountAfter }}
              </view>
            </view>
            <text
              class="ledger-row__change num"
              :class="isNegativeAmount(item.changeAmount) ? 'ledger-row__change--minus' : 'ledger-row__change--plus'"
            >
              {{ isNegativeAmount(item.changeAmount) ? '' : '+' }}¥{{ item.changeAmount }}
            </text>
          </view>
        </view>
      </view>

      <view v-else-if="activeTab === 'prepayLedger'" class="credit-panel">
        <view v-if="prepayLedger.length === 0" class="empty-state">
          <view class="empty-state__icon">流</view>
          <view class="muted">暂无预存款流水</view>
        </view>
        <view v-else class="card ledger-card">
          <view v-for="item in prepayLedger" :key="String(item.id)" class="ledger-row">
            <view class="ledger-row__main">
              <view class="ledger-row__title">
                <text>{{ item.bizType }}</text>
                <text v-if="item.bizNo" class="ledger-row__no num">{{ item.bizNo }}</text>
              </view>
              <view class="ledger-row__meta">
                <text>{{ item.createTime || '—' }}</text>
                <text v-if="item.remark"> · {{ item.remark }}</text>
              </view>
              <view class="ledger-row__after num">余额 ¥{{ item.balanceAfter }}</view>
            </view>
            <text
              class="ledger-row__change num"
              :class="isNegativeAmount(item.changeAmount) ? 'ledger-row__change--minus' : 'ledger-row__change--plus'"
            >
              {{ isNegativeAmount(item.changeAmount) ? '' : '+' }}¥{{ item.changeAmount }}
            </text>
          </view>
        </view>
      </view>

      <view v-else class="credit-panel">
        <view v-if="repayments.length === 0" class="empty-state">
          <view class="empty-state__icon">还</view>
          <view class="muted">暂无还款记录</view>
        </view>
        <view v-else>
          <view v-for="item in repayments" :key="String(item.id)" class="card repay-card">
            <view class="repay-card__head">
              <text class="repay-card__no num ellipsis">还款单 {{ item.repaymentNo }}</text>
              <StatusBadge :status="item.status" :label="statusLabel(item.status)" />
            </view>
            <view class="repay-card__amount num">¥{{ item.amount }}</view>
            <view class="repay-card__meta">
              <text>{{ channelLabel(item.channel) }}</text>
              <text> · </text>
              <text>{{ item.createTime || '—' }}</text>
            </view>
            <view v-if="item.receiptUrls && item.receiptUrls.length > 0" class="repay-card__meta">
              回单已上传 {{ item.receiptUrls.length }} 张
            </view>
            <view v-if="item.allocatedAmount" class="repay-card__meta num">
              已核销 ¥{{ item.allocatedAmount }}{{ compareMoney(item.surplusAmount, '0.00') === 1 ? ` · 溢缴 ¥${item.surplusAmount}` : '' }}
            </view>
            <view v-if="item.rejectReason" class="repay-card__reject">驳回原因：{{ item.rejectReason }}</view>
            <view v-if="item.remark" class="repay-card__meta">备注：{{ item.remark }}</view>
          </view>
        </view>
      </view>
    </template>

    <!-- 还款弹窗 -->
    <view v-if="repayVisible" class="repay-mask" @touchmove.stop.prevent>
      <view class="repay-dialog">
        <view class="repay-dialog__title">立即还款</view>
        <view class="repay-dialog__steps">
          <view
            class="repay-dialog__step"
            :class="{ 'is-active': repayMode === 'ONLINE', 'is-disabled': onlineChannels.length === 0 }"
            @tap="selectRepayMode('ONLINE')"
          >
            <text>线上还款</text>
          </view>
          <view
            class="repay-dialog__step"
            :class="{ 'is-active': repayMode === 'OFFLINE' }"
            @tap="selectRepayMode('OFFLINE')"
          >
            <text>对公回单</text>
          </view>
        </view>

        <scroll-view scroll-y class="repay-dialog__body">
          <view v-if="repayMode === 'ONLINE'">
            <view v-if="onlineChannels.length === 0" class="repay-dialog__hint">
              当前端不支持线上还款，请使用对公回单或前往 App / 微信小程序操作。
            </view>
            <view v-else class="repay-dialog__channels">
              <view
                v-for="channel in onlineChannels"
                :key="channel.value"
                class="repay-dialog__chip"
                :class="{ 'is-active': repayChannel === channel.value }"
                @tap="repayChannel = channel.value"
              >
                <text>{{ channel.label }}</text>
              </view>
            </view>
          </view>
          <view v-else>
            <view class="repay-dialog__hint">
              请完成对公还款转账后上传回单（最多 9 张，JPEG/PNG/WEBP ≤5MB），等待平台财务核销。
            </view>
            <view class="repay-receipts">
              <view v-for="(receipt, index) in repayReceipts" :key="index" class="repay-receipt">
                <image class="repay-receipt__img" :src="receipt.localPath" mode="aspectFill" />
                <view v-if="receipt.uploading" class="repay-receipt__mask">上传中…</view>
                <view v-else class="repay-receipt__remove" @tap.stop="removeRepayReceipt(index)">×</view>
              </view>
              <view v-if="repayReceipts.length < 9" class="repay-receipt-add" @tap="addRepayReceipt">
                <text class="repay-receipt-add__plus">+</text>
                <text class="repay-receipt-add__text">{{ repayUploading ? '上传中…' : '上传回单' }}</text>
              </view>
            </view>
          </view>

          <view class="repay-field">
            <text class="repay-field__label">还款金额（元） <text class="repay-field__required">*</text></text>
            <input
              v-model="repayAmount"
              class="repay-field__input"
              type="digit"
              maxlength="14"
              placeholder="如 100.00"
            />
          </view>
          <view v-if="repayMode === 'OFFLINE'" class="repay-field">
            <text class="repay-field__label">还款备注（可选）</text>
            <input v-model="repayRemark" class="repay-field__input" maxlength="255" placeholder="如银行流水号 / 付款说明" />
          </view>
          <view class="repay-field__request">
            防重请求号：<text class="num">{{ repayRequestNo }}</text>
          </view>
          <view v-if="repayError" class="repay-dialog__error">{{ repayError }}</view>
        </scroll-view>

        <view class="repay-dialog__actions">
          <view class="repay-dialog__btn repay-dialog__btn--ghost" @tap="closeRepay">
            <text>取消</text>
          </view>
          <view
            class="repay-dialog__btn repay-dialog__btn--primary"
            :class="{ 'is-disabled': repaySubmitting }"
            @tap="submitRepay"
          >
            <text>{{ repaySubmitting ? '提交中…' : repayMode === 'ONLINE' ? '去支付' : '提交回单' }}</text>
          </view>
        </view>
      </view>
    </view>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.credit-page {
  padding: 20rpx $page-pad 64rpx;
}

.credit-loading {
  padding-top: 8rpx;
}

.credit-skeleton {
  height: 320rpx;
  border-radius: $r-lg;
  margin-bottom: 16rpx;
}

.credit-skeleton--short {
  height: 180rpx;
}

.owner-only {
  margin-top: 48rpx;
  padding: 40rpx 28rpx;
  text-align: center;
}

.owner-only__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 12rpx;
}

.credit-card {
  background: $brand-600;
  border-radius: $r-lg;
  padding: 28rpx;
  margin-bottom: 16rpx;
  color: $gray-0;
  box-shadow: $shadow-brand;
}

.credit-card--danger {
  background: $danger-500;
  box-shadow: $shadow-md;
}

.credit-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.credit-card__title {
  font-size: $fs-base;
  font-weight: $fw-medium;
}

.credit-card__badge {
  height: 40rpx;
  padding: 0 14rpx;
  display: inline-flex;
  align-items: center;
  border-radius: $r-xs;
  background: rgba(255, 255, 255, 0.22);
  font-size: $fs-badge;
  font-weight: $fw-semibold;
}

.credit-card__label {
  margin-top: 20rpx;
  font-size: $fs-sm;
  opacity: 0.86;
}

.credit-card__available {
  margin-top: 4rpx;
  font-size: 64rpx;
  font-weight: $fw-bold;
  line-height: 1.15;
}

.credit-card__bar {
  margin-top: 18rpx;
  height: 12rpx;
  border-radius: $r-full;
  background: rgba(255, 255, 255, 0.25);
  overflow: hidden;
}

.credit-card__bar-fill {
  height: 100%;
  border-radius: $r-full;
  background: $gray-0;
}

.credit-card__grid {
  margin-top: 20rpx;
  display: flex;
}

.credit-card__cell {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 6rpx;
}

.credit-card__cell-label {
  font-size: $fs-aux;
  opacity: 0.82;
}

.credit-card__cell-value {
  font-size: $fs-base;
  font-weight: $fw-semibold;
}

.credit-card__warning {
  margin-top: 18rpx;
  padding: 14rpx 18rpx;
  border-radius: $r-md;
  background: rgba(255, 255, 255, 0.2);
  font-size: $fs-sm;
  line-height: 1.5;
}

.credit-card__empty {
  margin-top: 20rpx;
  font-size: $fs-base;
  line-height: 1.6;
}

.credit-card__actions {
  margin-top: 20rpx;
  display: flex;
  justify-content: flex-end;
}

.credit-card__btn {
  min-height: $hit-min;
  min-width: 220rpx;
  padding: 0 28rpx;
  border-radius: $r-full;
  background: $gray-0;
  color: $brand-700;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: $fs-base;
  font-weight: $fw-semibold;
}

.credit-card--danger .credit-card__btn {
  color: $danger-700;
}

.prepay-card {
  margin-bottom: 16rpx;
}

.prepay-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.prepay-card__title {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
}

.prepay-card__status {
  font-size: $fs-aux;
  color: $text-4;
}

.prepay-card__balance {
  margin-top: 12rpx;
  font-size: $fs-money;
  font-weight: $fw-bold;
  color: $text-1;
}

.prepay-card__meta {
  margin-top: 8rpx;
  display: flex;
  flex-wrap: wrap;
  gap: 20rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.prepay-card__empty {
  margin-top: 12rpx;
  line-height: 1.6;
}

.credit-error {
  margin-bottom: 16rpx;
  color: $danger-700;
  font-size: $fs-sm;
}

.credit-tabs {
  background: $bg-surface;
  border-radius: $r-md;
  border: 2rpx solid $border-subtle;
  white-space: nowrap;
  margin-bottom: 16rpx;
}

.credit-tabs__inner {
  display: inline-flex;
  padding: 0 8rpx;
}

.credit-tab {
  min-height: $hit-min;
  padding: 0 24rpx;
  display: flex;
  align-items: center;
  position: relative;
  font-size: $fs-base;
  color: $text-3;
}

.credit-tab.is-active {
  color: $brand-600;
  font-weight: $fw-semibold;
}

.credit-tab.is-active::after {
  content: '';
  position: absolute;
  left: 24rpx;
  right: 24rpx;
  bottom: 8rpx;
  height: 6rpx;
  border-radius: $r-full;
  background: $brand-600;
}

.credit-panel {
  min-height: 200rpx;
}

.bill-card {
  margin-bottom: 16rpx;
  border: 2rpx solid $border-subtle;
}

.bill-card__head {
  display: flex;
  align-items: center;
  gap: 12rpx;
  min-height: $hit-min;
}

.bill-card__main {
  flex: 1;
  min-width: 0;
}

.bill-card__title-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10rpx;
}

.bill-card__title {
  font-size: $fs-list;
  font-weight: $fw-semibold;
  color: $text-1;
}

.bill-card__meta {
  margin-top: 8rpx;
  display: flex;
  flex-wrap: wrap;
  gap: 12rpx;
  font-size: $fs-aux;
  color: $text-4;
}

.bill-card__arrow {
  font-size: 32rpx;
  color: $text-4;
  padding: 0 8rpx;
}

.bill-card__amounts {
  margin-top: 14rpx;
  padding-top: 14rpx;
  border-top: 2rpx solid $border-subtle;
  display: flex;
}

.bill-card__amount-item {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 6rpx;
}

.bill-card__amount-label {
  font-size: $fs-aux;
  color: $text-4;
}

.bill-card__amount-value {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
}

.bill-card__amount-value--unpaid {
  color: $danger-700;
}

.bill-detail {
  margin-top: 16rpx;
  padding-top: 16rpx;
  border-top: 2rpx solid $border-subtle;
}

.bill-detail__title {
  font-size: $fs-sm;
  font-weight: $fw-semibold;
  color: $text-2;
}

.bill-detail__empty {
  padding: 16rpx 0;
}

.bill-order {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
  min-height: 72rpx;
  border-bottom: 2rpx solid $border-subtle;
}

.bill-order:last-child {
  border-bottom: 0;
}

.bill-order__main {
  display: flex;
  flex-direction: column;
  gap: 4rpx;
  min-width: 0;
  flex: 1;
}

.bill-order__no {
  font-size: $fs-sm;
  color: $text-3;
}

.bill-order__amount {
  font-size: $fs-base;
  color: $text-1;
  font-weight: $fw-medium;
}

.bill-order__status {
  font-size: $fs-aux;
  color: $amber-700;
}

.bill-order__status.is-paid {
  color: $success-700;
}

.ledger-card {
  padding: 0 24rpx;
}

.ledger-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16rpx;
  padding: 20rpx 0;
  border-bottom: 2rpx solid $border-subtle;
}

.ledger-row:last-child {
  border-bottom: 0;
}

.ledger-row__main {
  flex: 1;
  min-width: 0;
}

.ledger-row__title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8rpx;
  font-size: $fs-base;
  color: $text-1;
}

.ledger-row__no {
  font-size: $fs-aux;
  color: $text-4;
}

.ledger-row__meta {
  margin-top: 6rpx;
  font-size: $fs-aux;
  color: $text-4;
  line-height: 1.5;
}

.ledger-row__after {
  margin-top: 6rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.ledger-row__change {
  flex-shrink: 0;
  font-size: $fs-list;
  font-weight: $fw-semibold;
}

.ledger-row__change--plus {
  color: $success-700;
}

.ledger-row__change--minus {
  color: $danger-700;
}

.repay-card {
  margin-bottom: 16rpx;
  border: 2rpx solid $border-subtle;
}

.repay-card__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.repay-card__no {
  font-size: $fs-sm;
  color: $text-3;
  flex: 1;
  min-width: 0;
}

.repay-card__amount {
  margin-top: 12rpx;
  font-size: $fs-card-title;
  font-weight: $fw-semibold;
  color: $text-1;
}

.repay-card__meta {
  margin-top: 8rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.repay-card__reject {
  margin-top: 8rpx;
  font-size: $fs-sm;
  color: $danger-700;
}

.repay-mask {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 600;
  background: rgba(14, 20, 28, 0.55);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0 32rpx;
}

.repay-dialog {
  width: 100%;
  max-height: 86vh;
  background: $bg-surface;
  border-radius: $r-lg;
  padding: 28rpx 24rpx;
  display: flex;
  flex-direction: column;
  box-shadow: $shadow-lg;
}

.repay-dialog__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  text-align: center;
}

.repay-dialog__steps {
  display: flex;
  gap: 16rpx;
  margin: 20rpx 0;
}

.repay-dialog__step {
  flex: 1;
  min-height: $hit-min;
  border-radius: $r-md;
  border: 2rpx solid $border-subtle;
  background: $gray-50;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: $fs-base;
  color: $text-3;
}

.repay-dialog__step.is-active {
  border-color: $brand-600;
  background: $brand-50;
  color: $brand-700;
  font-weight: $fw-semibold;
}

.repay-dialog__step.is-disabled {
  opacity: 0.5;
}

.repay-dialog__body {
  max-height: 52vh;
}

.repay-dialog__hint {
  padding: 16rpx 20rpx;
  border-radius: $r-md;
  background: $amber-50;
  color: $amber-700;
  font-size: $fs-sm;
  line-height: 1.6;
}

.repay-dialog__channels {
  display: flex;
  flex-wrap: wrap;
  gap: 12rpx;
}

.repay-dialog__chip {
  min-height: $hit-min;
  padding: 0 24rpx;
  border-radius: $r-full;
  border: 2rpx solid $border-subtle;
  background: $gray-50;
  display: flex;
  align-items: center;
  font-size: $fs-sm;
  color: $text-3;
}

.repay-dialog__chip.is-active {
  border-color: $brand-600;
  background: $brand-50;
  color: $brand-700;
  font-weight: $fw-semibold;
}

.repay-receipts {
  display: flex;
  flex-wrap: wrap;
  gap: 12rpx;
  margin-top: 16rpx;
}

.repay-receipt {
  width: 150rpx;
  height: 150rpx;
  border-radius: $r-md;
  overflow: hidden;
  position: relative;
  border: 2rpx solid $border-subtle;
}

.repay-receipt__img {
  width: 100%;
  height: 100%;
}

.repay-receipt__mask {
  position: absolute;
  left: 0;
  right: 0;
  top: 0;
  bottom: 0;
  background: rgba(14, 20, 28, 0.55);
  color: $gray-0;
  font-size: $fs-aux;
  display: flex;
  align-items: center;
  justify-content: center;
}

.repay-receipt__remove {
  position: absolute;
  top: 0;
  right: 0;
  width: 48rpx;
  height: 48rpx;
  background: rgba(14, 20, 28, 0.7);
  color: $gray-0;
  display: flex;
  align-items: center;
  justify-content: center;
}

.repay-receipt-add {
  width: 150rpx;
  height: 150rpx;
  border-radius: $r-md;
  border: 2rpx dashed $border-strong;
  background: $gray-50;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4rpx;
}

.repay-receipt-add__plus {
  font-size: 40rpx;
  color: $brand-600;
  line-height: 1;
}

.repay-receipt-add__text {
  font-size: $fs-aux;
  color: $text-3;
}

.repay-field {
  margin-top: 16rpx;
}

.repay-field__label {
  display: block;
  font-size: $fs-sm;
  color: $text-3;
  margin-bottom: 8rpx;
}

.repay-field__required {
  color: $danger-500;
}

.repay-field__input {
  height: $hit-min;
  padding: 0 24rpx;
  border-radius: $r-md;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  font-size: $fs-base;
  color: $text-1;
}

.repay-field__request {
  margin-top: 12rpx;
  font-size: $fs-aux;
  color: $text-4;
}

.repay-dialog__error {
  margin-top: 12rpx;
  font-size: $fs-sm;
  color: $danger-700;
  line-height: 1.5;
}

.repay-dialog__actions {
  margin-top: 20rpx;
  display: flex;
  gap: 16rpx;
}

.repay-dialog__btn {
  flex: 1;
  min-height: $hit-min;
  border-radius: $r-md;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: $fs-base;
  font-weight: $fw-semibold;
}

.repay-dialog__btn--ghost {
  background: $gray-100;
  color: $text-2;
}

.repay-dialog__btn--primary {
  background: $brand-600;
  color: $gray-0;
}

.repay-dialog__btn.is-disabled {
  opacity: 0.6;
}
</style>
