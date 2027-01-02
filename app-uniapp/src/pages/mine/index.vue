<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import { getStoreCreditAccount } from '@/api/credit'
import { listStoreOrdersPage, reorderStoreOrder } from '@/api/order'
import { listStoreReturns } from '@/api/return'
import { getVisitDashboard, listMyVisits } from '@/api/sfa'
import { getMyCommissionAccount, listMyCommissionLedger } from '@/api/dist'
import { deleteAccount } from '@/api/auth'
import type { CreditAccountVo } from '@/types/credit'
import type { OrderSummaryVo } from '@/types/order'
import type { CommissionAccountVo } from '@/types/dist'
import type { VisitDashboardVo } from '@/types/sfa'
import { useAuthStore } from '@/stores/auth'
import { useCartStore } from '@/stores/cart'
import {
  COMMISSION_ENTRY_TYPE,
  COMMISSION_LEDGER_STATUS,
  CREDIT_ACCOUNT_STATUS,
  ERROR_CODE,
  MEMBER_ROLE,
  ROLE_CODE,
  ORDER_STATUS,
  RETURN_STATUS,
  STORE_AUTH_STATUS
} from '@/constants/enums'
import { ROLE_LABELS } from '@/utils/labels'
import { compareMoney, percentOf, sumMoney } from '@/utils/money'
import { SERVICE_PHONE } from '@/config'
import { callPhone } from '@/utils/platform'
import { setPendingOrderStatus } from '@/utils/transfer'
import { ApiError } from '@/utils/request'
import StatusBadge from '@/components/StatusBadge.vue'
import PrivacyGate from '@/components/PrivacyGate.vue'

type RoleView = 'OWNER' | 'SALESMAN'

const LAST_ROLE_VIEW_KEY = 'lastRoleView'

const auth = useAuthStore()
const cart = useCartStore()
const loading = ref(false)

const hasOwnerRole = computed(() => auth.storeContext?.memberRole === MEMBER_ROLE.OWNER)
const hasSalesmanRole = computed(() => auth.roles.includes(ROLE_CODE.SALESMAN))
const isDualRole = computed(() => hasOwnerRole.value && hasSalesmanRole.value)
const roleView = ref<RoleView>('OWNER')

const isOwner = hasOwnerRole
const authStatusLabel = computed(() => {
  const status = auth.storeContext?.storeAuthStatus
  if (status === STORE_AUTH_STATUS.APPROVED) return '已认证'
  if (status === STORE_AUTH_STATUS.PENDING) return '待审核'
  if (status === STORE_AUTH_STATUS.REJECTED) return '已驳回'
  return '未入驻'
})

const roleLabels = computed(() => auth.roles.map((role) => ROLE_LABELS[role] ?? role))

// ---------- 店主视角数据 ----------
const ownerLoading = ref(false)
const creditState = ref<'IDLE' | 'LOADED' | 'NO_ACCOUNT' | 'ERROR'>('IDLE')
const creditAccount = ref<CreditAccountVo | null>(null)
const ownerCounts = reactive<{
  waitPay: number | null
  waitPick: number | null
  waitShip: number | null
  pendingReturns: number | null
}>({
  waitPay: null,
  waitPick: null,
  waitShip: null,
  pendingReturns: null
})
const frequentOrders = ref<OrderSummaryVo[]>([])
const reorderLoadingId = ref('')

const creditDanger = computed(() => {
  const account = creditAccount.value
  if (!account) return false
  return (
    account.manualFrozen ||
    account.overdueLocked ||
    account.status === CREDIT_ACCOUNT_STATUS.FROZEN ||
    account.status === CREDIT_ACCOUNT_STATUS.OVERDUE_LOCKED
  )
})

const creditStatusText = computed(() => {
  const account = creditAccount.value
  if (!account) return ''
  if (account.overdueLocked || account.status === CREDIT_ACCOUNT_STATUS.OVERDUE_LOCKED) return '逾期锁定'
  if (account.manualFrozen || account.status === CREDIT_ACCOUNT_STATUS.FROZEN) return '人工冻结'
  if (account.status === CREDIT_ACCOUNT_STATUS.NORMAL) return '账户正常'
  return account.status
})

const creditUsedPercent = computed(() => {
  const account = creditAccount.value
  if (!account) return 0
  if ((compareMoney(account.totalCredit, '0.00') ?? 0) <= 0) return 0
  return Math.min(100, Math.max(0, percentOf(account.usedAmount, account.totalCredit)))
})

// ---------- 业务员视角数据 ----------
const salesLoading = ref(false)
const dashboard = ref<VisitDashboardVo | null>(null)
const todayVisitCount = ref<number>(0)
const visitsLoaded = ref(false)
const commissionState = ref<'IDLE' | 'LOADED' | 'ERROR'>('IDLE')
const commissionAccount = ref<CommissionAccountVo | null>(null)
const commissionPending = ref<string | null>(null)
const commissionCumulative = ref<string | null>(null)

const commissionNegative = computed(() => {
  const account = commissionAccount.value
  if (!account) return false
  if (account.negativeBalance) return true
  return (compareMoney(account.availableBalance, '0.00') ?? 0) < 0
})

function todayString(): string {
  const now = new Date()
  const y = now.getFullYear()
  const m = `${now.getMonth() + 1}`.padStart(2, '0')
  const d = `${now.getDate()}`.padStart(2, '0')
  return `${y}-${m}-${d}`
}

