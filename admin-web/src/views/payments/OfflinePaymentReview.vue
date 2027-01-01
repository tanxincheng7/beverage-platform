<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { approveOfflinePayment, rejectOfflinePayment } from '@/api/payments'
import type { PaymentRecordVo } from '@/types/payment'
import { isValidId, money, text, toPayloadId } from '@/utils/format'
import StatusBadge from '@/components/StatusBadge.vue'

const paymentIdInput = ref('')

function isDirectUrl(value: string): boolean {
  return /^https?:\/\//i.test(value) || /^data:/i.test(value)
}

async function copyKey(key: string): Promise<void> {
  try {
    await navigator.clipboard.writeText(key)
    ElMessage.success('对象 key 已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择文本复制')
  }
}
const submitting = ref(false)
const record = ref<PaymentRecordVo | null>(null)

const approveVisible = ref(false)
const rejectVisible = ref(false)
const remark = ref('')
const rejectReason = ref('')

function requirePaymentId(): string | null {
  const raw = paymentIdInput.value.trim()
  if (!raw || !isValidId(raw)) {
    ElMessage.warning('请输入纯数字支付记录 ID')
    return null
  }
  return raw
}

function openApprove(): void {
  if (!requirePaymentId()) return
  remark.value = ''
  approveVisible.value = true
}

function openReject(): void {
  if (!requirePaymentId()) return
  rejectReason.value = ''
  rejectVisible.value = true
}

