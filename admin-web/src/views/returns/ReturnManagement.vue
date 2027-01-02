<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import {
  approveReturn,
  getAdminReturn,
  listAdminReturns,
  listGiftDebts,
  offlineSettleReturn,
  receiveReturn,
  rejectReturn,
  retryReturnRefund,
  settleGiftDebt
} from '@/api/returns'
import type { GiftDebtVo, ReturnOrderVo } from '@/types/return'
import { useAuthStore } from '@/stores/auth'
import { ROLE } from '@/types/auth'
import { confirmAction } from '@/utils/confirm'
import { idText, isValidId, money, text, toPayloadId } from '@/utils/format'
import { RETURN_STATUS_OPTIONS } from '@/utils/status'
import StatusBadge from '@/components/StatusBadge.vue'
import SecureImage from '@/components/SecureImage.vue'

const auth = useAuthStore()
const activeTab = ref<'returns' | 'debts'>('returns')

const canApprove = computed(() => auth.hasRole([ROLE.SUPER_ADMIN, ROLE.ADMIN]))
const canWarehouse = computed(() => auth.hasRole([ROLE.SUPER_ADMIN, ROLE.WAREHOUSE]))
const canFinance = computed(() => auth.hasRole([ROLE.SUPER_ADMIN, ROLE.FINANCE]))
const canViewDebts = computed(() => auth.hasRole([ROLE.SUPER_ADMIN, ROLE.FINANCE]))

// ==================== 售后单 ====================
const loading = ref(false)
const returns = ref<ReturnOrderVo[]>([])
const filters = reactive({ status: '', orderId: '', storeId: '' })

const RETURN_TYPE_LABELS: Record<string, string> = { RETURN_GOODS: '整箱退货', DAMAGE_REFUND: '破损仅退款' }
const REFUND_TYPE_LABELS: Record<string, string> = {
  ORIGINAL: '原路退回',
  PREPAY: '退预存',
  MANUAL_REFUND: '线下退款',
  CREDIT_RELEASE: '授信释放'
}
const GIFT_REFUND_MODE_LABELS: Record<string, string> = {
  RETURN_GIFT: '退回赠品',
  DEDUCT_REFUND: '扣减退款'
}

function giftRefundModeLabel(mode: string | null): string {
  if (!mode) return '—'
  return GIFT_REFUND_MODE_LABELS[mode] ?? mode
}

async function fetchReturns(): Promise<void> {
  loading.value = true
  try {
    const query: { status?: string; orderId?: string | number; storeId?: string | number } = {}
    if (filters.status) query.status = filters.status
    if (filters.orderId.trim() && isValidId(filters.orderId)) query.orderId = toPayloadId(filters.orderId)
    if (filters.storeId.trim() && isValidId(filters.storeId)) query.storeId = toPayloadId(filters.storeId)
    returns.value = await listAdminReturns(query)
  } catch {
    // 请求层已提示
  } finally {
    loading.value = false
  }
}

function resetReturnFilters(): void {
  filters.status = ''
  filters.orderId = ''
  filters.storeId = ''
  void fetchReturns()
}

const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<ReturnOrderVo | null>(null)

async function openDetail(row: ReturnOrderVo): Promise<void> {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = row
  try {
    detail.value = await getAdminReturn(toPayloadId(row.id))
  } catch {
    // 保持列表行
  } finally {
    detailLoading.value = false
  }
}

async function refreshAfterAction(updated?: ReturnOrderVo): Promise<void> {
  await fetchReturns()
  if (updated && detailVisible.value) {
    detail.value = await getAdminReturn(toPayloadId(updated.id)).catch(() => updated)
  }
}

// 审核通过
const approveVisible = ref(false)
const approveRemark = ref('')
const approveTarget = ref<ReturnOrderVo | null>(null)
const submitting = ref(false)

function openApprove(row: ReturnOrderVo): void {
  approveTarget.value = row
  approveRemark.value = ''
  approveVisible.value = true
}

