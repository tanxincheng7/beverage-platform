<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { downloadExport, type ExportType } from '@/api/exports'
import { useAuthStore } from '@/stores/auth'
import { ROLE } from '@/types/auth'

interface ExportItem {
  type: ExportType
  title: string
  desc: string
  roles: string[]
  filenamePrefix: string
}

const EXPORTS: ExportItem[] = [
  {
    type: 'orders',
    title: '订单明细表',
    desc: '按订单创建时间导出订单号、门店、收货人、状态、金额、支付/退款等明细（非 SUPER_ADMIN 手机号脱敏）。',
    roles: [ROLE.SUPER_ADMIN, ROLE.ADMIN, ROLE.FINANCE, ROLE.WAREHOUSE],
    filenamePrefix: '订单明细表'
  },
  {
    type: 'warehouse-outbound',
    title: '分仓出库单',
    desc: '按出库时间导出仓库、订单、商品明细、箱数、单价、行金额与收货信息（手机号按角色脱敏）。',
    roles: [ROLE.SUPER_ADMIN, ROLE.ADMIN, ROLE.WAREHOUSE],
    filenamePrefix: '分仓出库单'
  },
  {
    type: 'store-monthly-statement',
    title: '门店月度对账单',
    desc: '按门店 + 月份汇总订单数、商品金额、运费、应付、已付、已退与净额。',
    roles: [ROLE.SUPER_ADMIN, ROLE.FINANCE],
    filenamePrefix: '门店月度对账单'
  },
  {
    type: 'credit-overdue-aging',
    title: '逾期应收账龄表',
    desc: '未结清且已逾期账单：1-30 / 31-60 / 61-90 / >90 天分桶与未还金额。',
    roles: [ROLE.SUPER_ADMIN, ROLE.FINANCE],
    filenamePrefix: '逾期应收账龄表'
  },
  {
    type: 'commission-payouts',
    title: '佣金打款明细表',
    desc: '已打款提现申请明细（收款户名、开户行、银行卡号掩码、打款时间与凭证号）。',
    roles: [ROLE.SUPER_ADMIN, ROLE.FINANCE],
    filenamePrefix: '佣金打款明细表'
  }
]

const auth = useAuthStore()
const downloading = ref<ExportType | null>(null)
const dateRange = ref<[string, string] | null>(defaultRange())

function formatDate(date: Date): string {
  const y = date.getFullYear()
  const m = String(date.getMonth() + 1).padStart(2, '0')
  const d = String(date.getDate()).padStart(2, '0')
  return `${y}-${m}-${d}`
}

function defaultRange(): [string, string] {
  const end = new Date()
  const start = new Date()
  start.setDate(end.getDate() - 6)
  return [formatDate(start), formatDate(end)]
}

function dayDiff(start: string, end: string): number {
  const startTime = Date.parse(`${start}T00:00:00+08:00`)
  const endTime = Date.parse(`${end}T00:00:00+08:00`)
  return Math.round((endTime - startTime) / 86400000)
}

const rangeError = computed(() => {
  if (!dateRange.value || dateRange.value.length !== 2) {
    return '请选择起止日期'
  }
  const [start, end] = dateRange.value
  if (start > end) {
    return '开始日期不能晚于结束日期'
  }
  if (dayDiff(start, end) > 93) {
    return '导出时间跨度不能超过 93 天'
  }
  return ''
})

function canExport(item: ExportItem): boolean {
  return item.roles.some((role) => auth.roles.includes(role))
}

async function handleDownload(item: ExportItem): Promise<void> {
  if (!canExport(item)) {
    ElMessage.warning('当前角色无权导出该报表')
    return
  }
  if (!dateRange.value || rangeError.value) {
    ElMessage.warning(rangeError.value || '请选择日期范围')
    return
  }
  const [start, end] = dateRange.value
  downloading.value = item.type
  try {
    const result = await downloadExport(item.type, start, end)
    const blob = new Blob([result.blob], {
      type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
    })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `${item.filenamePrefix}_${start}_${end}.xlsx`
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    window.setTimeout(() => URL.revokeObjectURL(url), 1000)
    ElMessage.success(`${item.title} 导出成功`)
  } catch {
    // 请求层已提示（跨度超限/超过 50000 行/权限不足等）
  } finally {
    downloading.value = null
  }
}
</script>

<template>
  <div class="page-card">
    <div class="page-header">
      <div>
        <h2 class="page-title">Excel 导出</h2>
        <p class="page-subtitle">5 张标准报表：订单明细、分仓出库、门店月度对账、逾期应收账龄、佣金打款明细（时间跨度 ≤ 93 天）</p>
      </div>
    </div>

    <div class="range-bar">
      <span class="range-label">导出日期区间</span>
      <el-date-picker
        v-model="dateRange"
        type="daterange"
        value-format="YYYY-MM-DD"
        range-separator="至"
        start-placeholder="开始日期"
        end-placeholder="结束日期"
        :clearable="false"
      />
      <span v-if="rangeError" class="range-error">{{ rangeError }}</span>
      <span v-else class="muted">共 {{ dayDiff(dateRange![0], dateRange![1]) + 1 }} 天（≤ 93 天）</span>
    </div>

    <div class="export-grid">
      <div v-for="item in EXPORTS" :key="item.type" class="kpi-card export-card">
        <div>
          <div class="export-title">{{ item.title }}</div>
          <div class="export-desc">{{ item.desc }}</div>
        </div>
        <div class="export-foot">
          <span class="badge" :class="canExport(item) ? 'badge--done' : 'badge--void'">
            {{ canExport(item) ? '当前角色可导出' : '当前角色无权限' }}
          </span>
          <el-button
            type="primary"
            :disabled="!canExport(item) || Boolean(rangeError)"
            :loading="downloading === item.type"
            @click="handleDownload(item)"
          >
            下载 .xlsx
          </el-button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.range-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 16px;
}

.range-label {
  font-size: var(--fs-13);
  color: var(--text-3);
}

.range-error {
  color: var(--danger-500);
  font-size: var(--fs-13);
}

.export-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}

@media (max-width: 1100px) {
  .export-grid {
    grid-template-columns: 1fr;
  }
}

.export-card {
  min-height: 150px;
}

.export-title {
  font-size: var(--fs-16);
  font-weight: 600;
  color: var(--text-1);
  margin-bottom: 6px;
}

.export-desc {
  font-size: var(--fs-13);
  color: var(--text-3);
  line-height: 1.6;
}

.export-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 14px;
  gap: 10px;
}
</style>