async function submitApprove(): Promise<void> {
  const raw = requirePaymentId()
  if (!raw) return
  submitting.value = true
  try {
    record.value = await approveOfflinePayment(toPayloadId(raw), remark.value.trim() || undefined)
    ElMessage.success('对公转账回单已核销通过')
    approveVisible.value = false
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

async function submitReject(): Promise<void> {
  const raw = requirePaymentId()
  if (!raw) return
  if (!rejectReason.value.trim()) {
    ElMessage.warning('驳回原因必填')
    return
  }
  submitting.value = true
  try {
    record.value = await rejectOfflinePayment(toPayloadId(raw), rejectReason.value.trim())
    ElMessage.success('对公转账回单已驳回')
    rejectVisible.value = false
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="page-card">
    <div class="page-header">
      <div>
        <h2 class="page-title">对公转账回单核销</h2>
        <p class="page-subtitle">财务对门店线下对公转账回单执行通过 / 驳回（仅 SUPER_ADMIN / FINANCE）</p>
      </div>
    </div>

    <el-alert
      type="info"
      :closable="false"
      show-icon
      class="notice"
      title="后端 AdminPaymentController 仅提供 POST /api/v1/admin/payments/{id}/offline-approve 与 /offline-reject，未提供待核销列表明细查询接口；本页按支付记录 ID 执行核销并展示接口返回的回单信息，不伪造列表数据；回单 receiptUrls 若为对象存储 key（非 http/https URL），后端暂无签名下载/预览接口，页面仅展示并支持复制 key。"
    />

    <div class="lookup-bar">
      <span class="lookup-label">支付记录 ID</span>
      <el-input v-model="paymentIdInput" placeholder="请输入 biz_payment_record.id（纯数字）" clearable maxlength="32" style="max-width: 320px" @keyup.enter="openApprove" />
      <el-button type="primary" :disabled="submitting" @click="openApprove">核销通过</el-button>
      <el-button type="danger" plain :disabled="submitting" @click="openReject">驳回回单</el-button>
    </div>

    <div v-if="record" class="section-card">
      <div class="record-head">
        <div>
          <span class="record-no">{{ record.paymentNo }}</span>
          <StatusBadge :status="record.status" class="ml8" />
          <StatusBadge :status="record.offlineVerifyStatus" class="ml8" />
        </div>
        <span class="num amount-strong">金额 {{ money(record.amount) }}</span>
      </div>
      <dl class="drawer-desc">
        <div><dt>支付记录 ID</dt><dd class="num">{{ text(record.id) }}</dd></div>
        <div><dt>业务类型 / 渠道</dt><dd>{{ text(record.bizType) }} / {{ text(record.channel) }}</dd></div>
        <div><dt>订单 ID / 订单号</dt><dd>{{ text(record.orderId) }} / {{ text(record.orderNo) }}</dd></div>
        <div><dt>门店 ID</dt><dd>{{ text(record.storeId) }}</dd></div>
        <div><dt>付款户名</dt><dd>{{ text(record.payerAccountName) }}</dd></div>
        <div><dt>付款账号（脱敏）</dt><dd>{{ text(record.payerAccountNoMask) }}</dd></div>
        <div><dt>线下支付时间</dt><dd>{{ text(record.paidOfflineTime) }}</dd></div>
        <div><dt>银行流水备注</dt><dd>{{ text(record.bankRemark) }}</dd></div>
        <div><dt>核销人 / 时间</dt><dd>{{ text(record.verifyBy) }} / {{ text(record.verifyTime) }}</dd></div>
        <div><dt>核销备注 / 驳回原因</dt><dd>{{ text(record.verifyRemark) }}</dd></div>
        <div><dt>已退金额</dt><dd class="num">{{ money(record.refundedAmount) }}</dd></div>
        <div><dt>交易号 / 商户单号</dt><dd>{{ text(record.transactionId) }} / {{ text(record.outTradeNo) }}</dd></div>
      </dl>
      <div v-if="record.receiptUrls && record.receiptUrls.length > 0" class="receipts">
        <div class="muted">回单凭证（仅 http(s)/data URL 可直接预览，否则为对象存储 key，可复制交后端/人工定位）：</div>
        <div class="receipt-row">
          <template v-for="(url, idx) in record.receiptUrls" :key="idx">
            <el-image
              v-if="isDirectUrl(url)"
              :src="url"
              :preview-src-list="record.receiptUrls.filter((u) => isDirectUrl(u))"
              fit="cover"
              class="receipt-img"
              preview-teleported
            >
              <template #error><div class="receipt-error">回单加载失败</div></template>
            </el-image>
            <div v-else class="receipt-key-box">
              <div class="receipt-key num">{{ url }}</div>
              <el-button text type="primary" size="small" @click="copyKey(url)">复制 key</el-button>
            </div>
          </template>
        </div>
      </div>
    </div>

    <el-dialog v-model="approveVisible" title="对公回单核销通过" width="480px" destroy-on-close>
      <el-alert title="核销通过后支付单置 VERIFIED/SUCCESS，订单进入待配货；重复审核幂等返回。" type="info" :closable="false" show-icon class="dialog-alert" />
      <el-form label-width="90px">
        <el-form-item label="支付 ID">
          <span>{{ paymentIdInput }}</span>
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

    <el-dialog v-model="rejectVisible" title="驳回对公回单" width="480px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="支付 ID">
          <span>{{ paymentIdInput }}</span>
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
.notice {
  margin-bottom: 16px;
}

.lookup-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 16px;
}

.lookup-label {
  font-size: var(--fs-13);
  color: var(--text-3);
}

.record-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
  flex-wrap: wrap;
  gap: 8px;
}

.record-no {
  font-family: var(--font-num);
  font-weight: 600;
  font-size: var(--fs-16);
}

.ml8 {
  margin-left: 8px;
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

.receipts {
  margin-top: 14px;
}

.receipt-row {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 6px;
}

.receipt-img {
  width: 140px;
  height: 100px;
  border-radius: var(--r-sm);
  border: 1px solid var(--border-subtle);
  background: var(--gray-50);
}

.receipt-key-box {
  min-width: 180px;
  max-width: 320px;
  padding: 8px 10px;
  border: 1px dashed var(--border-subtle);
  border-radius: var(--r-sm);
  background: var(--gray-50);
}

.receipt-key {
  font-size: var(--fs-12);
  color: var(--text-2);
  word-break: break-all;
  line-height: 1.4;
}

.receipt-error {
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
