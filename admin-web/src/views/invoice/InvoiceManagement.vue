<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import {
  getAdminInvoice,
  issueInvoice,
  listAdminInvoices,
  processInvoice,
  redFlushInvoice,
  rejectInvoice
} from '@/api/invoice'
import type { InvoiceRequestVo } from '@/types/invoice'
import { confirmAction } from '@/utils/confirm'
import { idText, isValidId, money, text, toPayloadId } from '@/utils/format'
import StatusBadge from '@/components/StatusBadge.vue'
import SecureFileLink from '@/components/SecureFileLink.vue'

const loading = ref(false)
const rows = ref<InvoiceRequestVo[]>([])
const filters = reactive({ status: '', storeId: '' })
const submitting = ref(false)

async function fetchList(): Promise<void> {
  loading.value = true
  try {
    const query: { status?: string; storeId?: string | number } = {}
    if (filters.status) query.status = filters.status
    if (filters.storeId.trim() && isValidId(filters.storeId)) {
      query.storeId = toPayloadId(filters.storeId)
    }
    rows.value = await listAdminInvoices(query)
  } catch {
    // 请求层已提示
  } finally {
    loading.value = false
  }
}

function resetFilters(): void {
  filters.status = ''
  filters.storeId = ''
  void fetchList()
}

// 详情
const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<InvoiceRequestVo | null>(null)

async function openDetail(row: InvoiceRequestVo): Promise<void> {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = row
  try {
    detail.value = await getAdminInvoice(toPayloadId(row.id))
  } catch {
    // 保持行数据
  } finally {
    detailLoading.value = false
  }
}

async function refreshDetail(row: InvoiceRequestVo): Promise<void> {
  await fetchList()
  if (detailVisible.value && detail.value && String(detail.value.id) === String(row.id)) {
    detail.value = await getAdminInvoice(toPayloadId(row.id)).catch(() => row)
  }
}

// 受理 PROCESSING
async function handleProcess(row: InvoiceRequestVo): Promise<void> {
  if (!(await confirmAction(`确认受理开票申请 ${row.requestNo}？SUBMITTED → PROCESSING。`, '受理开票申请'))) {
    return
  }
  try {
    const updated = await processInvoice(toPayloadId(row.id))
    ElMessage.success('开票申请已受理（PROCESSING）')
    await refreshDetail(updated)
  } catch {
    // 请求层已提示（净额下降/存在在途售后等 409）
  }
}

// 开票 ISSUED
const issueVisible = ref(false)
const issueTarget = ref<InvoiceRequestVo | null>(null)
const issueForm = reactive({ invoiceNo: '' })
const issueFile = ref<File | null>(null)
const pdfInputRef = ref<HTMLInputElement | null>(null)

function showIssue(row: InvoiceRequestVo): void {
  issueTarget.value = row
  issueForm.invoiceNo = ''
  issueFile.value = null
  issueVisible.value = true
}

function pickPdf(): void {
  pdfInputRef.value?.click()
}

function onPdfChange(event: Event): void {
  const input = event.target as HTMLInputElement
  const file = input.files && input.files.length > 0 ? input.files[0] : null
  if (!file) {
    issueFile.value = null
    return
  }
  if (!file.name.toLowerCase().endsWith('.pdf')) {
    ElMessage.warning('仅允许上传 .pdf 电子发票文件')
    input.value = ''
    issueFile.value = null
    return
  }
  if (file.size <= 0) {
    ElMessage.warning('文件不能为空')
    input.value = ''
    issueFile.value = null
    return
  }
  if (file.size > 10 * 1024 * 1024) {
    ElMessage.warning('发票 PDF 不能超过 10MB')
    input.value = ''
    issueFile.value = null
    return
  }
  issueFile.value = file
}

