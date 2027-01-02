<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { ROLE, ROLE_LABELS } from '@/types/auth'
import { layoutChildren } from '@/router/routes'
import { listAdminStores } from '@/api/customers'
import { listAdminOrders } from '@/api/orders'
import { listOfflinePayments } from '@/api/payments'
import { listAdminReturns } from '@/api/returns'
import { listWithdraws } from '@/api/dist'
import { listVisits } from '@/api/sfa'
import { listAdminInvoices } from '@/api/invoice'
import { listCreditRepayments } from '@/api/credit'

interface KpiItem {
  key: string
  label: string
  value: number | null
  unit: string
  hint: string
  path: string
  roles: string[]
}

const auth = useAuthStore()
const router = useRouter()
const loading = ref(true)

const ALL_KPIS: KpiItem[] = [
  {
    key: 'pendingStores',
    label: '待审门店',
    value: null,
    unit: '家',
    hint: '门店认证待审核',
    path: '/customers/stores',
    roles: [ROLE.SUPER_ADMIN, ROLE.ADMIN, ROLE.SALES_MANAGER]
  },
  {
    key: 'pendingReturns',
    label: '待处理售后',
    value: null,
    unit: '笔',
    hint: '退货/破损仅退款待审核',
    path: '/returns',
    roles: [ROLE.SUPER_ADMIN, ROLE.ADMIN, ROLE.WAREHOUSE, ROLE.FINANCE]
  },
  {
    key: 'pendingWithdraws',
    label: '待审提现',
    value: null,
    unit: '笔',
    hint: '提现申请待财务审核打款',
    path: '/dist',
    roles: [ROLE.SUPER_ADMIN, ROLE.FINANCE]
  },
  {
    key: 'pendingVisits',
    label: '待审拜访',
    value: null,
    unit: '条',
    hint: '外勤拜访 PENDING_REVIEW',
    path: '/sfa',
    roles: [ROLE.SUPER_ADMIN, ROLE.SALES_MANAGER]
  },
  {
    key: 'pendingInvoices',
    label: '待处理开票',
    value: null,
    unit: '笔',
    hint: '开票申请已提交待受理',
    path: '/invoices',
    roles: [ROLE.SUPER_ADMIN, ROLE.FINANCE]
  },
  {
    key: 'pendingRepayments',
    label: '待核销还款',
    value: null,
    unit: '笔',
    hint: '线下对公还款回单待核销',
    path: '/credit',
    roles: [ROLE.SUPER_ADMIN, ROLE.FINANCE]
  },
  {
    key: 'pendingPickOrders',
    label: '待配货订单',
    value: null,
    unit: '笔',
    hint: '已付款待配货 PAID_WAIT_PICK',
    path: '/orders',
    roles: [ROLE.SUPER_ADMIN, ROLE.ADMIN, ROLE.WAREHOUSE, ROLE.FINANCE]
  },
  {
    key: 'pendingOfflinePayments',
    label: '待核销对公',
    value: null,
    unit: '笔',
    hint: '对公转账回单待核销 WAIT_VERIFY',
    path: '/payments',
    roles: [ROLE.SUPER_ADMIN, ROLE.FINANCE]
  }
]

const kpis = ref<KpiItem[]>(ALL_KPIS.filter((item) => auth.hasRole(item.roles)))

async function loadKpiValue(item: KpiItem): Promise<number | null> {
  try {
    // 新接口优先使用分页 total（pageSize=1），避免全表 .length 在数据量大时被截断/浪费
    if (item.key === 'pendingPickOrders') {
      const result = await listAdminOrders({ status: 'PAID_WAIT_PICK', page: 1, size: 1 })
      return result.total
    }
    if (item.key === 'pendingOfflinePayments') {
      const result = await listOfflinePayments({ offlineVerifyStatus: 'WAIT_VERIFY', page: 1, size: 1 })
      return result.total
    }
    let list: unknown[] = []
    if (item.key === 'pendingStores') {
      list = await listAdminStores({ authStatus: 'PENDING' })
    } else if (item.key === 'pendingReturns') {
      list = await listAdminReturns({ status: 'PENDING' })
    } else if (item.key === 'pendingWithdraws') {
      list = await listWithdraws({ status: 'PENDING_REVIEW' })
    } else if (item.key === 'pendingVisits') {
      list = await listVisits({ status: 'PENDING_REVIEW' })
    } else if (item.key === 'pendingInvoices') {
      list = await listAdminInvoices({ status: 'SUBMITTED' })
    } else if (item.key === 'pendingRepayments') {
      list = await listCreditRepayments({ status: 'PENDING', channel: 'OFFLINE_TRANSFER' })
    }
    return Array.isArray(list) ? list.length : null
  } catch {
    return null
  }
}

async function loadKpis(): Promise<void> {
  loading.value = true
  const results = await Promise.all(kpis.value.map((item) => loadKpiValue(item)))
  kpis.value = kpis.value.map((item, index) => ({ ...item, value: results[index] ?? null }))
  loading.value = false
}

interface QuickEntry {
  path: string
  title: string
  icon: string
  group: string
}