async function loadOwnerData(): Promise<void> {
  if (!hasOwnerRole.value) return
  ownerLoading.value = true
  const results = await Promise.allSettled([
    getStoreCreditAccount(true),
    listStoreOrdersPage({ status: ORDER_STATUS.WAIT_PAY, page: 1, size: 1 }),
    listStoreOrdersPage({ status: ORDER_STATUS.PAID_WAIT_PICK, page: 1, size: 1 }),
    listStoreOrdersPage({ status: ORDER_STATUS.SHIPPED, page: 1, size: 1 }),
    listStoreReturns(RETURN_STATUS.PENDING, true),
    listStoreOrdersPage({ status: ORDER_STATUS.COMPLETED, page: 1, size: 3 })
  ])
  const [creditRes, waitPayRes, waitPickRes, waitShipRes, returnsRes, frequentRes] = results
  if (creditRes.status === 'fulfilled') {
    creditAccount.value = creditRes.value
    creditState.value = 'LOADED'
  } else {
    const apiErr = creditRes.reason as ApiError
    creditAccount.value = null
    creditState.value = apiErr?.code === ERROR_CODE.CREDIT_ACCOUNT_NOT_FOUND ? 'NO_ACCOUNT' : 'ERROR'
  }
  ownerCounts.waitPay = waitPayRes.status === 'fulfilled' ? waitPayRes.value.total : null
  ownerCounts.waitPick = waitPickRes.status === 'fulfilled' ? waitPickRes.value.total : null
  ownerCounts.waitShip = waitShipRes.status === 'fulfilled' ? waitShipRes.value.total : null
  ownerCounts.pendingReturns = returnsRes.status === 'fulfilled' ? returnsRes.value.length : null
  frequentOrders.value = frequentRes.status === 'fulfilled' ? frequentRes.value.records : []
  ownerLoading.value = false
}

async function loadSalesmanData(): Promise<void> {
  if (!hasSalesmanRole.value) return
  salesLoading.value = true
  const results = await Promise.allSettled([
    getVisitDashboard(),
    listMyVisits(),
    getMyCommissionAccount(true),
    listMyCommissionLedger({}, true)
  ])
  const [dashRes, visitsRes, accRes, ledgerRes] = results
  dashboard.value = dashRes.status === 'fulfilled' ? dashRes.value : null
  if (visitsRes.status === 'fulfilled') {
    const today = todayString()
    todayVisitCount.value = visitsRes.value.filter((v) => (v.punchTime || '').slice(0, 10) === today).length
    visitsLoaded.value = true
  } else {
    todayVisitCount.value = 0
    visitsLoaded.value = false
  }
  if (accRes.status === 'fulfilled') {
    commissionAccount.value = accRes.value
    commissionState.value = 'LOADED'
  } else {
    commissionAccount.value = null
    commissionState.value = 'ERROR'
  }
  if (ledgerRes.status === 'fulfilled') {
    const ledger = ledgerRes.value
    commissionPending.value = sumMoney(
      ledger
        .filter(
          (item) =>
            item.status === COMMISSION_LEDGER_STATUS.WAIT_REPAYMENT ||
            item.status === COMMISSION_LEDGER_STATUS.WAIT_AFTER_SALE
        )
        .map((item) => item.commissionAmount)
    )
    commissionCumulative.value = sumMoney(
      ledger
        .filter((item) => item.entryType === COMMISSION_ENTRY_TYPE.EARN)
        .map((item) => item.commissionAmount)
    )
  } else {
    commissionPending.value = null
    commissionCumulative.value = null
  }
  salesLoading.value = false
}

async function loadViewData(): Promise<void> {
  if (roleView.value === 'OWNER' && hasOwnerRole.value) {
    await loadOwnerData()
  } else if (roleView.value === 'SALESMAN' && hasSalesmanRole.value) {
    await loadSalesmanData()
  }
}

function resolveRoleView(): void {
  if (isDualRole.value) {
    let saved = ''
    try {
      const raw = uni.getStorageSync(LAST_ROLE_VIEW_KEY)
      if (typeof raw === 'string') saved = raw
    } catch {
      saved = ''
    }
    roleView.value = saved === 'SALESMAN' ? 'SALESMAN' : 'OWNER'
    return
  }
  if (hasOwnerRole.value) {
    roleView.value = 'OWNER'
  } else if (hasSalesmanRole.value) {
    roleView.value = 'SALESMAN'
  }
}

function switchRoleView(view: RoleView): void {
  if (!isDualRole.value || roleView.value === view) {
    return
  }
  roleView.value = view
  try {
    uni.setStorageSync(LAST_ROLE_VIEW_KEY, view)
  } catch {
    // ignore
  }
  void loadViewData()
}

async function refresh(): Promise<void> {
  if (!auth.isLoggedIn && !auth.token) {
    uni.reLaunch({ url: '/pages/login/index' })
    return
  }
  loading.value = true
  try {
    await auth.ensureReady()
    if (!auth.bootstrapped) {
      await auth.bootstrap()
    }
    await auth.refreshStoreContext().catch(() => undefined)
    resolveRoleView()
    await loadViewData()
  } catch {
    // 请求层已提示；401 会统一跳转登录页
  } finally {
    loading.value = false
  }
}

onShow(() => {
  void refresh()
})

function handlePrivacyAccepted(): void {
  void refresh()
}

function goStoreSwitch(): void {
  uni.navigateTo({ url: '/subpkg-store/switch' })
}

function goStoreRegister(): void {
  uni.navigateTo({ url: '/subpkg-store/register' })
}

function goMembers(): void {
  uni.navigateTo({ url: '/subpkg-store/members' })
}

function goCredit(): void {
  uni.navigateTo({ url: '/subpkg-biz/credit' })
}

function goReturns(): void {
  uni.navigateTo({ url: '/subpkg-biz/return-list' })
}

function goInvoice(): void {
  uni.navigateTo({ url: '/subpkg-biz/invoice' })
}

function goVisit(): void {
  uni.navigateTo({ url: '/subpkg-sfa/visit' })
}

function goAssistedOrder(): void {
  uni.navigateTo({ url: '/subpkg-sfa/assisted-order' })
}

