<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import {
  adjustCreditLimit,
  approveCreditRepayment,
  freezeCreditAccount,
  getCreditBill,
  listCreditAccounts,
  listCreditBills,
  listCreditRepayments,
  openCreditAccount,
  rejectCreditRepayment,
  unfreezeCreditAccount
} from '@/api/credit'
import type { CreditAccountVo, CreditBillDetailVo, CreditBillVo, CreditRepaymentVo } from '@/types/credit'
import { idText, isValidId, isValidMoney, money, text, toPayloadId } from '@/utils/format'
import StatusBadge from '@/components/StatusBadge.vue'

const activeTab = ref<'accounts' | 'bills' | 'repayments' | 'ledger'>('accounts')

// ==================== 授信账户 ====================
const accountLoading = ref(false)
const accounts = ref<CreditAccountVo[]>([])
const accountStatus = ref('')

async function fetchAccounts(): Promise<void> {
  accountLoading.value = true
  try {
    accounts.value = await listCreditAccounts(accountStatus.value || undefined)
  } catch {
    // 请求层已提示
  } finally {
    accountLoading.value = false
  }
}

const openVisible = ref(false)
const openForm = reactive({ storeId: '', totalCredit: '', remark: '' })

function showOpen(): void {
  openForm.storeId = ''
  openForm.totalCredit = ''
  openForm.remark = ''
  openVisible.value = true
}