const quickEntries = computed<QuickEntry[]>(() =>
  layoutChildren
    .filter((record) => record.path !== 'dashboard' && record.meta?.title && auth.hasRole(record.meta.roles))
    .map((record) => ({
      path: `/${record.path}`,
      title: record.meta?.title ?? '',
      icon: record.meta?.icon ?? 'Menu',
      group: record.meta?.group ?? ''
    }))
)

function roleLabel(role: string): string {
  return ROLE_LABELS[role] ?? role
}

function go(path: string): void {
  void router.push(path)
}

onMounted(() => {
  void loadKpis()
})
</script>

<template>
  <div>
    <div class="kpi-grid dashboard-kpis" v-loading="loading">
      <button
        v-for="item in kpis"
        :key="item.key"
        type="button"
        class="kpi-card kpi-card--clickable"
        :class="{ 'kpi-card--alert': item.value !== null && item.value > 0 }"
        @click="go(item.path)"
      >
        <div class="kpi-card__label">
          <span>{{ item.label }}</span>
          <span class="kpi-card__hint">{{ item.hint }}</span>
        </div>
        <div class="kpi-card__value">
          {{ item.value === null ? '—' : item.value }}<span class="kpi-card__unit">{{ item.unit }}</span>
        </div>
      </button>
    </div>

    <div class="page-card welcome">
      <div>
        <h2 class="welcome-title">你好，{{ auth.displayName }}</h2>
        <p class="welcome-sub">Sprint 3 管理后台已接入全部业务模块：门店、商品价格、仓储库存、订单履约与三联送货单、对公核销、售后、赊销、分销提现、外勤拜访、发票红冲与 Excel 导出。</p>
        <div class="roles">
          <span class="muted">当前角色：</span>
          <el-tag v-for="role in auth.roles" :key="role" size="small" effect="plain">{{ roleLabel(role) }}</el-tag>
          <span v-if="auth.roles.length === 0" class="muted">未分配后台角色</span>
        </div>
      </div>
      <div class="welcome-badge">v0.3.0 · Sprint 3</div>
    </div>

    <div class="page-card">
      <h3 class="section-title">我的可用模块</h3>
      <div class="entry-grid">
        <button v-for="entry in quickEntries" :key="entry.path" type="button" class="entry-card" @click="go(entry.path)">
          <div class="entry-icon">
            <el-icon :size="20"><component :is="entry.icon" /></el-icon>
          </div>
          <div class="entry-body">
            <div class="entry-title">{{ entry.title }}</div>
            <div class="entry-group">{{ entry.group }}</div>
          </div>
        </button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.dashboard-kpis {
  margin-bottom: 16px;
}

.kpi-card--clickable {
  text-align: left;
  cursor: pointer;
  font-family: inherit;
  transition: box-shadow 0.15s var(--ease-out), transform 0.15s var(--ease-out);
}

.kpi-card--clickable:hover {
  box-shadow: var(--shadow-md);
  transform: translateY(-1px);
}

.kpi-card__label {
  justify-content: space-between;
}

.kpi-card__value {
  font-family: var(--font-num);
  font-variant-numeric: tabular-nums lining-nums;
  font-size: var(--fs-28);
  font-weight: 600;
  color: var(--gray-900);
  line-height: 1.15;
}

.kpi-card__unit {
  font-size: var(--fs-13);
  font-weight: 400;
  color: var(--text-4);
  margin-left: 4px;
}

.welcome {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
  background: var(--bg-surface);
}

.welcome-title {
  margin: 0 0 6px;
  font-size: var(--fs-20);
  font-weight: 600;
}

.welcome-sub {
  margin: 0 0 12px;
  color: var(--text-3);
  font-size: var(--fs-13);
  line-height: 1.6;
}

.roles {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.welcome-badge {
  padding: 6px 12px;
  border-radius: var(--r-full);
  background: var(--brand-50);
  border: 1px solid var(--brand-200);
  color: var(--brand-700);
  font-size: var(--fs-12);
  white-space: nowrap;
}

.section-title {
  font-size: var(--fs-16);
  font-weight: 600;
  margin: 0 0 12px;
}

.entry-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: 12px;
}

.entry-card {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px;
  border: 1px solid var(--border-subtle);
  border-radius: var(--r-md);
  background: var(--bg-surface);
  box-shadow: var(--shadow-xs);
  cursor: pointer;
  text-align: left;
  transition: box-shadow 0.15s var(--ease-out), border-color 0.15s var(--ease-out);
}

.entry-card:hover {
  border-color: var(--brand-300);
  box-shadow: var(--shadow-sm);
}

.entry-icon {
  width: 38px;
  height: 38px;
  border-radius: var(--r-sm);
  background: var(--brand-50);
  color: var(--brand-600);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.entry-body {
  min-width: 0;
}

.entry-title {
  font-weight: 600;
  color: var(--text-1);
  font-size: var(--fs-14);
}

.entry-group {
  margin-top: 2px;
  font-size: var(--fs-12);
  color: var(--text-4);
}
</style>