function goCommission(): void {
  uni.navigateTo({ url: '/subpkg-sfa/commission' })
}

function goLegal(section: 'privacy' | 'sdk'): void {
  uni.navigateTo({ url: `/pages/legal/index?section=${section}` })
}

function jumpOrderStatus(status: string): void {
  setPendingOrderStatus(status)
  uni.switchTab({ url: '/pages/order/list' })
}

async function handleReorder(order: OrderSummaryVo): Promise<void> {
  if (reorderLoadingId.value) return
  reorderLoadingId.value = String(order.id)
  try {
    const result = await reorderStoreOrder(order.id, true)
    await cart.fetchCart(true)
    if (result.cartSkuIds.length === 0) {
      uni.showToast({ title: '该订单商品均已下架或不可购买', icon: 'none' })
      return
    }
    const skippedText =
      result.skippedSkuIds.length > 0 ? `，${result.skippedSkuIds.length} 个失效商品已跳过` : ''
    uni.showModal({
      title: '已加入购物车',
      content: `已按当前实时价格将 ${result.cartSkuIds.length} 种商品加入购物车${skippedText}。`,
      confirmText: '去购物车',
      cancelText: '继续看看',
      success: (res) => {
        if (res.confirm) {
          uni.navigateTo({ url: '/pages/cart/index' })
        }
      }
    })
  } catch (err) {
    const apiErr = err as ApiError
    if (apiErr?.message) {
      uni.showToast({ title: apiErr.message, icon: 'none' })
    }
  } finally {
    reorderLoadingId.value = ''
  }
}

function handleCallService(): void {
  if (!SERVICE_PHONE) {
    uni.showToast({ title: '客服/业务员电话未配置，请联系平台运营', icon: 'none' })
    return
  }
  callPhone(SERVICE_PHONE).catch((err) => {
    const message = err instanceof Error ? err.message : '拨号失败'
    if (!/cancel/i.test(message)) {
      uni.showToast({ title: message, icon: 'none' })
    }
  })
}

// ---------- 账号注销 ----------
const deleteVisible = ref(false)
const deleteInput = ref('')
const deleteSubmitting = ref(false)
const deleteError = ref('')

function openDeleteDialog(): void {
  deleteInput.value = ''
  deleteError.value = ''
  deleteVisible.value = true
}

function closeDeleteDialog(): void {
  if (deleteSubmitting.value) return
  deleteVisible.value = false
}

async function confirmDeleteAccount(): Promise<void> {
  if (deleteSubmitting.value) return
  if (deleteInput.value.trim() !== 'DELETE') {
    deleteError.value = '请输入大写的 DELETE 以确认注销账号'
    return
  }
  deleteSubmitting.value = true
  deleteError.value = ''
  try {
    await deleteAccount(deleteInput.value.trim(), true)
    deleteVisible.value = false
    cart.reset()
    auth.resetSession()
    uni.reLaunch({ url: '/pages/login/index' })
    uni.showToast({ title: '账号已注销', icon: 'none' })
  } catch (err) {
    const apiErr = err as ApiError
    if (apiErr?.status === 409 || apiErr?.code === ERROR_CODE.COMMON_CONFLICT) {
      deleteError.value =
        apiErr.message || '存在未结清账单、在途订单、在途售后、负佣金或待审核提现，暂不可注销，请先处理完毕'
    } else {
      deleteError.value = apiErr?.message || '注销失败，请稍后重试'
    }
    uni.showToast({ title: deleteError.value, icon: 'none', duration: 3000 })
  } finally {
    deleteSubmitting.value = false
  }
}

function handleLogout(): void {
  uni.showModal({
    title: '退出登录',
    content: '确认退出当前账号？',
    confirmText: '退出',
    success: (res) => {
      if (!res.confirm) {
        return
      }
      void (async () => {
        await auth.logout()
        cart.reset()
        uni.reLaunch({ url: '/pages/login/index' })
      })()
    }
  })
}
</script>