async function submitOpen(): Promise<void> {
  if (!isValidId(openForm.storeId)) {
    ElMessage.warning('门店 ID 必须为纯数字')
    return
  }
  if (!isValidMoney(openForm.totalCredit, true)) {
    ElMessage.warning('授信总额度须为非负且最多两位小数的字符串金额')
    return
  }
  submitting.value = true
  try {
    await openCreditAccount({
      storeId: toPayloadId(openForm.storeId),
      totalCredit: openForm.totalCredit.trim(),
      remark: openForm.remark.trim() || undefined
    })
    ElMessage.success('授信账户已开立')
    openVisible.value = false
    await fetchAccounts()
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

const adjustVisible = ref(false)
const adjustForm = reactive({ storeId: '', totalCredit: '', requestNo: '', remark: '' })

function showAdjust(row: CreditAccountVo): void {
  adjustForm.storeId = String(row.storeId)
  adjustForm.totalCredit = row.totalCredit
  adjustForm.requestNo = ''
  adjustForm.remark = ''
  adjustVisible.value = true
}

async function submitAdjust(): Promise<void> {
  if (!isValidMoney(adjustForm.totalCredit, true)) {
    ElMessage.warning('调整后总额度须为非负且最多两位小数的字符串金额')
    return
  }
  if (!/^[A-Za-z0-9_-]{1,64}$/.test(adjustForm.requestNo.trim())) {
    ElMessage.warning('调额请求号 requestNo 必填，仅允许字母数字下划线连字符')
    return
  }
  submitting.value = true
  try {
    await adjustCreditLimit(toPayloadId(adjustForm.storeId), {
      totalCredit: adjustForm.totalCredit.trim(),
      requestNo: adjustForm.requestNo.trim(),
      remark: adjustForm.remark.trim() || undefined
    })
    ElMessage.success('授信额度已调整')
    adjustVisible.value = false
    await fetchAccounts()
  } catch {
    // 请求层已提示（409 CREDIT_409_003 等）
  } finally {
    submitting.value = false
  }
}

const reasonVisible = ref(false)
const reasonMode = ref<'freeze' | 'unfreeze'>('freeze')
const reasonForm = reactive({ storeId: '', reason: '' })

function showReason(row: CreditAccountVo, mode: 'freeze' | 'unfreeze'): void {
  reasonMode.value = mode
  reasonForm.storeId = String(row.storeId)
  reasonForm.reason = ''
  reasonVisible.value = true
}

async function submitReason(): Promise<void> {
  submitting.value = true
  try {
    if (reasonMode.value === 'freeze') {
      await freezeCreditAccount(toPayloadId(reasonForm.storeId), reasonForm.reason.trim() || undefined)
      ElMessage.success('账户已人工冻结')
    } else {
      await unfreezeCreditAccount(toPayloadId(reasonForm.storeId), reasonForm.reason.trim() || undefined)
      ElMessage.success('账户已人工解冻')
    }
    reasonVisible.value = false
    await fetchAccounts()
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

// ==================== 月结账单 ====================
const billLoading = ref(false)
const bills = ref<CreditBillVo[]>([])
const billFilters = reactive({ storeId: '', status: '' })

async function fetchBills(): Promise<void> {
  billLoading.value = true
  try {
    const query: { storeId?: string | number; status?: string } = {}
    if (billFilters.storeId.trim() && isValidId(billFilters.storeId)) {
      query.storeId = toPayloadId(billFilters.storeId)
    }
    if (billFilters.status) query.status = billFilters.status
    bills.value = await listCreditBills(query)
  } catch {
    // 请求层已提示
  } finally {
    billLoading.value = false
  }
}

const billDrawerVisible = ref(false)
const billLoadingDetail = ref(false)
const billDetail = ref<CreditBillDetailVo | null>(null)

async function openBillDetail(row: CreditBillVo): Promise<void> {
  billDrawerVisible.value = true
  billLoadingDetail.value = true
  billDetail.value = { bill: row, orders: [] }
  try {
    billDetail.value = await getCreditBill(toPayloadId(row.id))
  } catch {
    // 保持行数据
  } finally {
    billLoadingDetail.value = false
  }
}

// ==================== 线下还款核销 ====================
const repayLoading = ref(false)
const repayments = ref<CreditRepaymentVo[]>([])
const repayFilters = reactive({ storeId: '', status: '', channel: '' })

async function fetchRepayments(): Promise<void> {
  repayLoading.value = true
  try {
    const query: { storeId?: string | number; status?: string; channel?: string } = {}
    if (repayFilters.storeId.trim() && isValidId(repayFilters.storeId)) {
      query.storeId = toPayloadId(repayFilters.storeId)
    }
    if (repayFilters.status) query.status = repayFilters.status
    if (repayFilters.channel) query.channel = repayFilters.channel
    repayments.value = await listCreditRepayments(query)
  } catch {
    // 请求层已提示
  } finally {
    repayLoading.value = false
  }
}

// 审批通过
const approveVisible = ref(false)
const approveTarget = ref<CreditRepaymentVo | null>(null)
const approveForm = reactive<{
  remark: string
  useAllocations: boolean
  allocations: Array<{ billId: string; amount: string }>
}>({ remark: '', useAllocations: false, allocations: [{ billId: '', amount: '' }] })

function showApprove(row: CreditRepaymentVo): void {
  approveTarget.value = row
  approveForm.remark = ''
  approveForm.useAllocations = false
  approveForm.allocations = [{ billId: '', amount: '' }]
  approveVisible.value = true
}

function addAllocation(): void {
  approveForm.allocations.push({ billId: '', amount: '' })
}

function removeAllocation(index: number): void {
  approveForm.allocations.splice(index, 1)
}

async function submitApprove(): Promise<void> {
  if (!approveTarget.value) return
  const payload: { remark?: string; allocations?: Array<{ billId: string | number; amount: string }> } = {
    remark: approveForm.remark.trim() || undefined
  }
  if (approveForm.useAllocations) {
    if (approveForm.allocations.length === 0) {
      ElMessage.warning('请至少填写一条指定冲抵计划')
      return
    }
    const plan: Array<{ billId: string | number; amount: string }> = []
    for (const row of approveForm.allocations) {
      if (!isValidId(row.billId)) {
        ElMessage.warning('冲抵账单 ID 必须为纯数字')
        return
      }
      if (!isValidMoney(row.amount, false)) {
        ElMessage.warning('冲抵金额须为大于 0 且最多两位小数的字符串金额')
        return
      }
      plan.push({ billId: toPayloadId(row.billId), amount: row.amount.trim() })
    }
    payload.allocations = plan
  }
  submitting.value = true
  try {
    await approveCreditRepayment(toPayloadId(approveTarget.value.id), payload)
    ElMessage.success('还款回单已核销')
    approveVisible.value = false
    await fetchRepayments()
  } catch {
    // 请求层已提示（冲抵计划非法/超额）
  } finally {
    submitting.value = false
  }
}

// 驳回
const rejectVisible = ref(false)
const rejectTarget = ref<CreditRepaymentVo | null>(null)
const rejectReason = ref('')

function showReject(row: CreditRepaymentVo): void {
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
    await rejectCreditRepayment(toPayloadId(rejectTarget.value.id), rejectReason.value.trim())
    ElMessage.success('还款回单已驳回')
    rejectVisible.value = false
    await fetchRepayments()
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

const submitting = ref(false)

function handleTabChange(): void {
  if (activeTab.value === 'accounts') void fetchAccounts()
  else if (activeTab.value === 'bills') void fetchBills()
  else if (activeTab.value === 'repayments') void fetchRepayments()
}

onMounted(() => {
  void fetchAccounts()
})

async function refreshCurrent(): Promise<void> {
  handleTabChange()
}
</script>

<template>
  <div class="page-card">
    <div class="page-header">
      <div>
        <h2 class="page-title">月结赊销与预存款</h2>
        <p class="page-subtitle">授信账户开户/调额/冻结/解冻、月结账单与关联订单、线下还款核销（支持指定冲抵顺序）</p>
      </div>
      <el-button :icon="Refresh" @click="refreshCurrent">刷新当前列表</el-button>
    </div>

    <el-tabs v-model="activeTab" @tab-change="handleTabChange">
      <el-tab-pane label="授信账户" name="accounts">
        <div class="filter-bar">
          <div class="filter-item">
            <span class="filter-item__label">账户状态</span>
            <el-select v-model="accountStatus" clearable placeholder="全部" @change="fetchAccounts">
              <el-option label="正常 NORMAL" value="NORMAL" />
              <el-option label="人工冻结 FROZEN" value="FROZEN" />
              <el-option label="逾期锁定 OVERDUE_LOCKED" value="OVERDUE_LOCKED" />
            </el-select>
          </div>
          <div class="filter-item">
            <el-button type="primary" @click="fetchAccounts">查询</el-button>
            <el-button @click="accountStatus = ''; fetchAccounts()">重置</el-button>
            <el-button type="primary" plain @click="showOpen">开立授信账户</el-button>
          </div>
        </div>
        <el-table v-loading="accountLoading" :data="accounts" border stripe row-key="id" empty-text="暂无授信账户">
          <el-table-column label="账户 / 门店" min-width="190">
            <template #default="{ row }">
              <div class="strong">{{ row.accountNo }}</div>
              <div class="muted">门店 {{ idText(row.storeId) }}</div>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="130" align="center" class-name="col-status">
            <template #default="{ row }"><StatusBadge :status="row.status" /></template>
          </el-table-column>
          <el-table-column label="总额度" width="120" align="right" class-name="col-money">
            <template #default="{ row }">{{ money(row.totalCredit) }}</template>
          </el-table-column>
          <el-table-column label="已用" width="110" align="right" class-name="col-money">
            <template #default="{ row }">{{ money(row.usedAmount) }}</template>
          </el-table-column>
          <el-table-column label="冻结" width="110" align="right" class-name="col-money">
            <template #default="{ row }">{{ money(row.frozenAmount) }}</template>
          </el-table-column>
          <el-table-column label="可用额度" width="120" align="right" class-name="col-money">
            <template #default="{ row }"><span class="amount-strong">{{ money(row.availableAmount) }}</span></template>
          </el-table-column>
          <el-table-column label="人工冻结" width="90" align="center">
            <template #default="{ row }">{{ row.manualFrozen ? '是' : '否' }}</template>
          </el-table-column>
          <el-table-column prop="lastOverdueCheck" label="最近逾期检查" width="170" />
          <el-table-column label="操作" width="200" fixed="right" class-name="col-op">
            <template #default="{ row }">
              <el-button text type="primary" @click="showAdjust(row)">调额</el-button>
              <el-button v-if="!row.manualFrozen" text type="warning" @click="showReason(row, 'freeze')">冻结</el-button>
              <el-button v-else text type="success" @click="showReason(row, 'unfreeze')">解冻</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="月结账单" name="bills">
        <div class="filter-bar">
          <div class="filter-item">
            <span class="filter-item__label">门店 ID</span>
            <el-input v-model="billFilters.storeId" clearable placeholder="门店 ID" @keyup.enter="fetchBills" />
          </div>
          <div class="filter-item">
            <span class="filter-item__label">账单状态</span>
            <el-select v-model="billFilters.status" clearable placeholder="全部">
              <el-option label="待还款 WAIT_REPAYMENT" value="WAIT_REPAYMENT" />
              <el-option label="部分还款 PART_PAID" value="PART_PAID" />
              <el-option label="已结清 SETTLED" value="SETTLED" />
            </el-select>
          </div>
          <div class="filter-item">
            <el-button type="primary" @click="fetchBills">查询</el-button>
            <el-button @click="billFilters.storeId = ''; billFilters.status = ''; fetchBills()">重置</el-button>
          </div>
        </div>
        <el-table v-loading="billLoading" :data="bills" border stripe row-key="id" empty-text="暂无月结账单">
          <el-table-column prop="billNo" label="账单号" min-width="170" />
          <el-table-column label="门店" width="100">
            <template #default="{ row }">{{ idText(row.storeId) }}</template>
          </el-table-column>
          <el-table-column prop="billMonth" label="账期" width="100" align="center" />
          <el-table-column prop="dueDate" label="到期日" width="120" align="center" />
          <el-table-column label="账单总额" width="120" align="right" class-name="col-money">
            <template #default="{ row }">{{ money(row.totalAmount) }}</template>
          </el-table-column>
          <el-table-column label="已还" width="110" align="right" class-name="col-money">
            <template #default="{ row }">{{ money(row.paidAmount) }}</template>
          </el-table-column>
          <el-table-column label="未还" width="110" align="right" class-name="col-money">
            <template #default="{ row }">
              <span :class="row.overdueFlag ? 'amount-up' : ''">{{ money(row.unpaidAmount) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="120" align="center" class-name="col-status">
            <template #default="{ row }">
              <StatusBadge :status="row.status" />
              <span v-if="row.overdueFlag" class="badge badge--overdue badge--solid overdue-tag">逾期</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="90" fixed="right" class-name="col-op">
            <template #default="{ row }">
              <el-button text type="primary" @click="openBillDetail(row)">详情</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="线下还款核销" name="repayments">
        <div class="filter-bar">
          <div class="filter-item">
            <span class="filter-item__label">门店 ID</span>
            <el-input v-model="repayFilters.storeId" clearable placeholder="门店 ID" @keyup.enter="fetchRepayments" />
          </div>
          <div class="filter-item">
            <span class="filter-item__label">状态</span>
            <el-select v-model="repayFilters.status" clearable placeholder="全部">
              <el-option label="待处理 PENDING" value="PENDING" />
              <el-option label="成功 SUCCESS" value="SUCCESS" />
              <el-option label="失败 FAILED" value="FAILED" />
            </el-select>
          </div>
          <div class="filter-item">
            <span class="filter-item__label">渠道</span>
            <el-select v-model="repayFilters.channel" clearable placeholder="全部">
              <el-option label="线下对公 OFFLINE_TRANSFER" value="OFFLINE_TRANSFER" />
              <el-option label="微信 JSAPI" value="WECHAT_JSAPI" />
              <el-option label="微信 APP" value="WECHAT_APP" />
              <el-option label="支付宝 APP" value="ALIPAY_APP" />
            </el-select>
          </div>
          <div class="filter-item">
            <el-button type="primary" @click="fetchRepayments">查询</el-button>
            <el-button @click="repayFilters.storeId = ''; repayFilters.status = ''; repayFilters.channel = ''; fetchRepayments()">重置</el-button>
          </div>
        </div>
        <el-table v-loading="repayLoading" :data="repayments" border stripe row-key="id" empty-text="暂无还款单">
          <el-table-column label="还款单号 / 请求号" min-width="190">
            <template #default="{ row }">
              <div class="strong">{{ row.repaymentNo }}</div>
              <div class="muted">{{ text(row.requestNo) }}</div>
            </template>
          </el-table-column>
          <el-table-column label="门店" width="90">
            <template #default="{ row }">{{ idText(row.storeId) }}</template>
          </el-table-column>
          <el-table-column label="还款金额" width="120" align="right" class-name="col-money">
            <template #default="{ row }"><span class="amount-strong">{{ money(row.amount) }}</span></template>
          </el-table-column>
          <el-table-column prop="channel" label="渠道" width="150" />
          <el-table-column label="状态" width="110" align="center">
            <template #default="{ row }"><StatusBadge :status="row.status" /></template>
          </el-table-column>
          <el-table-column label="已冲抵 / 溢缴" width="130" align="right" class-name="col-money">
            <template #default="{ row }">{{ money(row.allocatedAmount) }} / {{ money(row.surplusAmount) }}</template>
          </el-table-column>
          <el-table-column label="回单" min-width="130">
            <template #default="{ row }">
              <el-image
                v-if="row.receiptUrls && row.receiptUrls.length > 0"
                :src="row.receiptUrls[0]"
                :preview-src-list="row.receiptUrls"
                fit="cover"
                class="receipt-thumb"
                preview-teleported
              >
                <template #error><span class="muted">回单加载失败</span></template>
              </el-image>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
          <el-table-column prop="createTime" label="提交时间" width="170" />
          <el-table-column label="操作" width="170" fixed="right" class-name="col-op">
            <template #default="{ row }">
              <template v-if="row.status === 'PENDING' && row.channel === 'OFFLINE_TRANSFER'">
                <el-button text type="success" @click="showApprove(row)">通过</el-button>
                <el-button text type="danger" @click="showReject(row)">驳回</el-button>
              </template>
              <span v-else class="muted">{{ row.rejectReason ? '驳回：' + row.rejectReason : '—' }}</span>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="授信 / 预存款流水" name="ledger">
        <el-alert
          type="info"
          :closable="false"
          show-icon
          title="流水查询接口当前仅由门店端提供（GET /api/v1/store/credit/ledger 与 /prepay/ledger，需门店成员上下文）；后台管理端暂无全量授信/预存款流水查询接口，本页不做伪造数据展示，待后端补充后台流水接口后接入。"
        />
      </el-tab-pane>
    </el-tabs>

    <!-- 开户 -->
    <el-dialog v-model="openVisible" title="开立授信账户" width="500px" destroy-on-close>
      <el-form label-width="100px">
        <el-form-item label="门店 ID" required>
          <el-input v-model="openForm.storeId" maxlength="32" placeholder="纯数字门店 ID" />
        </el-form-item>
        <el-form-item label="授信总额度" required>
          <el-input v-model="openForm.totalCredit" maxlength="20" placeholder="字符串金额，如 20000.00" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="openForm.remark" maxlength="255" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="openVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitOpen">开立</el-button>
      </template>
    </el-dialog>

    <!-- 调额 -->
    <el-dialog v-model="adjustVisible" title="调整授信总额度" width="520px" destroy-on-close>
      <el-form label-width="110px">
        <el-form-item label="门店 ID"><span>{{ adjustForm.storeId }}</span></el-form-item>
        <el-form-item label="调整后总额度" required>
          <el-input v-model="adjustForm.totalCredit" maxlength="20" placeholder="字符串金额" />
          <div class="field-hint">调整后可用额度不得为负；requestNo 作为账本幂等键。</div>
        </el-form-item>
        <el-form-item label="请求号" required>
          <el-input v-model="adjustForm.requestNo" maxlength="64" placeholder="仅字母数字下划线连字符，如 ADJ-20260101-01" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="adjustForm.remark" maxlength="255" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="adjustVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitAdjust">确认调额</el-button>
      </template>
    </el-dialog>

    <!-- 冻结/解冻 -->
    <el-dialog v-model="reasonVisible" :title="reasonMode === 'freeze' ? '人工冻结授信账户' : '人工解冻授信账户'" width="480px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="门店 ID"><span>{{ reasonForm.storeId }}</span></el-form-item>
        <el-form-item label="原因">
          <el-input v-model="reasonForm.reason" type="textarea" :rows="2" maxlength="255" placeholder="审计说明（可选）" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="reasonVisible = false">取消</el-button>
        <el-button :type="reasonMode === 'freeze' ? 'warning' : 'primary'" :loading="submitting" @click="submitReason">确认</el-button>
      </template>
    </el-dialog>

    <!-- 账单详情 -->
    <el-drawer v-model="billDrawerVisible" title="月结账单详情" size="880px" class="drawer--lg">
      <div v-loading="billLoadingDetail">
        <template v-if="billDetail">
          <div class="section-card">
            <h4 class="section-card__title">账单信息</h4>
            <dl class="drawer-desc">
              <div><dt>账单号</dt><dd>{{ billDetail.bill.billNo }}</dd></div>
              <div><dt>状态</dt><dd><StatusBadge :status="billDetail.bill.status" /> <span v-if="billDetail.bill.overdueFlag" class="badge badge--overdue badge--solid overdue-tag">逾期</span></dd></div>
              <div><dt>门店 / 账户</dt><dd>{{ idText(billDetail.bill.storeId) }} / {{ idText(billDetail.bill.accountId) }}</dd></div>
              <div><dt>账期 / 到期日</dt><dd>{{ billDetail.bill.billMonth }} / {{ billDetail.bill.dueDate }}</dd></div>
              <div><dt>账单总额</dt><dd class="num">{{ money(billDetail.bill.totalAmount) }}</dd></div>
              <div><dt>已还 / 未还</dt><dd class="num">{{ money(billDetail.bill.paidAmount) }} / {{ money(billDetail.bill.unpaidAmount) }}</dd></div>
              <div><dt>结清时间</dt><dd>{{ text(billDetail.bill.settledTime) }}</dd></div>
              <div><dt>创建时间</dt><dd>{{ text(billDetail.bill.createTime) }}</dd></div>
            </dl>
          </div>
          <div class="section-card">
            <h4 class="section-card__title">关联订单</h4>
            <el-table :data="billDetail.orders" border stripe empty-text="暂无关联订单">
              <el-table-column prop="orderNo" label="订单号" min-width="170" />
              <el-table-column label="订单 ID" width="140">
                <template #default="{ row }">{{ idText(row.orderId) }}</template>
              </el-table-column>
              <el-table-column label="金额" width="110" align="right" class-name="col-money">
                <template #default="{ row }">{{ money(row.amount) }}</template>
              </el-table-column>
              <el-table-column label="核销标记" width="110" align="center">
                <template #default="{ row }">
                  <span class="badge" :class="row.paidOff ? 'badge--done' : 'badge--wait'">{{ row.paidOff ? '已核销' : '未核销' }}</span>
                </template>
              </el-table-column>
            </el-table>
          </div>
        </template>
      </div>
    </el-drawer>

    <!-- 还款通过 -->
    <el-dialog v-model="approveVisible" title="线下对公还款回单核销" width="640px" destroy-on-close>
      <el-form label-width="110px">
        <el-form-item label="还款单">
          <span>{{ approveTarget?.repaymentNo }}（{{ money(approveTarget?.amount) }}）</span>
        </el-form-item>
        <el-form-item label="核销备注">
          <el-input v-model="approveForm.remark" maxlength="255" />
        </el-form-item>
        <el-form-item label="冲抵顺序">
          <el-switch v-model="approveForm.useAllocations" active-text="指定账单与金额顺序" inactive-text="最早到期优先自动冲抵" />
        </el-form-item>
        <template v-if="approveForm.useAllocations">
          <div v-for="(row, index) in approveForm.allocations" :key="index" class="alloc-row">
            <el-input v-model="row.billId" placeholder="账单 ID（纯数字）" maxlength="32" />
            <el-input v-model="row.amount" placeholder="冲抵金额，如 100.00" maxlength="20" />
            <el-button text type="danger" :disabled="approveForm.allocations.length <= 1" @click="removeAllocation(index)">删除</el-button>
          </div>
          <el-button text type="primary" @click="addAllocation">添加冲抵项</el-button>
          <div class="field-hint">冲抵计划按填写顺序执行，合计不得超过还款金额，金额须大于 0 且最多两位小数。</div>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="approveVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitApprove">确认核销</el-button>
      </template>
    </el-dialog>

    <!-- 还款驳回 -->
    <el-dialog v-model="rejectVisible" title="驳回线下还款回单" width="480px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="还款单"><span>{{ rejectTarget?.repaymentNo }}</span></el-form-item>
        <el-form-item label="驳回原因" required>
          <el-input v-model="rejectReason" type="textarea" :rows="2" maxlength="255" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rejectVisible = false">取消</el-button>
        <el-button type="danger" :loading="submitting" @click="submitReject">确认驳回</el-button>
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

.overdue-tag {
  margin-left: 4px;
}

.receipt-thumb {
  width: 72px;
  height: 44px;
  border-radius: var(--r-xs);
  border: 1px solid var(--border-subtle);
}

.alloc-row {
  display: grid;
  grid-template-columns: 1.2fr 1fr auto;
  gap: 8px;
  margin-bottom: 8px;
  margin-left: 110px;
}
</style>