async function submitIssue(): Promise<void> {
  if (!issueTarget.value) return
  if (!issueForm.invoiceNo.trim()) {
    ElMessage.warning('蓝字发票号码不能为空')
    return
  }
  if (!issueFile.value) {
    ElMessage.warning('请选择电子发票 PDF 文件')
    return
  }
  submitting.value = true
  try {
    const updated = await issueInvoice(
      toPayloadId(issueTarget.value.id),
      issueForm.invoiceNo.trim(),
      issueFile.value
    )
    ElMessage.success('电子发票已上传，申请已置为 ISSUED')
    issueVisible.value = false
    await refreshDetail(updated)
  } catch {
    // 请求层已提示（重复发票号/净额下降 409，PDF 校验 400）
  } finally {
    submitting.value = false
  }
}

// 驳回
const rejectVisible = ref(false)
const rejectTarget = ref<InvoiceRequestVo | null>(null)
const rejectReason = ref('')

function showReject(row: InvoiceRequestVo): void {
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
    const updated = await rejectInvoice(toPayloadId(rejectTarget.value.id), rejectReason.value.trim())
    ElMessage.success('开票申请已驳回并释放订单占用')
    rejectVisible.value = false
    await refreshDetail(updated)
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

// 红冲
const redFlushVisible = ref(false)
const redFlushTarget = ref<InvoiceRequestVo | null>(null)
const redFlushForm = reactive({ redInvoiceNo: '', reason: '' })

function showRedFlush(row: InvoiceRequestVo): void {
  redFlushTarget.value = row
  redFlushForm.redInvoiceNo = ''
  redFlushForm.reason = ''
  redFlushVisible.value = true
}

async function submitRedFlush(): Promise<void> {
  if (!redFlushTarget.value) return
  if (!redFlushForm.redInvoiceNo.trim()) {
    ElMessage.warning('红字发票号码 redInvoiceNo 必填')
    return
  }
  if (!redFlushForm.reason.trim()) {
    ElMessage.warning('红冲原因 reason 必填')
    return
  }
  submitting.value = true
  try {
    const updated = await redFlushInvoice(
      toPayloadId(redFlushTarget.value.id),
      redFlushForm.redInvoiceNo.trim(),
      redFlushForm.reason.trim()
    )
    ElMessage.success('红字发票已录入，申请已红冲（RED_FLUSHED）并释放订单占用')
    redFlushVisible.value = false
    await refreshDetail(updated)
  } catch {
    // 请求层已提示（重复红字发票号/状态非法 409）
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
        <h2 class="page-title">发票与红冲</h2>
        <p class="page-subtitle">财务受理开票申请、上传电子发票 PDF 出票、录入红字发票红冲（释放订单占用）与驳回</p>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="fetchList">刷新</el-button>
    </div>

    <div class="filter-bar">
      <div class="filter-item">
        <span class="filter-item__label">状态</span>
        <el-select v-model="filters.status" clearable placeholder="全部">
          <el-option label="已提交 SUBMITTED" value="SUBMITTED" />
          <el-option label="处理中 PROCESSING" value="PROCESSING" />
          <el-option label="已开票 ISSUED" value="ISSUED" />
          <el-option label="已驳回 REJECTED" value="REJECTED" />
          <el-option label="已红冲 RED_FLUSHED" value="RED_FLUSHED" />
        </el-select>
      </div>
      <div class="filter-item">
        <span class="filter-item__label">门店 ID</span>
        <el-input v-model="filters.storeId" clearable @keyup.enter="fetchList" />
      </div>
      <div class="filter-item">
        <el-button type="primary" @click="fetchList">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </div>
    </div>

    <el-table v-loading="loading" :data="rows" border stripe row-key="id" empty-text="暂无开票申请">
      <el-table-column label="申请单号 / 门店" min-width="190">
        <template #default="{ row }">
          <div class="strong">{{ row.requestNo }}</div>
          <div class="muted">门店 {{ idText(row.storeId) }} · 抬头 {{ idText(row.titleId) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="抬头快照" min-width="180">
        <template #default="{ row }">
          <div>{{ row.titleSnapshot?.titleName ?? '—' }}</div>
          <div class="muted">{{ row.titleSnapshot?.titleType ?? '' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="开票类型" width="90" align="center">
        <template #default="{ row }">
          <span class="badge" :class="row.invoiceType === 'SPECIAL' ? 'badge--promo' : 'badge--info'">
            {{ row.invoiceType === 'SPECIAL' ? '专票' : '普票' }}
          </span>
        </template>
      </el-table-column>
      <el-table-column label="开票金额" width="120" align="right" class-name="col-money">
        <template #default="{ row }"><span class="amount-strong">{{ money(row.totalAmount) }}</span></template>
      </el-table-column>
      <el-table-column label="状态" width="110" align="center">
        <template #default="{ row }"><StatusBadge :status="row.status" /></template>
      </el-table-column>
      <el-table-column label="蓝票号 / 红字票号" min-width="180">
        <template #default="{ row }">
          <div>{{ row.invoiceNo ? '蓝票 ' + row.invoiceNo : '—' }}</div>
          <div class="muted">{{ row.redInvoiceNo ? '红票 ' + row.redInvoiceNo : '' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="关联订单" min-width="150">
        <template #default="{ row }">
          <span v-for="(oid, idx) in row.orderIds" :key="idx" class="muted">
            {{ oid }}<span v-if="idx !== row.orderIds.length - 1">，</span>
          </span>
        </template>
      </el-table-column>
      <el-table-column prop="createTime" label="提交时间" width="170" />
      <el-table-column label="操作" width="250" fixed="right" class-name="col-op">
        <template #default="{ row }">
          <el-button text type="primary" @click="openDetail(row)">详情</el-button>
          <el-button v-if="row.status === 'SUBMITTED'" text type="success" @click="handleProcess(row)">受理</el-button>
          <el-button v-if="row.status === 'PROCESSING'" text type="success" @click="showIssue(row)">上传出票</el-button>
          <el-button v-if="row.status === 'ISSUED'" text type="warning" @click="showRedFlush(row)">红冲</el-button>
          <el-button v-if="row.status === 'SUBMITTED' || row.status === 'PROCESSING'" text type="danger" @click="showReject(row)">驳回</el-button>
        </template>
      </el-table-column>
    </el-table>

    <!-- 详情抽屉 -->
    <el-drawer v-model="detailVisible" title="开票申请详情" size="640px" class="drawer--md">
      <div v-loading="detailLoading">
        <template v-if="detail">
          <div class="section-card">
            <h4 class="section-card__title">申请信息</h4>
            <dl class="drawer-desc">
              <div><dt>申请单号</dt><dd>{{ detail.requestNo }}</dd></div>
              <div><dt>状态</dt><dd><StatusBadge :status="detail.status" /></dd></div>
              <div><dt>门店 / 申请人</dt><dd>{{ idText(detail.storeId) }} / {{ idText(detail.userId) }}</dd></div>
              <div><dt>开票类型</dt><dd>{{ detail.invoiceType === 'SPECIAL' ? '增值税专用发票' : '电子普通发票' }}</dd></div>
              <div><dt>开票金额</dt><dd class="num amount-strong">{{ money(detail.totalAmount) }}</dd></div>
              <div><dt>关联订单 ID</dt><dd>{{ detail.orderIds.join('，') || '—' }}</dd></div>
              <div><dt>蓝字发票号</dt><dd>{{ text(detail.invoiceNo) }}</dd></div>
              <div><dt>红字发票号</dt><dd>{{ text(detail.redInvoiceNo) }}</dd></div>
              <div>
                <dt>电子发票 PDF</dt>
                <dd>
                  <SecureFileLink
                    v-if="detail.invoicePdfUrl"
                    :source="detail.invoicePdfUrl"
                    title="电子发票 PDF"
                    label="查看 / 下载发票 PDF"
                  />
                  <span v-else class="muted">—</span>
                </dd>
              </div>
              <div><dt>处理人 / 时间</dt><dd>{{ idText(detail.handleBy) }} / {{ text(detail.handleTime) }}</dd></div>
              <div><dt>驳回 / 红冲审计</dt><dd>{{ text(detail.rejectReason) }}</dd></div>
              <div><dt>申请备注</dt><dd>{{ text(detail.remark) }}</dd></div>
              <div><dt>提交时间</dt><dd>{{ text(detail.createTime) }}</dd></div>
            </dl>
          </div>
          <div class="section-card">
            <h4 class="section-card__title">开票抬头快照（提交申请时固化）</h4>
            <dl v-if="detail.titleSnapshot" class="drawer-desc">
              <div><dt>抬头类型</dt><dd>{{ text(detail.titleSnapshot.titleType) }}</dd></div>
              <div><dt>抬头名称</dt><dd>{{ text(detail.titleSnapshot.titleName) }}</dd></div>
              <div><dt>税号</dt><dd>{{ text(detail.titleSnapshot.taxNo) }}</dd></div>
              <div><dt>开户行</dt><dd>{{ text(detail.titleSnapshot.bankName) }}</dd></div>
              <div><dt>银行账号</dt><dd>{{ text(detail.titleSnapshot.bankAccount) }}</dd></div>
              <div><dt>联系电话</dt><dd>{{ text(detail.titleSnapshot.phone) }}</dd></div>
              <div><dt>注册地址</dt><dd>{{ text(detail.titleSnapshot.address) }}</dd></div>
              <div><dt>收票邮箱</dt><dd>{{ text(detail.titleSnapshot.email) }}</dd></div>
            </dl>
            <span v-else class="muted">无抬头快照</span>
          </div>
        </template>
      </div>
    </el-drawer>

    <!-- 上传出票 -->
    <el-dialog v-model="issueVisible" title="上传电子发票并出票" width="540px" destroy-on-close>
      <el-alert title="仅 PROCESSING 状态可出票；后端会重算关联订单净可开票额并校验蓝字发票号全局唯一，失败返回 409 且自动清理孤儿 PDF。" type="info" :closable="false" show-icon class="dialog-alert" />
      <el-form label-width="100px">
        <el-form-item label="蓝字发票号" required>
          <el-input v-model="issueForm.invoiceNo" maxlength="64" placeholder="全局唯一发票号码" />
        </el-form-item>
        <el-form-item label="电子发票 PDF" required>
          <input ref="pdfInputRef" class="hidden-file" type="file" accept=".pdf,application/pdf" @change="onPdfChange" />
          <el-button @click="pickPdf">选择 PDF 文件</el-button>
          <span v-if="issueFile" class="file-name">{{ issueFile.name }}（{{ Math.ceil(issueFile.size / 1024) }} KB）</span>
          <span v-else class="muted file-name">未选择文件</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="issueVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitIssue">确认出票</el-button>
      </template>
    </el-dialog>

    <!-- 红冲 -->
    <el-dialog v-model="redFlushVisible" title="录入红字发票红冲" width="540px" destroy-on-close>
      <el-alert title="仅 ISSUED 可红冲；红冲后状态置 RED_FLUSHED、释放订单占用并允许重新申请开票/售后。红字发票号全局唯一。" type="warning" :closable="false" show-icon class="dialog-alert" />
      <el-form label-width="120px">
        <el-form-item label="原蓝字发票号">
          <span>{{ text(redFlushTarget?.invoiceNo) }}</span>
        </el-form-item>
        <el-form-item label="红字发票号" required>
          <el-input v-model="redFlushForm.redInvoiceNo" maxlength="64" placeholder="全局唯一红字发票号码" />
        </el-form-item>
        <el-form-item label="红冲原因" required>
          <el-input v-model="redFlushForm.reason" type="textarea" :rows="3" maxlength="255" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="redFlushVisible = false">取消</el-button>
        <el-button type="warning" :loading="submitting" @click="submitRedFlush">确认红冲</el-button>
      </template>
    </el-dialog>

    <!-- 驳回 -->
    <el-dialog v-model="rejectVisible" title="驳回开票申请" width="500px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="申请单号"><span>{{ rejectTarget?.requestNo }}</span></el-form-item>
        <el-form-item label="驳回原因" required>
          <el-input v-model="rejectReason" type="textarea" :rows="3" maxlength="255" show-word-limit />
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

.hidden-file {
  display: none;
}

.file-name {
  margin-left: 10px;
  font-size: var(--fs-13);
}

.dialog-alert {
  margin-bottom: 12px;
}
</style>
