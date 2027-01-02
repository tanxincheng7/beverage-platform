<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { getMyCommissionAccount, getMyTeam, listMyCommissionLedger, listMyWithdraws, createWithdraw } from '@/api/dist'
import type { CommissionAccountVo, CommissionLedgerVo, TeamVo, WithdrawVo } from '@/types/dist'
import { useAuthStore } from '@/stores/auth'
import {
  COMMISSION_ENTRY_TYPE,
  COMMISSION_LEDGER_STATUS,
  ROLE_CODE,
  WITHDRAW_STATUS
} from '@/constants/enums'
import { addMoney, compareMoney, generateRequestNo, isPositiveMoney } from '@/utils/money'
import { statusLabel } from '@/utils/labels'
import { ApiError } from '@/utils/request'
import StatusBadge from '@/components/StatusBadge.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

const auth = useAuthStore()
const hasAccess = computed(() =>
  auth.roles.includes(ROLE_CODE.PROMOTER) || auth.roles.includes(ROLE_CODE.SALESMAN)
)

const loading = ref(true)
const loadError = ref('')
const account = ref<CommissionAccountVo | null>(null)
const team = ref<TeamVo | null>(null)
const ledger = ref<CommissionLedgerVo[]>([])
const withdraws = ref<WithdrawVo[]>([])

const negative = computed(() => {
  const acc = account.value
  if (!acc) return false
  if (acc.negativeBalance) return true
  return (compareMoney(acc.availableBalance, '0.00') ?? 0) < 0
})

const canWithdrawBase = computed(() => {
  if (!account.value) return false
  if (negative.value) return false
  return (compareMoney(account.value.availableBalance, '0.00') ?? 0) > 0
})

// 统计待结算（按流水状态汇总，字符串分位相加）
const pendingSettlement = computed(() => {
  let total = '0.00'
  ledger.value
    .filter(
      (item) =>
        item.status === COMMISSION_LEDGER_STATUS.WAIT_REPAYMENT ||
        item.status === COMMISSION_LEDGER_STATUS.WAIT_AFTER_SALE
    )
    .forEach((item) => {
      if (compareMoney(item.commissionAmount, '0.00') !== null) {
        total = addMoney(total, item.commissionAmount)
      }
    })
  return total
})

function ledgerEntryLabel(entryType: string): string {
  if (entryType === COMMISSION_ENTRY_TYPE.EARN) return '推广奖励入账'
  if (entryType === COMMISSION_ENTRY_TYPE.REVERSAL) return '退货冲正追回'
  if (entryType === COMMISSION_ENTRY_TYPE.PAYOUT) return '提现支出'
  if (entryType === COMMISSION_ENTRY_TYPE.ADJUST) return '人工调整'
  return entryType
}

function ledgerStatusLabel(status: string): string {
  if (status === COMMISSION_LEDGER_STATUS.WAIT_REPAYMENT) return '待还款结算'
  if (status === COMMISSION_LEDGER_STATUS.WAIT_AFTER_SALE) return '售后期后结算'
  return statusLabel(status)
}

function withdrawStatusLabel(status: string): string {
  if (status === WITHDRAW_STATUS.PENDING_REVIEW) return '待审核'
  if (status === WITHDRAW_STATUS.APPROVED) return '已审核待打款'
  if (status === WITHDRAW_STATUS.PAID) return '已打款'
  if (status === WITHDRAW_STATUS.REJECTED) return '已驳回'
  if (status === WITHDRAW_STATUS.CANCELLED) return '已取消'
  return statusLabel(status)
}

function withdrawStatusClass(status: string): string {
  if (status === WITHDRAW_STATUS.PENDING_REVIEW) return 'badge-wait'
  if (status === WITHDRAW_STATUS.APPROVED) return 'badge-fulfill'
  if (status === WITHDRAW_STATUS.PAID) return 'badge-done'
  if (status === WITHDRAW_STATUS.REJECTED) return 'badge-scrap'
  return 'badge-void'
}