<template>
  <view class="page mine-page">
    <!-- 双角色分段切换器：仅同时具备 OWNER 与 SALESMAN 时显示 -->
    <view v-if="isDualRole" class="role-segment">
      <view
        class="role-segment__item"
        :class="{ 'is-active': roleView === 'OWNER' }"
        @tap="switchRoleView('OWNER')"
      >
        <text class="role-segment__text">门店老板</text>
      </view>
      <view
        class="role-segment__item"
        :class="{ 'is-active': roleView === 'SALESMAN' }"
        @tap="switchRoleView('SALESMAN')"
      >
        <text class="role-segment__text">业务员</text>
      </view>
    </view>

    <view class="mine-card card">
      <view class="mine-user">
        <view class="mine-user__avatar">
          <text class="mine-user__avatar-text">{{ auth.nickname.slice(0, 1) }}</text>
        </view>
        <view class="mine-user__info">
          <view class="mine-user__name ellipsis">{{ auth.nickname }}</view>
          <view class="mine-user__meta">
            <text v-if="auth.maskedPhone" class="num">{{ auth.maskedPhone }}</text>
            <text v-else>已登录账号</text>
          </view>
          <view class="mine-user__roles">
            <text v-for="role in roleLabels" :key="role" class="mine-role-tag">{{ role }}</text>
            <text v-if="roleLabels.length === 0" class="muted">暂无角色</text>
          </view>
        </view>
      </view>

      <view v-if="auth.storeContext" class="mine-store">
        <view class="mine-store__main">
          <view class="mine-store__name ellipsis">
            {{ auth.currentStore?.storeName || `门店 ${auth.storeContext.currentStoreId}` }}
          </view>
          <view class="mine-store__meta">
            <text>{{ isOwner ? '店主（OWNER）' : '店员（STAFF）' }}</text>
            <text class="mine-store__dot">·</text>
            <text>{{ authStatusLabel }}</text>
            <StatusBadge
              v-if="auth.storeContext.storeAuthStatus"
              :status="auth.storeContext.storeAuthStatus"
              :label="authStatusLabel"
              class="mine-store__badge"
            />
          </view>
        </view>
        <view class="mine-store__switch" @tap="goStoreSwitch">
          <text class="mine-store__switch-text">切换门店</text>
        </view>
      </view>

      <view v-else class="mine-no-store">
        <view class="mine-no-store__text">
          {{
            hasSalesmanRole
              ? '当前账号未关联门店成员关系，可在下方业务员工作台进行拜访打卡、代下单与推广奖励管理。'
              : '当前账号尚未关联门店，提交门店入驻资料后由平台审核认证。'
          }}
        </view>
        <view v-if="!hasSalesmanRole" class="btn-primary mine-no-store__btn" @tap="goStoreRegister">
          <text>申请门店入驻</text>
        </view>
      </view>
    </view>

    <!-- 门店认证提醒 -->
    <view
      v-if="roleView === 'OWNER' && auth.storeContext && auth.storeContext.storeAuthStatus !== STORE_AUTH_STATUS.APPROVED"
      class="mine-store-banner"
    >
      <view class="mine-store-banner__text">
        <view class="strong">门店未认证，暂无法查看批发价</view>
        <view class="muted">
          {{
            auth.storeContext?.storeAuthStatus === STORE_AUTH_STATUS.REJECTED
              ? '认证被驳回，请修改门店资料后重新联系审核'
              : '上传营业执照并通过审核后解锁真实批发价'
          }}
        </view>
      </view>
      <view class="mine-store-banner__cta" @tap="goStoreRegister">
        <text>查看资料</text>
      </view>
    </view>

    <!-- 店主工作台 -->
    <template v-if="roleView === 'OWNER' && hasOwnerRole">
      <view class="owner-credit" :class="{ 'owner-credit--danger': creditDanger }" @tap="goCredit">
        <view class="owner-credit__head">
          <text class="owner-credit__title">月结赊销额度</text>
          <text v-if="creditState === 'LOADED' && creditAccount" class="owner-credit__badge">
            {{ creditStatusText }}
          </text>
          <text v-else-if="creditState === 'NO_ACCOUNT'" class="owner-credit__badge">未开户</text>
          <text v-else-if="creditState === 'ERROR'" class="owner-credit__badge">查询失败</text>
          <text v-else class="owner-credit__badge">加载中</text>
        </view>
        <template v-if="creditState === 'LOADED' && creditAccount">
          <view class="owner-credit__label">可用额度（元）</view>
          <view class="owner-credit__available num">{{ creditAccount.availableAmount }}</view>
          <view class="owner-credit__bar">
            <view class="owner-credit__bar-fill" :style="{ width: `${creditUsedPercent}%` }" />
          </view>
          <view class="owner-credit__meta">
            <text class="num">已用 ¥{{ creditAccount.usedAmount }}</text>
            <text class="num">总额 ¥{{ creditAccount.totalCredit }}</text>
            <text v-if="compareMoney(creditAccount.frozenAmount, '0.00') === 1" class="num">
              冻结 ¥{{ creditAccount.frozenAmount }}
            </text>
          </view>
        </template>
        <template v-else-if="creditState === 'NO_ACCOUNT'">
          <view class="owner-credit__empty">当前门店尚未开立授信账户，请联系平台财务开户</view>
        </template>
        <template v-else-if="creditState === 'ERROR'">
          <view class="owner-credit__empty">授信账户查询失败，点击重试</view>
        </template>
        <template v-else>
          <view class="owner-credit__empty">正在查询授信账户…</view>
        </template>
        <view class="owner-credit__foot">
          <text>查看账单明细 / 立即还款</text>
          <text class="owner-credit__arrow">›</text>
        </view>
      </view>

      <view class="card owner-grid-card">
        <view class="owner-grid">
          <view class="owner-grid__item" @tap="jumpOrderStatus(ORDER_STATUS.WAIT_PAY)">
            <text class="owner-grid__num num">{{ ownerCounts.waitPay ?? '—' }}</text>
            <text class="owner-grid__label">待付款</text>
          </view>
          <view class="owner-grid__item" @tap="jumpOrderStatus(ORDER_STATUS.PAID_WAIT_PICK)">
            <text class="owner-grid__num num">{{ ownerCounts.waitPick ?? '—' }}</text>
            <text class="owner-grid__label">待配货</text>
          </view>
          <view class="owner-grid__item" @tap="jumpOrderStatus(ORDER_STATUS.SHIPPED)">
            <text class="owner-grid__num num">{{ ownerCounts.waitShip ?? '—' }}</text>
            <text class="owner-grid__label">待收货</text>
          </view>
          <view class="owner-grid__item" @tap="goReturns">
            <text class="owner-grid__num num">{{ ownerCounts.pendingReturns ?? '—' }}</text>
            <text class="owner-grid__label">待审售后</text>
          </view>
        </view>
      </view>

      <view class="card owner-frequent">
        <view class="section-head">
          <text class="section-title">常购订单</text>
          <text class="section-more" @tap="jumpOrderStatus(ORDER_STATUS.COMPLETED)">全部订单</text>
        </view>
        <view v-if="ownerLoading && frequentOrders.length === 0" class="muted owner-frequent__empty">
          正在加载…
        </view>
        <view v-else-if="frequentOrders.length === 0" class="muted owner-frequent__empty">
          暂无已完成订单，完成订单后可一键再来一单
        </view>
        <view v-else>
          <view v-for="order in frequentOrders" :key="String(order.id)" class="owner-frequent__row">
            <view class="owner-frequent__info">
              <view class="owner-frequent__no num ellipsis">单号 {{ order.orderNo }}</view>
              <view class="owner-frequent__meta">
                <text>{{ order.createTime || '—' }}</text>
                <text class="num owner-frequent__amount">¥{{ order.totalAmount }}</text>
              </view>
            </view>
            <view
              class="owner-frequent__btn"
              :class="{ 'is-disabled': reorderLoadingId === String(order.id) }"
              @tap.stop="handleReorder(order)"
            >
              <text>{{ reorderLoadingId === String(order.id) ? '加购中…' : '再来一单' }}</text>
            </view>
          </view>
        </view>
      </view>

      <view class="card mine-menu">
        <view class="mine-menu__row" @tap="goMembers">
          <text class="mine-menu__label">门店子账号管理</text>
          <text class="mine-menu__arrow">›</text>
        </view>
        <view class="mine-menu__row" @tap="goStoreRegister">
          <text class="mine-menu__label">门店资料 / 入驻认证</text>
          <text class="mine-menu__arrow">›</text>
        </view>
        <view class="mine-menu__row" @tap="goInvoice">
          <text class="mine-menu__label">开票抬头与申请</text>
          <text class="mine-menu__arrow">›</text>
        </view>
        <view class="mine-menu__row" @tap="goReturns">
          <text class="mine-menu__label">售后退货与破损仅退款</text>
          <text class="mine-menu__arrow">›</text>
        </view>
        <view class="mine-menu__row" @tap="goCredit">
          <text class="mine-menu__label">月结账单与预存款</text>
          <text class="mine-menu__arrow">›</text>
        </view>
        <view class="mine-menu__row" @tap="handleCallService">
          <text class="mine-menu__label">一键联系客服 / 业务员</text>
          <text class="mine-menu__arrow">›</text>
        </view>
      </view>
    </template>

    <!-- 业务员工作台 -->
    <template v-else-if="roleView === 'SALESMAN' && hasSalesmanRole">
      <view class="card sfa-workbench">
        <view class="sfa-checkin-wrap">
          <view class="sfa-checkin-ring">
            <view class="sfa-checkin-btn" @tap="goVisit">
              <text class="sfa-checkin-btn__text">拜访</text>
              <text class="sfa-checkin-btn__text">打卡</text>
            </view>
          </view>
          <text class="sfa-checkin-tip">
            {{ visitsLoaded ? `今日已拜访 ${todayVisitCount} 次` : '点击进入打卡（需相机现拍）' }}
          </text>
        </view>

        <view class="sfa-kpis">
          <view class="sfa-kpi" @tap="goVisit">
            <text class="sfa-kpi__label">今日拜访</text>
            <text class="sfa-kpi__value num">{{ visitsLoaded ? todayVisitCount : '—' }}</text>
            <text class="sfa-kpi__sub">
              本月 {{ dashboard ? dashboard.monthVisitCount : '—' }} 次{{
                dashboard && dashboard.pendingReviewCount > 0 ? ` · 待审 ${dashboard.pendingReviewCount}` : ''
              }}
            </text>
          </view>
          <view class="sfa-kpi" @tap="goAssistedOrder">
            <text class="sfa-kpi__label">名下门店</text>
            <text class="sfa-kpi__value num">{{ dashboard ? dashboard.storeCount : '—' }}</text>
            <text class="sfa-kpi__sub">点击进入代下单</text>
          </view>
        </view>

        <view class="sfa-action-row">
          <view class="sfa-action-btn" @tap="goAssistedOrder">
            <text class="sfa-action-btn__title">模式 A 代下单</text>
            <text class="sfa-action-btn__sub">选门店与 SKU，生成待店主确认订单</text>
          </view>
        </view>
      </view>

      <view class="card sfa-promo">
        <view class="section-head">
          <text class="section-title">推广奖励</text>
          <text class="section-more" @tap="goCommission">明细与提现</text>
        </view>
        <view v-if="salesLoading && commissionState === 'IDLE'" class="muted sfa-promo__empty">
          正在查询推广账户…
        </view>
        <view v-else-if="commissionState === 'ERROR' || !commissionAccount" class="muted sfa-promo__empty">
          推广账户暂不可用，请稍后重试
        </view>
        <template v-else>
          <view class="sfa-promo__balance-row">
            <view>
              <view class="sfa-promo__label">可提现余额（元）</view>
              <text
                class="sfa-promo__balance num"
                :class="{ 'sfa-promo__balance--negative': commissionNegative }"
              >
                ¥{{ commissionAccount.availableBalance }}
              </text>
            </view>
            <text v-if="commissionNegative" class="badge-scrap">待追偿</text>
          </view>
          <view v-if="commissionNegative && commissionAccount.debtWarning" class="sfa-promo__warning">
            {{ commissionAccount.debtWarning }}
          </view>
          <view class="sfa-promo__stats">
            <view class="sfa-promo__stat">
              <text class="sfa-promo__stat-label">待结算</text>
              <text class="sfa-promo__stat-value num">
                {{ commissionPending !== null ? `¥${commissionPending}` : '—' }}
              </text>
            </view>
            <view class="sfa-promo__stat">
              <text class="sfa-promo__stat-label">累计收益</text>
              <text class="sfa-promo__stat-value num">
                {{ commissionCumulative !== null ? `¥${commissionCumulative}` : '—' }}
              </text>
            </view>
            <view class="sfa-promo__stat">
              <text class="sfa-promo__stat-label">已提现</text>
              <text class="sfa-promo__stat-value num">¥{{ commissionAccount.totalWithdrawn }}</text>
            </view>
          </view>
          <view class="btn-primary sfa-promo__btn" @tap="goCommission">
            <text>申请提现 / 查看流水</text>
          </view>
        </template>
      </view>

      <view class="card mine-menu">
        <view class="mine-menu__row" @tap="goVisit">
          <text class="mine-menu__label">拜访打卡与历史记录</text>
          <text class="mine-menu__arrow">›</text>
        </view>
        <view class="mine-menu__row" @tap="goAssistedOrder">
          <text class="mine-menu__label">模式 A 代下单</text>
          <text class="mine-menu__arrow">›</text>
        </view>
        <view class="mine-menu__row" @tap="goCommission">
          <text class="mine-menu__label">推广奖励与提现</text>
          <text class="mine-menu__arrow">›</text>
        </view>
        <view class="mine-menu__row" @tap="handleCallService">
          <text class="mine-menu__label">一键联系平台客服</text>
          <text class="mine-menu__arrow">›</text>
        </view>
      </view>
    </template>

    <!-- 店员（无 OWNER/SALESMAN 角色）简化入口 -->
    <template v-else>
      <view class="card mine-menu">
        <view class="mine-menu__row" @tap="goStoreRegister">
          <text class="mine-menu__label">门店资料 / 入驻认证</text>
          <text class="mine-menu__arrow">›</text>
        </view>
        <view class="mine-menu__row" @tap="goReturns">
          <text class="mine-menu__label">售后记录</text>
          <text class="mine-menu__arrow">›</text>
        </view>
        <view class="mine-menu__row" @tap="goStoreSwitch">
          <text class="mine-menu__label">切换门店</text>
          <text class="mine-menu__value">{{ auth.stores.length }} 家</text>
        </view>
        <view class="mine-menu__row" @tap="handleCallService">
          <text class="mine-menu__label">一键联系客服 / 业务员</text>
          <text class="mine-menu__arrow">›</text>
        </view>
      </view>
    </template>

    <!-- 通用合规与账号操作 -->
    <view class="card mine-menu mine-menu--common">
      <view class="mine-menu__row" @tap="goStoreSwitch">
        <text class="mine-menu__label">切换门店</text>
        <text class="mine-menu__value">{{ auth.stores.length }} 家</text>
      </view>
      <view class="mine-menu__row" @tap="goLegal('privacy')">
        <text class="mine-menu__label">用户隐私政策</text>
        <text class="mine-menu__arrow">›</text>
      </view>
      <view class="mine-menu__row" @tap="goLegal('sdk')">
        <text class="mine-menu__label">第三方 SDK 共享清单</text>
        <text class="mine-menu__arrow">›</text>
      </view>
      <view class="mine-menu__row" @tap="openDeleteDialog">
        <text class="mine-menu__label">账号注销</text>
        <text class="mine-menu__arrow">›</text>
      </view>
      <view class="mine-menu__row mine-menu__row--danger" @tap="handleLogout">
        <text class="mine-menu__label mine-menu__label--danger">退出登录</text>
      </view>
    </view>

    <!-- 账号注销强校验弹窗 -->
    <view v-if="deleteVisible" class="delete-mask" @touchmove.stop.prevent>
      <view class="delete-dialog">
        <view class="delete-dialog__title">注销账号</view>
        <view class="delete-dialog__desc">
          注销后当前账号将无法登录，购物车与登录态会被清空；如存在未结清账单、在途订单、在途售后、负佣金或待审核提现将无法注销。
          请输入大写 <text class="delete-dialog__strong">DELETE</text> 确认操作。
        </view>
        <input
          v-model="deleteInput"
          class="delete-dialog__input"
          maxlength="16"
          placeholder="请输入 DELETE"
          :disabled="deleteSubmitting"
        />
        <view v-if="deleteError" class="delete-dialog__error">{{ deleteError }}</view>
        <view class="delete-dialog__actions">
          <view class="delete-dialog__btn delete-dialog__btn--ghost" @tap="closeDeleteDialog">
            <text>取消</text>
          </view>
          <view
            class="delete-dialog__btn delete-dialog__btn--danger"
            :class="{ 'is-disabled': deleteSubmitting }"
            @tap="confirmDeleteAccount"
          >
            <text>{{ deleteSubmitting ? '注销中…' : '确认注销' }}</text>
          </view>
        </view>
      </view>
    </view>

    <PrivacyGate @accepted="handlePrivacyAccepted" />
  </view>