async function submitApprove(): Promise<void> {
  if (!approveTarget.value) return
  submitting.value = true
  try {
    const updated = await approveReturn(toPayloadId(approveTarget.value.id), approveRemark.value.trim() || undefined)
    ElMessage.success('售后审核通过（后端已重算金额；DAMAGE_REFUND 将自动发起退款）')
    approveVisible.value = false
    await refreshAfterAction(updated)
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

// 驳回
const rejectVisible = ref(false)
const rejectReason = ref('')
const rejectTarget = ref<ReturnOrderVo | null>(null)

function openReject(row: ReturnOrderVo): void {
  rejectTarget.value = row
  rejectReason.value = ''
  rejectVisible.value = true
}

async function submitReject(): Promise<void> {
  if (!rejectTarget.value) return
  if (!rejectReason.value.trim()) {
    ElMessage.warning('驳回原因必填')
    return
  }
  submitting.value = true
  try {
    const updated = await rejectReturn(toPayloadId(rejectTarget.value.id), rejectReason.value.trim())
    ElMessage.success('售后申请已驳回')
    rejectVisible.value = false
    await refreshAfterAction(updated)
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

// 仓库确认收货
const receiveVisible = ref(false)
const receiveTarget = ref<ReturnOrderVo | null>(null)
const receiveItems = ref<Array<{ returnItemId: string; itemLabel: string; disposeType: string }>>([])

function openReceive(row: ReturnOrderVo): void {
  receiveTarget.value = row
  receiveItems.value = row.items.map((item) => ({
    returnItemId: String(item.id),
    itemLabel: `${item.itemType === 'GIFT' ? '[赠品] ' : ''}SKU ${item.skuId} × ${item.qty} 箱`,
    disposeType: ''
  }))
  receiveVisible.value = true
}

async function submitReceive(): Promise<void> {
  if (!receiveTarget.value) return
  if (receiveItems.value.length === 0) {
    ElMessage.warning('该退货单没有可收货明细')
    return
  }
  if (receiveItems.value.some((item) => item.disposeType !== 'GOOD_STOCK' && item.disposeType !== 'SCRAP_STOCK')) {
    ElMessage.warning('每条退回商品必须显式选择 GOOD_STOCK（良品入库）或 SCRAP_STOCK（报损隔离）')
    return
  }
  submitting.value = true
  try {
    const updated = await receiveReturn(
      toPayloadId(receiveTarget.value.id),
      receiveItems.value.map((item) => ({ returnItemId: toPayloadId(item.returnItemId), disposeType: item.disposeType }))
    )
    ElMessage.success('仓库已确认收货并完成分流入库')
    receiveVisible.value = false
    await refreshAfterAction(updated)
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

// 对公已核销单财务结算
const settleVisible = ref(false)
const settleTarget = ref<ReturnOrderVo | null>(null)
const settleForm = reactive<{ refundType: 'PREPAY' | 'MANUAL_REFUND'; manualRefundVoucherNo: string; remark: string }>({
  refundType: 'PREPAY',
  manualRefundVoucherNo: '',
  remark: ''
})

function openSettle(row: ReturnOrderVo): void {
  settleTarget.value = row
  settleForm.refundType = 'PREPAY'
  settleForm.manualRefundVoucherNo = ''
  settleForm.remark = ''
  settleVisible.value = true
}

async function submitSettle(): Promise<void> {
  if (!settleTarget.value) return
  if (settleForm.refundType === 'MANUAL_REFUND' && !settleForm.manualRefundVoucherNo.trim()) {
    ElMessage.warning('线下退款（MANUAL_REFUND）必须填写凭证号')
    return
  }
  submitting.value = true
  try {
    const updated = await offlineSettleReturn(toPayloadId(settleTarget.value.id), {
      refundType: settleForm.refundType,
      manualRefundVoucherNo: settleForm.manualRefundVoucherNo.trim() || undefined,
      remark: settleForm.remark.trim() || undefined
    })
    ElMessage.success('财务线下结算完成')
    settleVisible.value = false
    await refreshAfterAction(updated)
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

async function handleRetryRefund(row: ReturnOrderVo): Promise<void> {
  if (!(await confirmAction(`确认对售后单 ${row.returnNo} 执行线上退款受控重试？将先查单旧尝试确认未退成功后派生新尝试，旧 FAILED 行保留。`, '重试线上退款'))) {
    return
  }
  try {
    const updated = await retryReturnRefund(toPayloadId(row.id))
    ElMessage.success('已执行退款重试/查单收敛')
    await refreshAfterAction(updated)
  } catch {
    // 请求层已提示
  }
}

function canShowRetry(row: ReturnOrderVo): boolean {
  return row.refundType === 'ORIGINAL'
    && (row.status === 'APPROVED' || row.status === 'GOODS_RECEIVED')
    && canFinance.value
}

function canShowOfflineSettle(row: ReturnOrderVo): boolean {
  if (!canFinance.value) return false
  if (row.refundType) return false
  const ready = (row.returnType === 'DAMAGE_REFUND' && row.status === 'APPROVED')
    || (row.returnType === 'RETURN_GOODS' && row.status === 'GOODS_RECEIVED')
  return ready && Boolean(row.actualRefundAmount) && !/^0+(\.0+)?$/.test(String(row.actualRefundAmount))
}

// ==================== 赠品欠款 ====================
const debtLoading = ref(false)
const debts = ref<GiftDebtVo[]>([])
const debtFilters = reactive({ status: '', orderId: '', storeId: '' })

async function fetchDebts(): Promise<void> {
  debtLoading.value = true
  try {
    const query: { status?: string; orderId?: string | number; storeId?: string | number } = {}
    if (debtFilters.status) query.status = debtFilters.status
    if (debtFilters.orderId.trim() && isValidId(debtFilters.orderId)) query.orderId = toPayloadId(debtFilters.orderId)
    if (debtFilters.storeId.trim() && isValidId(debtFilters.storeId)) query.storeId = toPayloadId(debtFilters.storeId)
    debts.value = await listGiftDebts(query)
  } catch {
    // 空数据
  } finally {
    debtLoading.value = false
  }
}

const debtVisible = ref(false)
const debtTarget = ref<GiftDebtVo | null>(null)
const debtForm = reactive<{ status: 'PAID' | 'OFFSET'; offsetRef: string; remark: string }>({
  status: 'PAID',
  offsetRef: '',
  remark: ''
})

function openSettleDebt(row: GiftDebtVo): void {
  debtTarget.value = row
  debtForm.status = 'PAID'
  debtForm.offsetRef = ''
  debtForm.remark = ''
  debtVisible.value = true
}

async function submitSettleDebt(): Promise<void> {
  if (!debtTarget.value) return
  submitting.value = true
  try {
    await settleGiftDebt(toPayloadId(debtTarget.value.id), {
      status: debtForm.status,
      offsetRef: debtForm.offsetRef.trim() || undefined,
      remark: debtForm.remark.trim() || undefined
    })
    ElMessage.success(debtForm.status === 'PAID' ? '赠品欠款已标记为已收' : '赠品欠款已标记为已冲抵')
    debtVisible.value = false
    await fetchDebts()
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

function handleTabChange(): void {
  if (activeTab.value === 'returns') {
    void fetchReturns()
  } else if (canViewDebts.value) {
    void fetchDebts()
  }
}

onMounted(() => {
  void fetchReturns()
  if (canViewDebts.value) {
    void fetchDebts()
  }
})
</script>

<template>
  <div class="page-card">
    <div class="page-header">
      <div>
        <h2 class="page-title">售后与赠品欠款</h2>
        <p class="page-subtitle">整箱退货 / 破损仅退款审核、仓库分流入库、财务线下结算与线上退款重试；赠品欠款标记已收/已冲抵</p>
      </div>
      <el-button :icon="Refresh" @click="handleTabChange">刷新当前列表</el-button>
    </div>

    <el-tabs v-model="activeTab" @tab-change="handleTabChange">
      <el-tab-pane label="售后单" name="returns">
        <div class="filter-bar">
          <div class="filter-item">
            <span class="filter-item__label">状态</span>
            <el-select v-model="filters.status" clearable placeholder="全部状态">
              <el-option v-for="s in RETURN_STATUS_OPTIONS" :key="s" :label="s" :value="s" />
            </el-select>
          </div>
          <div class="filter-item">
            <span class="filter-item__label">订单 ID</span>
            <el-input v-model="filters.orderId" clearable placeholder="订单 ID" @keyup.enter="fetchReturns" />
          </div>
          <div class="filter-item">
            <span class="filter-item__label">门店 ID</span>
            <el-input v-model="filters.storeId" clearable placeholder="门店 ID" @keyup.enter="fetchReturns" />
          </div>
          <div class="filter-item">
            <el-button type="primary" @click="fetchReturns">查询</el-button>
            <el-button @click="resetReturnFilters">重置</el-button>
          </div>
        </div>

        <el-table v-loading="loading" :data="returns" border stripe row-key="id" empty-text="暂无售后单">
          <el-table-column label="售后单号 / 创建时间" min-width="190">
            <template #default="{ row }">
              <div class="strong">{{ row.returnNo }}</div>
              <div class="muted">{{ text(row.createTime) }}</div>
            </template>
          </el-table-column>
          <el-table-column label="订单 / 门店" min-width="160">
            <template #default="{ row }">
              <div>订单 {{ idText(row.orderId) }}</div>
              <div class="muted">门店 {{ idText(row.storeId) }}</div>
            </template>
          </el-table-column>
          <el-table-column label="类型" width="120" align="center">
            <template #default="{ row }">
              <span class="badge" :class="row.returnType === 'RETURN_GOODS' ? 'badge--info' : 'badge--scrap'">
                {{ RETURN_TYPE_LABELS[row.returnType] ?? row.returnType }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="120" align="center" class-name="col-status">
            <template #default="{ row }"><StatusBadge :status="row.status" /></template>
          </el-table-column>
          <el-table-column label="主品应退" width="110" align="right" class-name="col-money">
            <template #default="{ row }">{{ money(row.goodsRefundAmount) }}</template>
          </el-table-column>
          <el-table-column label="赠品扣减" width="110" align="right" class-name="col-money">
            <template #default="{ row }">{{ money(row.giftDeductAmount) }}</template>
          </el-table-column>
          <el-table-column label="实退金额" width="110" align="right" class-name="col-money">
            <template #default="{ row }">{{ money(row.actualRefundAmount) }}</template>
          </el-table-column>
          <el-table-column label="赠品欠款" width="110" align="right" class-name="col-money">
            <template #default="{ row }">
              <span :class="row.giftDebtAmount && !/^0+(\.0+)?$/.test(String(row.giftDebtAmount)) ? 'amount-up' : ''">{{ money(row.giftDebtAmount) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="退款方式" width="110" align="center">
            <template #default="{ row }">{{ row.refundType ? REFUND_TYPE_LABELS[row.refundType] ?? row.refundType : '—' }}</template>
          </el-table-column>
          <el-table-column label="操作" width="260" fixed="right" class-name="col-op">
            <template #default="{ row }">
              <el-button text type="primary" @click="openDetail(row)">详情</el-button>
              <el-button v-if="row.status === 'PENDING' && canApprove" text type="success" @click="openApprove(row)">通过</el-button>
              <el-button v-if="row.status === 'PENDING' && canApprove" text type="danger" @click="openReject(row)">驳回</el-button>
              <el-button v-if="row.status === 'APPROVED' && row.returnType === 'RETURN_GOODS' && canWarehouse" text type="warning" @click="openReceive(row)">确认收货</el-button>
              <el-button v-if="canShowOfflineSettle(row)" text type="primary" @click="openSettle(row)">线下结算</el-button>
              <el-button v-if="canShowRetry(row)" text type="warning" @click="handleRetryRefund(row)">重试退款</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane v-if="canViewDebts" label="赠品欠款" name="debts">
        <div class="filter-bar">
          <div class="filter-item">
            <span class="filter-item__label">状态</span>
            <el-select v-model="debtFilters.status" clearable placeholder="全部">
              <el-option label="未结 UNPAID" value="UNPAID" />
              <el-option label="已冲抵 OFFSET" value="OFFSET" />
              <el-option label="已还清 PAID" value="PAID" />
            </el-select>
          </div>
          <div class="filter-item">
            <span class="filter-item__label">订单 ID</span>
            <el-input v-model="debtFilters.orderId" clearable @keyup.enter="fetchDebts" />
          </div>
          <div class="filter-item">
            <span class="filter-item__label">门店 ID</span>
            <el-input v-model="debtFilters.storeId" clearable @keyup.enter="fetchDebts" />
          </div>
          <div class="filter-item">
            <el-button type="primary" @click="fetchDebts">查询</el-button>
            <el-button
              @click="debtFilters.status = ''; debtFilters.orderId = ''; debtFilters.storeId = ''; fetchDebts()"
            >重置</el-button>
          </div>
        </div>
        <el-table v-loading="debtLoading" :data="debts" border stripe row-key="id" empty-text="暂无赠品欠款">
          <el-table-column prop="id" label="ID" width="140" />
          <el-table-column label="订单 / 售后单" min-width="170">
            <template #default="{ row }">
              <div>订单 {{ idText(row.orderId) }}</div>
              <div class="muted">{{ text(row.returnNo) }}</div>
            </template>
          </el-table-column>
          <el-table-column label="门店 / 赠品行" min-width="150">
            <template #default="{ row }">
              <div>门店 {{ idText(row.storeId) }}</div>
              <div class="muted">赠品行 {{ idText(row.giftLineId) }}</div>
            </template>
          </el-table-column>
          <el-table-column label="欠款金额" width="110" align="right" class-name="col-money">
            <template #default="{ row }"><span class="amount-up">{{ money(row.debtAmount) }}</span></template>
          </el-table-column>
          <el-table-column label="已冲抵/已还" width="110" align="right" class-name="col-money">
            <template #default="{ row }">{{ money(row.paidAmount) }}</template>
          </el-table-column>
          <el-table-column label="状态" width="100" align="center">
            <template #default="{ row }"><StatusBadge :status="row.status" :label="row.status === 'PAID' ? '已还清' : undefined" /></template>
          </el-table-column>
          <el-table-column label="冲抵引用 / 备注" min-width="180">
            <template #default="{ row }">
              <div>{{ text(row.offsetRef) }}</div>
              <div class="muted">{{ text(row.remark) }}</div>
            </template>
          </el-table-column>
          <el-table-column prop="createTime" label="创建时间" width="170" />
          <el-table-column label="操作" width="110" fixed="right" class-name="col-op">
            <template #default="{ row }">
              <el-button v-if="row.status === 'UNPAID' && canFinance" text type="primary" @click="openSettleDebt(row)">
                标记已收/冲抵
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>

    <!-- 详情抽屉 -->
    <el-drawer v-model="detailVisible" title="售后单详情" size="640px" class="drawer--md">
      <div v-loading="detailLoading">
        <template v-if="detail">
          <div class="section-card">
            <h4 class="section-card__title">基本信息</h4>
            <dl class="drawer-desc">
              <div><dt>售后单号</dt><dd>{{ detail.returnNo }}</dd></div>
              <div><dt>状态</dt><dd><StatusBadge :status="detail.status" /></dd></div>
              <div><dt>售后类型</dt><dd>{{ RETURN_TYPE_LABELS[detail.returnType] ?? detail.returnType }}</dd></div>
              <div><dt>是否整单全退</dt><dd>{{ detail.wholeOrder ? '是' : '否' }}</dd></div>
              <div><dt>订单 / 门店</dt><dd>{{ idText(detail.orderId) }} / {{ idText(detail.storeId) }}</dd></div>
              <div><dt>申请人</dt><dd>{{ idText(detail.userId) }}</dd></div>
              <div><dt>原因 / 描述</dt><dd>{{ text(detail.reason) }} / {{ text(detail.description) }}</dd></div>
              <div><dt>赠品处理方式</dt><dd>{{ giftRefundModeLabel(detail.giftRefundMode) }}</dd></div>
              <div><dt>主品应退 / 运费退</dt><dd class="num">{{ money(detail.goodsRefundAmount) }} / {{ money(detail.freightRefundAmount) }}</dd></div>
              <div><dt>赠品扣减</dt><dd class="num">{{ money(detail.giftDeductAmount) }}</dd></div>
              <div><dt>实退金额</dt><dd class="num">{{ money(detail.actualRefundAmount) }}</dd></div>
              <div><dt>赠品欠款</dt><dd class="num amount-up">{{ money(detail.giftDebtAmount) }}</dd></div>
              <div><dt>退款方式 / 关联退款 ID</dt><dd>{{ text(detail.refundType) }} / {{ idText(detail.refundId) }}</dd></div>
              <div><dt>线下退款凭证号</dt><dd>{{ text(detail.manualRefundVoucherNo) }}</dd></div>
              <div><dt>审核人 / 时间 / 备注</dt><dd>{{ idText(detail.auditBy) }} / {{ text(detail.auditTime) }} / {{ text(detail.auditRemark) }}</dd></div>
              <div><dt>收货人 / 时间</dt><dd>{{ idText(detail.receivedBy) }} / {{ text(detail.receivedTime) }}</dd></div>
              <div><dt>完成时间</dt><dd>{{ text(detail.completeTime) }}</dd></div>
              <div><dt>创建时间</dt><dd>{{ text(detail.createTime) }}</dd></div>
            </dl>
          </div>

          <div v-if="detail.evidenceImages && detail.evidenceImages.length > 0" class="section-card">
            <h4 class="section-card__title">凭证照片</h4>
            <div class="evidence-row">
              <SecureImage
                v-for="(url, idx) in detail.evidenceImages"
                :key="idx"
                :src="url"
                :alt="`售后凭证 ${idx}`"
                class="evidence-img"
              />
            </div>
          </div>

          <div class="section-card">
            <h4 class="section-card__title">退货明细</h4>
            <el-table :data="detail.items" border size="small">
              <el-table-column label="类型" width="70" align="center">
                <template #default="{ row }">
                  <span v-if="row.itemType === 'GIFT'" class="badge badge--gift badge--solid">赠</span>
                  <span v-else>主品</span>
                </template>
              </el-table-column>
              <el-table-column label="SKU" prop="skuId" min-width="110" />
              <el-table-column label="箱数" prop="qty" width="70" align="right" class-name="col-qty" />
              <el-table-column label="应退金额" width="100" align="right" class-name="col-money">
                <template #default="{ row }">{{ money(row.refundAmount) }}</template>
              </el-table-column>
              <el-table-column label="处置" width="110" align="center">
                <template #default="{ row }">{{ row.disposeType === 'GOOD_STOCK' ? '良品入库' : row.disposeType === 'SCRAP_STOCK' ? '报损隔离' : '—' }}</template>
              </el-table-column>
            </el-table>
          </div>

          <div v-if="detail.giftDebts && detail.giftDebts.length > 0" class="section-card">
            <h4 class="section-card__title">本单产生赠品欠款</h4>
            <el-table :data="detail.giftDebts" border size="small">
              <el-table-column prop="giftLineId" label="赠品行" min-width="120" />
              <el-table-column label="欠款金额" width="110" align="right" class-name="col-money">
                <template #default="{ row }"><span class="amount-up">{{ money(row.debtAmount) }}</span></template>
              </el-table-column>
              <el-table-column label="状态" width="100" align="center">
                <template #default="{ row }"><StatusBadge :status="row.status" :label="row.status === 'PAID' ? '已还清' : undefined" /></template>
              </el-table-column>
            </el-table>
          </div>
        </template>
      </div>
    </el-drawer>

    <!-- 审核通过 -->
    <el-dialog v-model="approveVisible" title="售后审核通过" width="480px" destroy-on-close>
      <el-alert title="后端将按订单快照重新计算应退金额与赠品累计差分；DAMAGE_REFUND 通过后自动发起线上退款。全程不信任前端金额。" type="info" :closable="false" show-icon class="dialog-alert" />
      <el-form label-width="90px">
        <el-form-item label="售后单号"><span>{{ approveTarget?.returnNo }}</span></el-form-item>
        <el-form-item label="审核备注"><el-input v-model="approveRemark" type="textarea" :rows="2" maxlength="255" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="approveVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitApprove">确认通过</el-button>
      </template>
    </el-dialog>

    <!-- 驳回 -->
    <el-dialog v-model="rejectVisible" title="售后审核驳回" width="480px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="售后单号"><span>{{ rejectTarget?.returnNo }}</span></el-form-item>
        <el-form-item label="驳回原因" required><el-input v-model="rejectReason" type="textarea" :rows="2" maxlength="255" show-word-limit /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rejectVisible = false">取消</el-button>
        <el-button type="danger" :loading="submitting" @click="submitReject">确认驳回</el-button>
      </template>
    </el-dialog>

    <!-- 仓库确认收货 -->
    <el-dialog v-model="receiveVisible" title="仓库确认收货（分流入库）" width="600px" destroy-on-close>
      <el-alert title="必须为每条退回商品（含退回赠品）选择 GOOD_STOCK（良品入库）或 SCRAP_STOCK（报损隔离）。" type="warning" :closable="false" show-icon class="dialog-alert" />
      <el-table :data="receiveItems" border>
        <el-table-column prop="itemLabel" label="退回商品" min-width="220" />
        <el-table-column label="处置方式" width="220">
          <template #default="{ row }">
            <el-radio-group v-model="row.disposeType">
              <el-radio value="GOOD_STOCK">良品入库</el-radio>
              <el-radio value="SCRAP_STOCK">报损隔离</el-radio>
            </el-radio-group>
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="receiveVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitReceive">确认收货</el-button>
      </template>
    </el-dialog>

    <!-- 线下结算 -->
    <el-dialog v-model="settleVisible" title="对公已核销单财务结算" width="520px" destroy-on-close>
      <el-form label-width="110px">
        <el-form-item label="售后退款方式">
          <el-radio-group v-model="settleForm.refundType">
            <el-radio value="PREPAY">退预存 PREPAY</el-radio>
            <el-radio value="MANUAL_REFUND">线下退款 MANUAL_REFUND</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="settleForm.refundType === 'MANUAL_REFUND'" label="线下退款凭证号" required>
          <el-input v-model="settleForm.manualRefundVoucherNo" maxlength="64" placeholder="银行打款凭证号 / 回单编号" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="settleForm.remark" type="textarea" :rows="2" maxlength="255" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="settleVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitSettle">确认结算</el-button>
      </template>
    </el-dialog>

    <!-- 赠品欠款标记 -->
    <el-dialog v-model="debtVisible" title="赠品欠款标记已收 / 已冲抵" width="500px" destroy-on-close>
      <el-form label-width="100px">
        <el-form-item label="欠款金额">
          <span class="num amount-strong">{{ money(debtTarget?.debtAmount) }}</span>
          <span class="muted" style="margin-left: 10px">订单 {{ idText(debtTarget?.orderId) }}</span>
        </el-form-item>
        <el-form-item label="处理结果">
          <el-radio-group v-model="debtForm.status">
            <el-radio value="PAID">已收（PAID）</el-radio>
            <el-radio value="OFFSET">已冲抵（OFFSET）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="冲抵引用">
          <el-input v-model="debtForm.offsetRef" maxlength="64" placeholder="可选，如关联单号/凭证" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="debtForm.remark" type="textarea" :rows="2" maxlength="255" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="debtVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitSettleDebt">确认</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.filter-bar {
  margin-bottom: 12px;
}

.filter-bar .filter-item {
  display: flex;
  align-items: center;
  gap: 8px;
}

.filter-bar .filter-item__label {
  font-size: var(--fs-13);
  color: var(--text-3);
  white-space: nowrap;
}

.strong {
  font-weight: 600;
}

.evidence-row {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}

.evidence-img {
  width: 120px;
  height: 90px;
  border-radius: var(--r-sm);
  border: 1px solid var(--border-subtle);
  background: var(--gray-50);
}

.img-error {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: var(--fs-12);
  color: var(--text-4);
}

.dialog-alert {
  margin-bottom: 12px;
}
</style>
