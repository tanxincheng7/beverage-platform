<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh, Search } from '@element-plus/icons-vue'
import { approveOfflinePayment, listOfflinePayments, rejectOfflinePayment } from '@/api/payments'
import type { PaymentRecordVo } from '@/types/payment'
import { idText, money, text, toPayloadId } from '@/utils/format'
import StatusBadge from '@/components/StatusBadge.vue'
import SecureImage from '@/components/SecureImage.vue'

const loading = ref(false)
const rows = ref<PaymentRecordVo[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const filters = reactive({
  offlineVerifyStatus: 'WAIT_VERIFY',
  orderNo: '',
  payNo: ''
})

const STATUS_OPTIONS = [
  { label: '待核销 WAIT_VERIFY', value: 'WAIT_VERIFY' },
  { label: '已核销 VERIFIED', value: 'VERIFIED' },
  { label: '已驳回 REJECTED', value: 'REJECTED' }
]

async function fetchList(): Promise<void> {
  loading.value = true
  try {
    const result = await listOfflinePayments({
      offlineVerifyStatus: filters.offlineVerifyStatus || undefined,
      orderNo: filters.orderNo.trim() || undefined,
      payNo: filters.payNo.trim() || undefined,
      page: page.value,
      size: size.value
    })
    rows.value = result.records
    total.value = result.total
  } catch {
    // 请求层已统一提示
  } finally {
    loading.value = false
  }
}

function handleSearch(): void {
  page.value = 1
  void fetchList()
}

function handleReset(): void {
  filters.offlineVerifyStatus = 'WAIT_VERIFY'
  filters.orderNo = ''
  filters.payNo = ''
  page.value = 1
  void fetchList()
}

function handlePageChange(next: number): void {
  page.value = next
  void fetchList()
}

function handleSizeChange(next: number): void {
  size.value = next
  page.value = 1
  void fetchList()
}

// ---------- 详情 ----------
const detailVisible = ref(false)
const detailRecord = ref<PaymentRecordVo | null>(null)

function openDetail(row: PaymentRecordVo): void {
  detailRecord.value = row
  detailVisible.value = true
}

// ---------- 核销通过 / 驳回 ----------
const submitting = ref(false)
const approveVisible = ref(false)
const rejectVisible = ref(false)
const actionTarget = ref<PaymentRecordVo | null>(null)
const remark = ref('')
const rejectReason = ref('')

function openApprove(row: PaymentRecordVo): void {
  actionTarget.value = row
  remark.value = ''
  approveVisible.value = true
}

function openReject(row: PaymentRecordVo): void {
  actionTarget.value = row
  rejectReason.value = ''
  rejectVisible.value = true
}

async function submitApprove(): Promise<void> {
  if (!actionTarget.value) return
  submitting.value = true
  try {
    await approveOfflinePayment(toPayloadId(actionTarget.value.id), remark.value.trim() || undefined)
    ElMessage.success('对公转账回单已核销通过')
    approveVisible.value = false
    await fetchList()
  } catch {
    // 请求层已提示（409 PAY_409_005 等）
  } finally {
    submitting.value = false
  }
}

async function submitReject(): Promise<void> {
  if (!actionTarget.value) return
  if (!rejectReason.value.trim()) {
    ElMessage.warning('驳回原因必填')
    return
  }
  submitting.value = true
  try {
    await rejectOfflinePayment(toPayloadId(actionTarget.value.id), rejectReason.value.trim())
    ElMessage.success('对公转账回单已驳回')
    rejectVisible.value = false
    await fetchList()
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  void fetchList()
})
</script>

<template>
  <div class="page-card">
    <div class="page-header">
      <div>
        <h2 class="page-title">对公转账回单核销</h2>
        <p class="page-subtitle">财务对门店线下对公转账回单执行通过 / 驳回（仅 SUPER_ADMIN / FINANCE）；回单图片经安全预览接口读取</p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="fetchList">刷新列表</el-button>
    </div>

    <div class="filter-bar">
      <div class="filter-item">
        <span class="filter-item__label">核销状态</span>
        <el-select v-model="filters.offlineVerifyStatus" placeholder="默认待核销" style="width: 180px" @change="handleSearch">
          <el-option v-for="opt in STATUS_OPTIONS" :key="opt.value" :label="opt.label" :value="opt.value" />
        </el-select>
      </div>
      <div class="filter-item">
        <span class="filter-item__label">订单号</span>
        <el-input v-model="filters.orderNo" clearable placeholder="订单号（模糊）" maxlength="32" style="width: 180px" @keyup.enter="handleSearch" />
      </div>
      <div class="filter-item">
        <span class="filter-item__label">支付单号</span>
        <el-input v-model="filters.payNo" clearable placeholder="paymentNo（模糊）" maxlength="32" style="width: 180px" @keyup.enter="handleSearch" />
      </div>
      <div class="filter-item">
        <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
        <el-button @click="handleReset">重置</el-button>
      </div>
    </div>

    <el-table v-loading="loading" :data="rows" border stripe row-key="id" empty-text="暂无符合条件的对公回单">
      <el-table-column label="支付单号 / ID" min-width="180">
        <template #default="{ row }">
          <div class="record-no">{{ row.paymentNo }}</div>
          <div class="muted">ID {{ idText(row.id) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="关联订单 / 门店" min-width="170">
        <template #default="{ row }">
          <div>{{ text(row.orderNo) }}</div>
          <div class="muted">订单 {{ idText(row.orderId) }} · 门店 {{ idText(row.storeId) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="金额" width="120" align="right" class-name="col-money">
        <template #default="{ row }"><span class="amount-strong">{{ money(row.amount) }}</span></template>
      </el-table-column>
      <el-table-column label="支付 / 核销状态" width="140" align="center">
        <template #default="{ row }">
          <div><StatusBadge :status="row.status" /></div>
          <div class="mt4"><StatusBadge :status="row.offlineVerifyStatus" /></div>
        </template>
      </el-table-column>
      <el-table-column label="付款户名 / 账号" min-width="170">
        <template #default="{ row }">
          <div>{{ text(row.payerAccountName) }}</div>
          <div class="muted num">{{ text(row.payerAccountNoMask) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="银行流水备注" min-width="150">
        <template #default="{ row }">{{ text(row.bankRemark) }}</template>
      </el-table-column>
      <el-table-column label="回单凭证" min-width="150">
        <template #default="{ row }">
          <div v-if="row.receiptUrls && row.receiptUrls.length > 0" class="thumb-row">
            <SecureImage
              v-for="(url, idx) in row.receiptUrls"
              :key="idx"
              :src="url"
              :alt="`回单 ${idx}`"
              class="receipt-thumb"
            />
          </div>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column prop="createTime" label="提交时间" width="170" />
      <el-table-column label="操作" width="170" fixed="right" class-name="col-op">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          <template v-if="row.offlineVerifyStatus === 'WAIT_VERIFY'">
            <el-button link type="success" @click="openApprove(row)">通过</el-button>
            <el-button link type="danger" @click="openReject(row)">驳回</el-button>
          </template>
        </template>
      </el-table-column>
    </el-table>

    <div class="pagination-bar">
      <el-pagination
        :current-page="page"
        :page-size="size"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        background
        @current-change="handlePageChange"
        @size-change="handleSizeChange"
      />
    </div>

    <!-- 详情抽屉 -->
    <el-drawer v-model="detailVisible" title="对公回单详情" size="640px" class="drawer--md">
      <template v-if="detailRecord">
        <div class="section-card">
          <h4 class="section-card__title">支付信息</h4>
          <dl class="drawer-desc">
            <div><dt>支付单号</dt><dd class="num">{{ detailRecord.paymentNo }}</dd></div>
            <div><dt>支付记录 ID</dt><dd class="num">{{ text(detailRecord.id) }}</dd></div>
            <div><dt>支付状态</dt><dd><StatusBadge :status="detailRecord.status" /></dd></div>
            <div><dt>对公核销状态</dt><dd><StatusBadge :status="detailRecord.offlineVerifyStatus" /></dd></div>
            <div><dt>关联订单</dt><dd>{{ text(detailRecord.orderNo) }}（ID {{ idText(detailRecord.orderId) }}）</dd></div>
            <div><dt>门店 ID</dt><dd>{{ text(detailRecord.storeId) }}</dd></div>
            <div><dt>金额</dt><dd class="num amount-strong">{{ money(detailRecord.amount) }}</dd></div>
            <div><dt>渠道 / 业务类型</dt><dd>{{ text(detailRecord.channel) }} / {{ text(detailRecord.bizType) }}</dd></div>
            <div><dt>付款户名</dt><dd>{{ text(detailRecord.payerAccountName) }}</dd></div>
            <div><dt>付款账号（脱敏）</dt><dd class="num">{{ text(detailRecord.payerAccountNoMask) }}</dd></div>
            <div><dt>线下支付时间</dt><dd>{{ text(detailRecord.paidOfflineTime) }}</dd></div>
            <div><dt>银行流水备注</dt><dd>{{ text(detailRecord.bankRemark) }}</dd></div>
            <div><dt>核销人</dt><dd>{{ idText(detailRecord.verifyBy) }}</dd></div>
            <div><dt>核销时间</dt><dd>{{ text(detailRecord.verifyTime) }}</dd></div>
            <div><dt>核销备注 / 驳回原因</dt><dd>{{ text(detailRecord.verifyRemark) }}</dd></div>
            <div><dt>已退金额</dt><dd class="num">{{ money(detailRecord.refundedAmount) }}</dd></div>
            <div><dt>交易号</dt><dd>{{ text(detailRecord.transactionId) }}</dd></div>
            <div><dt>商户单号</dt><dd>{{ text(detailRecord.outTradeNo) }}</dd></div>
            <div><dt>提交时间</dt><dd>{{ text(detailRecord.createTime) }}</dd></div>
            <div><dt>更新时间</dt><dd>{{ text(detailRecord.updateTime) }}</dd></div>
          </dl>
        </div>
        <div
          v-if="detailRecord.receiptUrls && detailRecord.receiptUrls.length > 0"
          class="section-card"
        >
          <h4 class="section-card__title">回单凭证（安全预览，点击放大）</h4>
          <div class="receipt-gallery">
            <SecureImage
              v-for="(url, idx) in detailRecord.receiptUrls"
              :key="idx"
              :src="url"
              :alt="`回单 ${idx}`"
              class="receipt-large"
            />
          </div>
        </div>
      </template>
    </el-drawer>

    <!-- 核销通过 -->
    <el-dialog v-model="approveVisible" title="对公回单核销通过" width="480px" destroy-on-close>
      <el-alert title="核销通过后支付单置 VERIFIED/SUCCESS，订单进入待配货；重复审核幂等返回。" type="info" :closable="false" show-icon class="dialog-alert" />
      <el-form label-width="90px">
        <el-form-item label="支付单号">
          <span>{{ actionTarget?.paymentNo }}（{{ money(actionTarget?.amount) }}）</span>
        </el-form-item>
        <el-form-item label="核销备注">
          <el-input v-model="remark" type="textarea" :rows="3" maxlength="255" show-word-limit placeholder="可选" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="approveVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitApprove">确认核销</el-button>
      </template>
    </el-dialog>

    <!-- 驳回 -->
    <el-dialog v-model="rejectVisible" title="驳回对公回单" width="480px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="支付单号">
          <span>{{ actionTarget?.paymentNo }}（{{ money(actionTarget?.amount) }}）</span>
        </el-form-item>
        <el-form-item label="驳回原因" required>
          <el-input v-model="rejectReason" type="textarea" :rows="3" maxlength="255" show-word-limit placeholder="驳回原因必填" />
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
.filter-item {
  display: flex;
  align-items: center;
  gap: 6px;
}

.filter-item__label {
  font-size: var(--fs-13);
  color: var(--text-3);
  white-space: nowrap;
}

.record-no {
  font-family: var(--font-num);
  font-weight: 600;
}

.mt4 {
  margin-top: 4px;
}

.thumb-row {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}

.receipt-thumb {
  width: 64px;
  height: 44px;
  border-radius: var(--r-xs);
  border: 1px solid var(--border-subtle);
  background: var(--gray-50);
}

.drawer-desc {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px 24px;
  margin: 0;
}

.drawer-desc dt {
  font-size: var(--fs-12);
  color: var(--text-4);
  margin-bottom: 2px;
}

.drawer-desc dd {
  margin: 0;
  font-size: var(--fs-14);
  color: var(--text-1);
}

.receipt-gallery {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(180px, 1fr));
  gap: 12px;
}

.receipt-large {
  width: 100%;
  height: 140px;
  border-radius: var(--r-sm);
  border: 1px solid var(--border-subtle);
  background: var(--gray-50);
}

.dialog-alert {
  margin-bottom: 12px;
}
</style>