</template>

<style scoped lang="scss">
.mine-page {
  padding: 24rpx $page-pad 64rpx;
}

.role-segment {
  display: flex;
  height: $hit-min;
  padding: 8rpx;
  margin-bottom: 16rpx;
  border-radius: $r-full;
  background: $gray-100;
  border: 2rpx solid $border-subtle;
}

.role-segment__item {
  flex: 1;
  min-height: 72rpx;
  border-radius: $r-full;
  display: flex;
  align-items: center;
  justify-content: center;
}

.role-segment__item.is-active {
  background: $bg-surface;
  box-shadow: $shadow-sm;
}

.role-segment__text {
  font-size: $fs-base;
  color: $text-3;
  font-weight: $fw-medium;
}

.role-segment__item.is-active .role-segment__text {
  color: $brand-600;
  font-weight: $fw-semibold;
}

.mine-card {
  margin-bottom: 16rpx;
}

.mine-user {
  display: flex;
  align-items: center;
}

.mine-user__avatar {
  width: 96rpx;
  height: 96rpx;
  border-radius: $r-full;
  background: $brand-50;
  border: 2rpx solid $brand-200;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.mine-user__avatar-text {
  color: $brand-700;
  font-size: 40rpx;
  font-weight: $fw-semibold;
}

.mine-user__info {
  margin-left: 20rpx;
  min-width: 0;
  flex: 1;
}

.mine-user__name {
  font-size: 34rpx;
  font-weight: $fw-semibold;
  color: $text-1;
}

.mine-user__meta {
  margin-top: 4rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.mine-user__roles {
  display: flex;
  flex-wrap: wrap;
  gap: 8rpx;
  margin-top: 8rpx;
}

.mine-role-tag {
  @include badge($brand-50, $brand-700, $brand-200);
}

.mine-store {
  margin-top: 24rpx;
  padding-top: 20rpx;
  border-top: 2rpx solid $border-subtle;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.mine-store__main {
  min-width: 0;
  flex: 1;
}

.mine-store__name {
  font-size: $fs-list;
  font-weight: $fw-semibold;
  color: $text-1;
}

.mine-store__meta {
  margin-top: 8rpx;
  font-size: $fs-sm;
  color: $text-3;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8rpx;
}

.mine-store__dot {
  color: $text-disabled;
}

.mine-store__switch {
  flex-shrink: 0;
  min-height: $hit-min;
  padding: 0 24rpx;
  display: flex;
  align-items: center;
  border-radius: $r-full;
  background: $brand-50;
  border: 2rpx solid $brand-200;
}

.mine-store__switch-text {
  font-size: $fs-sm;
  color: $brand-700;
  font-weight: $fw-medium;
}

.mine-no-store {
  margin-top: 24rpx;
  padding-top: 20rpx;
  border-top: 2rpx solid $border-subtle;
}

.mine-no-store__text {
  font-size: $fs-sm;
  color: $text-3;
  line-height: 1.6;
}

.mine-no-store__btn {
  margin-top: 16rpx;
}

.mine-store-banner {
  display: flex;
  align-items: center;
  gap: 16rpx;
  padding: 20rpx 24rpx;
  margin-bottom: 16rpx;
  background: $amber-50;
  border-left: 4rpx solid $amber-500;
  border-radius: $r-md;
}

.mine-store-banner__text {
  flex: 1;
  min-width: 0;
  color: $amber-700;
  font-size: $fs-sm;
  line-height: 1.5;
}

.mine-store-banner__cta {
  min-height: $hit-min;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0 20rpx;
  border-radius: $r-full;
  background: $amber-500;
  color: $gray-0;
  font-size: $fs-sm;
  font-weight: $fw-semibold;
}

/* 店主工作台：实心 #0A72E0 额度卡，冻结/逾期切换 #E5484D */
.owner-credit {
  background: $brand-600;
  border-radius: $r-lg;
  padding: 28rpx;
  margin-bottom: 16rpx;
  box-shadow: $shadow-brand;
  color: $gray-0;
}

.owner-credit--danger {
  background: $danger-500;
  box-shadow: $shadow-md;
}

.owner-credit__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12rpx;
}

.owner-credit__title {
  font-size: $fs-base;
  font-weight: $fw-medium;
  color: $gray-0;
}

.owner-credit__badge {
  height: 40rpx;
  padding: 0 14rpx;
  display: inline-flex;
  align-items: center;
  border-radius: $r-xs;
  background: rgba(255, 255, 255, 0.22);
  font-size: $fs-badge;
  font-weight: $fw-semibold;
  color: $gray-0;
}

.owner-credit__label {
  margin-top: 20rpx;
  font-size: $fs-sm;
  opacity: 0.86;
}

.owner-credit__available {
  margin-top: 4rpx;
  font-size: $fs-kpi;
  font-weight: $fw-bold;
  color: $gray-0;
  line-height: 1.15;
}

.owner-credit__bar {
  margin-top: 20rpx;
  height: 12rpx;
  border-radius: $r-full;
  background: rgba(255, 255, 255, 0.25);
  overflow: hidden;
}

.owner-credit__bar-fill {
  height: 100%;
  border-radius: $r-full;
  background: $gray-0;
}

.owner-credit__meta {
  margin-top: 12rpx;
  display: flex;
  flex-wrap: wrap;
  gap: 20rpx;
  font-size: $fs-sm;
  color: $gray-0;
  opacity: 0.92;
}

.owner-credit__empty {
  margin-top: 20rpx;
  font-size: $fs-base;
  color: $gray-0;
  line-height: 1.5;
}

.owner-credit__foot {
  margin-top: 20rpx;
  padding-top: 16rpx;
  border-top: 2rpx solid rgba(255, 255, 255, 0.25);
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: 64rpx;
  font-size: $fs-sm;
  color: $gray-0;
}

.owner-credit__arrow {
  font-size: 36rpx;
}

.owner-grid-card {
  margin-bottom: 16rpx;
}

.owner-grid {
  display: flex;
}

.owner-grid__item {
  flex: 1;
  min-height: 120rpx;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8rpx;
}

.owner-grid__num {
  font-size: $fs-card-title;
  font-weight: $fw-semibold;
  color: $text-1;
}

.owner-grid__label {
  font-size: $fs-sm;
  color: $text-3;
}

.owner-frequent {
  margin-bottom: 16rpx;
}

.owner-frequent__empty {
  padding: 24rpx 0;
  text-align: center;
}

.owner-frequent__row {
  display: flex;
  align-items: center;
  gap: 16rpx;
  padding: 16rpx 0;
  border-top: 2rpx solid $border-subtle;
  min-height: $hit-min;
}

.owner-frequent__info {
  flex: 1;
  min-width: 0;
}

.owner-frequent__no {
  font-size: $fs-sm;
  color: $text-3;
}

.owner-frequent__meta {
  margin-top: 8rpx;
  display: flex;
  align-items: center;
  gap: 16rpx;
  font-size: $fs-aux;
  color: $text-4;
}

.owner-frequent__amount {
  color: $text-1;
  font-size: $fs-base;
  font-weight: $fw-semibold;
}

.owner-frequent__btn {
  flex-shrink: 0;
  min-height: $hit-min;
  padding: 0 24rpx;
  display: flex;
  align-items: center;
  border-radius: $r-full;
  background: $brand-50;
  border: 2rpx solid $brand-200;
  color: $brand-700;
  font-size: $fs-sm;
  font-weight: $fw-medium;
}

.owner-frequent__btn.is-disabled {
  opacity: 0.6;
}

/* 业务员工作台 */
.sfa-workbench {
  margin-bottom: 16rpx;
}

.sfa-checkin-wrap {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 24rpx 0 28rpx;
}

.sfa-checkin-ring {
  width: 240rpx;
  height: 240rpx;
  border-radius: $r-full;
  border: 2rpx dashed $brand-300;
  display: flex;
  align-items: center;
  justify-content: center;
}

.sfa-checkin-btn {
  width: 200rpx;
  height: 200rpx;
  border-radius: $r-full;
  background: $brand-600;
  box-shadow: $shadow-brand;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4rpx;
}

.sfa-checkin-btn:active {
  background: $brand-700;
}

.sfa-checkin-btn__text {
  color: $gray-0;
  font-size: $fs-title;
  font-weight: $fw-semibold;
  line-height: 1.2;
}

.sfa-checkin-tip {
  margin-top: 16rpx;
  font-size: $fs-sm;
  color: $text-3;
}

.sfa-kpis {
  display: flex;
  gap: 16rpx;
}

.sfa-kpi {
  flex: 1;
  padding: 20rpx;
  border-radius: $r-md;
  background: $gray-50;
  border: 2rpx solid $border-subtle;
  display: flex;
  flex-direction: column;
  min-height: 160rpx;
}

.sfa-kpi__label {
  font-size: $fs-sm;
  color: $text-3;
}

.sfa-kpi__value {
  margin-top: 8rpx;
  font-size: $fs-kpi;
  font-weight: $fw-bold;
  color: $text-1;
  line-height: 1.1;
}

.sfa-kpi__sub {
  margin-top: 8rpx;
  font-size: $fs-aux;
  color: $text-4;
}

.sfa-action-row {
  margin-top: 16rpx;
}

.sfa-action-btn {
  min-height: $hit-min;
  padding: 20rpx 24rpx;
  border-radius: $r-md;
  background: $brand-50;
  border: 2rpx solid $brand-200;
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 6rpx;
}

.sfa-action-btn__title {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $brand-700;
}

.sfa-action-btn__sub {
  font-size: $fs-sm;
  color: $text-3;
}

.sfa-promo {
  margin-bottom: 16rpx;
}

.sfa-promo__empty {
  padding: 24rpx 0;
  text-align: center;
}

.sfa-promo__balance-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12rpx;
  margin-top: 8rpx;
}

.sfa-promo__label {
  font-size: $fs-sm;
  color: $text-3;
}

.sfa-promo__balance {
  display: block;
  margin-top: 6rpx;
  font-size: $fs-money;
  font-weight: $fw-bold;
  color: $text-1;
  line-height: 1.2;
}

.sfa-promo__balance--negative {
  color: $danger-500;
}

.sfa-promo__warning {
  margin-top: 12rpx;
  padding: 16rpx 20rpx;
  border-radius: $r-md;
  background: $danger-50;
  border: 2rpx solid $danger-200;
  color: $danger-700;
  font-size: $fs-sm;
  line-height: 1.5;
}

.sfa-promo__stats {
  display: flex;
  margin-top: 20rpx;
  padding-top: 16rpx;
  border-top: 2rpx solid $border-subtle;
}

.sfa-promo__stat {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 6rpx;
}

.sfa-promo__stat-label {
  font-size: $fs-aux;
  color: $text-4;
}

.sfa-promo__stat-value {
  font-size: $fs-base;
  font-weight: $fw-semibold;
  color: $text-1;
}

.sfa-promo__btn {
  margin-top: 24rpx;
}

.mine-menu {
  padding: 0 24rpx;
}

.mine-menu--common {
  margin-top: 16rpx;
}

.mine-menu__row {
  min-height: $hit-min;
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 2rpx solid $border-subtle;
}

.mine-menu__row:last-child {
  border-bottom: 0;
}

.mine-menu__label {
  font-size: $fs-base;
  color: $text-1;
}

.mine-menu__label--danger {
  color: $danger-700;
}

.mine-menu__value {
  font-size: $fs-sm;
  color: $text-3;
}

.mine-menu__arrow {
  font-size: 36rpx;
  color: $text-disabled;
}

.delete-mask {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 500;
  background: rgba(14, 20, 28, 0.55);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0 48rpx;
}

.delete-dialog {
  width: 100%;
  background: $bg-surface;
  border-radius: $r-lg;
  padding: 32rpx 28rpx;
  box-shadow: $shadow-lg;
}

.delete-dialog__title {
  font-size: $fs-title;
  font-weight: $fw-semibold;
  color: $text-1;
  text-align: center;
}

.delete-dialog__desc {
  margin-top: 16rpx;
  font-size: $fs-sm;
  color: $text-3;
  line-height: 1.7;
}

.delete-dialog__strong {
  color: $danger-700;
  font-weight: $fw-bold;
}

.delete-dialog__input {
  margin-top: 20rpx;
  height: $hit-min;
  padding: 0 24rpx;
  border-radius: $r-md;
  background: $gray-50;
  border: 2rpx solid $border-strong;
  font-size: $fs-list;
  color: $text-1;
}

.delete-dialog__error {
  margin-top: 12rpx;
  font-size: $fs-sm;
  color: $danger-700;
  line-height: 1.5;
}

.delete-dialog__actions {
  margin-top: 24rpx;
  display: flex;
  gap: 16rpx;
}

.delete-dialog__btn {
  flex: 1;
  min-height: $hit-min;
  border-radius: $r-md;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: $fs-base;
  font-weight: $fw-semibold;
}

.delete-dialog__btn--ghost {
  background: $gray-100;
  color: $text-2;
}

.delete-dialog__btn--danger {
  background: $danger-500;
  color: $gray-0;
}

.delete-dialog__btn.is-disabled {
  opacity: 0.6;
}
</style>