function isNegative(value: string): boolean {
  return (compareMoney(value, '0.00') ?? 0) < 0
}

async function load(): Promise<void> {
  loading.value = true
  loadError.value = ''
  try {
    await auth.ensureReady()
    if (!auth.bootstrapped) {
      await auth.bootstrap().catch(() => undefined)
    }
    if (!hasAccess.value) {
      loading.value = false
      return
    }
    const results = await Promise.allSettled([
      getMyCommissionAccount(true),
      getMyTeam(),
      listMyCommissionLedger({}, true),
      listMyWithdraws()
    ])
    const [accRes, teamRes, ledgerRes, withdrawRes] = results
    if (accRes.status === 'fulfilled') {
      account.value = accRes.value
    } else {
      account.value = null
      loadError.value = (accRes.reason as ApiError)?.message || '加载推广账户失败'
    }
    team.value = teamRes.status === 'fulfilled' ? teamRes.value : null
    ledger.value = ledgerRes.status === 'fulfilled' ? ledgerRes.value : []
    withdraws.value = withdrawRes.status === 'fulfilled' ? withdrawRes.value : []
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

// ---------- 提现弹窗 ----------
const withdrawVisible = ref(false)
const withdrawAmount = ref('')
const bankAccountName = ref('')
const bankName = ref('')
const bankCardNo = ref('')
const withdrawRequestNo = ref('')
const withdrawSubmitting = ref(false)
const withdrawError = ref('')

function openWithdraw(): void {
  if (!account.value) return
  if (negative.value) {
    uni.showToast({ title: '当前推广账户为负余额（待追偿），暂不可申请提现', icon: 'none', duration: 3000 })
    return
  }
  if ((compareMoney(account.value.availableBalance, '0.00') ?? 0) <= 0) {
    uni.showToast({ title: '当前可提现余额不足', icon: 'none' })
    return
  }
  withdrawAmount.value = ''
  bankAccountName.value = ''
  bankName.value = ''
  bankCardNo.value = ''
  withdrawError.value = ''
  withdrawRequestNo.value = generateRequestNo('WD')
  withdrawVisible.value = true
}

function closeWithdraw(): void {
  if (withdrawSubmitting.value) return
  withdrawVisible.value = false
}

async function submitWithdraw(): Promise<void> {
  if (withdrawSubmitting.value || !account.value) return
  withdrawError.value = ''
  const amount = withdrawAmount.value.trim()
  if (!isPositiveMoney(amount)) {
    withdrawError.value = '请输入大于 0 的提现金额（最多两位小数）'
    return
  }
  const availableCmp = compareMoney(amount, account.value.availableBalance)
  if (availableCmp === null || availableCmp > 0) {
    withdrawError.value = `提现金额不能超过可提现余额 ¥${account.value.availableBalance}`
    return
  }
  if (!bankAccountName.value.trim()) {
    withdrawError.value = '请填写银行卡开户姓名'
    return
  }
  if (!bankName.value.trim()) {
    withdrawError.value = '请填写开户银行名称'
    return
  }
  const cardNo = bankCardNo.value.trim()
  if (!/^\d{12,30}$/.test(cardNo)) {
    withdrawError.value = '请填写 12~30 位银行卡号（仅数字）'
    return
  }
  if (!withdrawRequestNo.value) {
    withdrawRequestNo.value = generateRequestNo('WD')
  }
  withdrawSubmitting.value = true
  try {
    const vo = await createWithdraw(
      {
        amount,
        bankAccountName: bankAccountName.value.trim(),
        bankName: bankName.value.trim(),
        bankCardNo: cardNo,
        requestNo: withdrawRequestNo.value
      },
      true
    )
    withdrawVisible.value = false
    uni.showModal({
      title: '提现申请已提交',
      content: `提现单号 ${vo.withdrawNo}，金额 ¥${vo.amount}，等待平台审核打款。`,
      showCancel: false,
      confirmText: '我知道了',
      success: () => {
        void load()
      }
    })
  } catch (err) {
    const apiErr = err as ApiError
    withdrawError.value = apiErr?.message || '提现申请失败'
    uni.showToast({ title: withdrawError.value, icon: 'none', duration: 3000 })
  } finally {
    withdrawSubmitting.value = false
  }
}
</script>

<template>
  <view class="page commission-page">
    <view v-if="!loading && !hasAccess" class="card role-block">
      <view class="role-block__title">仅推广员（PROMOTER）或业务员（SALESMAN）可查看推广奖励</view>
      <view class="muted">当前账号未具备对应角色。</view>
    </view>

    <view v-else-if="loading && !account" class="commission-loading">
      <view class="skeleton commission-skeleton" />
    </view>

    <template v-else>
      <!-- 账户余额 -->
      <view class="commission-balance" :class="{ 'commission-balance--negative': negative }">
        <view class="commission-balance__head">
          <text class="commission-balance__title">推广奖励账户（业务提成）</text>
          <text v-if="negative" class="commission-balance__debt-tag">待追偿</text>
          <text v-else class="commission-balance__badge">可提现</text>
        </view>
        <template v-if="account">
          <view class="commission-balance__label">可提现余额（元）</view>
          <view class="commission-balance__amount num">¥{{ account.availableBalance }}</view>
          <view class="commission-balance__grid">
            <view class="commission-balance__cell">
              <text class="commission-balance__cell-label">提现审核中冻结</text>
              <text class="commission-balance__cell-value num">¥{{ account.frozenWithdrawAmount }}</text>
            </view>
            <view class="commission-balance__cell">
              <text class="commission-balance__cell-label">累计已打款</text>
              <text class="commission-balance__cell-value num">¥{{ account.totalWithdrawn }}</text>
            </view>
            <view class="commission-balance__cell">
              <text class="commission-balance__cell-label">待结算</text>
              <text class="commission-balance__cell-value num">¥{{ pendingSettlement }}</text>
            </view>
          </view>
          <view v-if="negative" class="commission-balance__debt">
            <text class="commission-balance__debt-title">负余额警示 · 待追偿</text>
            <text class="commission-balance__debt-text">
              {{ account.debtWarning || '当前账户因退货冲正等形成负余额，需先补足欠款后方可申请提现。' }}
            </text>
          </view>
          <view class="commission-balance__actions">
            <view
              class="commission-balance__btn"
              :class="{ 'is-disabled': !canWithdrawBase }"
              @tap="openWithdraw"
            >
              <text>申请提现</text>
            </view>
          </view>
        </template>
        <template v-else>
          <view class="commission-balance__empty">{{ loadError || '推广账户暂不可用，请稍后重试' }}</view>
          <view class="commission-balance__actions">
            <view class="commission-balance__btn" @tap="load">
              <text>重新加载</text>
            </view>
          </view>
        </template>
      </view>

      <!-- 我的团队 -->
      <view class="card team-card">
        <view class="commission-section-title">我的团队</view>
        <view class="team-group">
          <view class="team-group__title">直推团队（{{ team?.direct.length ?? 0 }} 人）</view>
          <view v-if="!team || team.direct.length === 0" class="muted team-empty">暂无直推成员</view>
          <view v-for="node in team?.direct ?? []" :key="String(node.relationId)" class="team-node">
            <text class="team-node__user num">用户 {{ node.userId }}</text>
            <text class="team-node__depth">层级 {{ node.depth ?? 1 }}</text>
            <StatusBadge :status="node.status" :label="statusLabel(node.status)" />
          </view>
        </view>
        <view class="team-group">
          <view class="team-group__title">间推团队（{{ team?.indirect.length ?? 0 }} 人）</view>
          <view v-if="!team || team.indirect.length === 0" class="muted team-empty">暂无间推成员</view>
          <view v-for="node in team?.indirect ?? []" :key="String(node.relationId)" class="team-node">
            <text class="team-node__user num">用户 {{ node.userId }}</text>
            <text class="team-node__depth">层级 {{ node.depth ?? 2 }}</text>
            <StatusBadge :status="node.status" :label="statusLabel(node.status)" />
          </view>
        </view>
      </view>

      <!-- 推广奖励流水 -->
      <view class="card ledger-card">
        <view class="commission-section-title">推广奖励流水（{{ ledger.length }}）</view>
        <view v-if="ledger.length === 0" class="muted commission-empty">暂无流水记录</view>
        <view v-else>
          <view v-for="item in ledger" :key="String(item.id)" class="ledger-item">
            <view class="ledger-item__main">
              <view class="ledger-item__head">
                <text class="ledger-item__type">{{ ledgerEntryLabel(item.entryType) }}</text>
                <StatusBadge :status="item.status" :label="ledgerStatusLabel(item.status)" />
              </view>
              <view class="ledger-item__meta">
                <text v-if="item.orderNo" class="num">订单 {{ item.orderNo }}</text>
                <text v-if="item.level"> · 第 {{ item.level }} 层</text>
                <text> · {{ item.createTime || '—' }}</text>
              </view>
              <view v-if="item.remark" class="ledger-item__meta">{{ item.remark }}</view>
            </view>
            <text
              class="ledger-item__amount num"
              :class="isNegative(item.commissionAmount) ? 'ledger-item__amount--minus' : 'ledger-item__amount--plus'"
            >
              {{ isNegative(item.commissionAmount) ? '' : '+' }}¥{{ item.commissionAmount }}
            </text>
          </view>
        </view>
      </view>

      <!-- 提现记录 -->
      <view class="card withdraw-card">
        <view class="commission-section-title">提现记录（{{ withdraws.length }}）</view>
        <view v-if="withdraws.length === 0" class="muted commission-empty">暂无提现记录</view>
        <view v-else>
          <view v-for="item in withdraws" :key="String(item.id)" class="withdraw-item">
            <view class="withdraw-item__head">
              <text class="withdraw-item__no num ellipsis">提现单 {{ item.withdrawNo }}</text>
              <StatusBadge
                :status="item.status"
                :label="withdrawStatusLabel(item.status)"
                :class="withdrawStatusClass(item.status)"
              />
            </view>
            <view class="withdraw-item__amount num">¥{{ item.amount }}</view>
            <view class="withdraw-item__meta">
              <text>{{ item.bankName }} · {{ item.bankCardNoMask }}</text>
              <text> · 户名 {{ item.bankAccountName }}</text>
            </view>
            <view class="withdraw-item__meta">申请时间：{{ item.createTime || '—' }}</view>
            <view v-if="item.reviewRemark" class="withdraw-item__meta">审核备注：{{ item.reviewRemark }}</view>
            <view v-if="item.payoutVoucherNo" class="withdraw-item__meta num">
              打款凭证号：{{ item.payoutVoucherNo }}{{ item.paidTime ? ` · ${item.paidTime}` : '' }}
            </view>
          </view>
        </view>
      </view>
    </template>

    <!-- 提现申请弹窗 -->
    <view v-if="withdrawVisible" class="withdraw-mask" @touchmove.stop.prevent>
      <view class="withdraw-dialog">
        <view class="withdraw-dialog__title">申请提现</view>
        <scroll-view scroll-y class="withdraw-dialog__body">
          <view class="withdraw-dialog__hint">
            可提现余额 ¥{{ account?.availableBalance ?? '0.00' }}；银行卡号仅用于打款，前端生成防重请求号，重复提交由后端幂等拦截。
          </view>
          <view class="withdraw-field">
            <text class="withdraw-field__label">提现金额（元）<text class="withdraw-required">*</text></text>
            <input
              v-model="withdrawAmount"
              class="withdraw-field__input"
              type="digit"
              maxlength="14"
              placeholder="如 100.00"
            />
          </view>
          <view class="withdraw-field">
            <text class="withdraw-field__label">开户姓名<text class="withdraw-required">*</text></text>
            <input v-model="bankAccountName" class="withdraw-field__input" maxlength="64" placeholder="银行卡开户人姓名" />
          </view>
          <view class="withdraw-field">
            <text class="withdraw-field__label">开户银行<text class="withdraw-required">*</text></text>
            <input v-model="bankName" class="withdraw-field__input" maxlength="64" placeholder="如：中国工商银行宁波江北支行" />
          </view>
          <view class="withdraw-field">
            <text class="withdraw-field__label">银行卡号<text class="withdraw-required">*</text></text>
            <input v-model="bankCardNo" class="withdraw-field__input" type="number" maxlength="30" placeholder="12~30 位银行卡号" />
          </view>
          <view class="withdraw-dialog__request">
            防重请求号：<text class="num">{{ withdrawRequestNo }}</text>
          </view>
          <view v-if="withdrawError" class="withdraw-dialog__error">{{ withdrawError }}</view>
        </scroll-view>
        <view class="withdraw-dialog__actions">
          <view class="withdraw-dialog__btn withdraw-dialog__btn--ghost" @tap="closeWithdraw">
            <text>取消</text>
          </view>
          <view
            class="withdraw-dialog__btn withdraw-dialog__btn--primary"
            :class="{ 'is-disabled': withdrawSubmitting }"
            @tap="submitWithdraw"
          >
            <text>{{ withdrawSubmitting ? '提交中…' : '提交提现申请' }}</text>
          </view>
        </view>
      </view>
    </view>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.commission-page {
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

.commission-loading {
  padding-top: 8rpx;
}

.commission-skeleton {
  height: 300rpx;
  border-radius: $r-lg;
}

.commission-balance {
  background: $brand-600;
  border-radius: $r-lg;
  padding: 28rpx;
  margin-bottom: 16rpx;
  color: $gray-0;
  box-shadow: $shadow-brand;
}

.commission-balance--negative {
  background: $danger-500;
  box-shadow: $shadow-md;
}

.commission-balance__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.commission-balance__title {
  font-size: $fs-base;
  font-weight: $fw-medium;
}

.commission-balance__badge,
.commission-balance__debt-tag {
  height: 40rpx;
  padding: 0 14rpx;
  display: inline-flex;
  align-items: center;
  border-radius: $r-xs;
  background: rgba(255, 255, 255, 0.22);
  font-size: $fs-badge;
  font-weight: $fw-semibold;
}

.commission-balance__debt-tag {
  background: $gray-0;
  color: $danger-700;
}

.commission-balance__label {
  margin-top: 20rpx;
  font-size: $fs-sm;
  opacity: 0.86;
}

.commission-balance__amount {
  margin-top: 4rpx;
  font-size: 64rpx;
  font-weight: $fw-bold;
  line-height: 1.15;
}

.commission-balance__grid {
  margin-top: 20rpx;
  display: flex;
  gap: 12rpx;
}

.commission-balance__cell {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 6rpx;
}

.commission-balance__cell-label {
  font-size: $fs-aux;
  opacity: 0.82;
}

.commission-balance__cell-value {
  font-size: $fs-sm;
  font-weight: $fw-semibold;
}

.commission-balance__debt {
  margin-top: 18rpx;
  padding: 16rpx 18rpx;
  border-radius: $r-md;
  background: rgba(255, 255, 255, 0.2);
  display: flex;
  flex-direction: column;
  gap: 6rpx;
}

.commission-balance__debt-title {
  font-size: $fs-base;
  font-weight: $fw-semibold;
}

.commission-balance__debt-text {
  font-size: $fs-sm;
  line-height: 1.5;
}

.commission-balance__empty {
  margin-top: 20rpx;
  font-size: $fs-base;
  line-height: 1.6;
}

.commission-balance__actions {
  margin-top: 20rpx;
  display: flex;
  justify-content: flex-end;
}

.commission-balance__btn {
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

.commission-balance--negative .commission-balance__btn {
  color: $danger-700;
}

.commission-balance__btn.is-disabled {
  opacity: 0.55;
}

.card {
  margin-bottom: 16rpx;
}

.commission-section-title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  margin-bottom: 12rpx;
}

.team-group {
  margin-top: 12rpx;
}

.team-group__title {
  font-size: $fs-base;
  font-weight: $fw-medium;
  color: $text-2;
  margin-bottom: 8rpx;
}

.team-empty {
  padding: 8rpx 0 12rpx;
}

.team-node {
  display: flex;
  align-items: center;
  gap: 12rpx;
  min-height: 72rpx;
  border-top: 2rpx solid $border-subtle;
  font-size: $fs-sm;
}

.team-node__user {
  flex: 1;
  color: $text-1;
}

.team-node__depth {
  color: $text-4;
  font-size: $fs-aux;
}

.commission-empty {
  padding: 20rpx 0;
  text-align: center;
}

.ledger-item {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16rpx;
  padding: 18rpx 0;
  border-top: 2rpx solid $border-subtle;
}

.ledger-item__main {
  flex: 1;
  min-width: 0;
}

.ledger-item__head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8rpx;
}

.ledger-item__type {
  font-size: $fs-base;
  font-weight: $fw-medium;
  color: $text-1;
}

.ledger-item__meta {
  margin-top: 6rpx;
  font-size: $fs-aux;
  color: $text-4;
  line-height: 1.5;
}

.ledger-item__amount {
  flex-shrink: 0;
  font-size: $fs-list;
  font-weight: $fw-semibold;
}

.ledger-item__amount--plus {
  color: $success-700;
}

.ledger-item__amount--minus {
  color: $danger-700;
}

.withdraw-item {
  padding: 18rpx 0;
  border-top: 2rpx solid $border-subtle;
}

.withdraw-item__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.withdraw-item__no {
  flex: 1;
  min-width: 0;
  font-size: $fs-sm;
  color: $text-3;
}

.withdraw-item__amount {
  margin-top: 10rpx;
  font-size: $fs-card-title;
  font-weight: $fw-semibold;
  color: $text-1;
}

.withdraw-item__meta {
  margin-top: 6rpx;
  font-size: $fs-sm;
  color: $text-3;
  line-height: 1.5;
  word-break: break-all;
}

.withdraw-mask {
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

.withdraw-dialog {
  width: 100%;
  max-height: 88vh;
  background: $bg-surface;
  border-radius: $r-lg;
  padding: 28rpx 24rpx;
  display: flex;
  flex-direction: column;
  box-shadow: $shadow-lg;
}

.withdraw-dialog__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  text-align: center;
}

.withdraw-dialog__body {
  max-height: 62vh;
  margin-top: 16rpx;
}

.withdraw-dialog__hint {
  padding: 16rpx 20rpx;
  border-radius: $r-md;
  background: $brand-50;
  border: 2rpx solid $brand-200;
  color: $brand-700;
  font-size: $fs-sm;
  line-height: 1.6;
}

.withdraw-field {
  margin-top: 16rpx;
}

.withdraw-field__label {
  display: block;
  font-size: $fs-sm;
  color: $text-3;
  margin-bottom: 8rpx;
}

.withdraw-required {
  color: $danger-500;
}

.withdraw-field__input {
  height: $hit-min;
  padding: 0 24rpx;
  border-radius: $r-md;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  font-size: $fs-base;
  color: $text-1;
}

.withdraw-dialog__request {
  margin-top: 14rpx;
  font-size: $fs-aux;
  color: $text-4;
}

.withdraw-dialog__error {
  margin-top: 12rpx;
  font-size: $fs-sm;
  color: $danger-700;
  line-height: 1.5;
}

.withdraw-dialog__actions {
  margin-top: 20rpx;
  display: flex;
  gap: 16rpx;
}

.withdraw-dialog__btn {
  flex: 1;
  min-height: $hit-min;
  border-radius: $r-md;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: $fs-base;
  font-weight: $fw-semibold;
}

.withdraw-dialog__btn--ghost {
  background: $gray-100;
  color: $text-2;
}

.withdraw-dialog__btn--primary {
  background: $brand-600;
  color: $gray-0;
}

.withdraw-dialog__btn.is-disabled {
  opacity: 0.6;
}
</style>
