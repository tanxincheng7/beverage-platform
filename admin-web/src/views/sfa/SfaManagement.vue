<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import {
  approveCoordinate,
  auditVisit,
  listStoreCoordinates,
  listVisits,
  rejectCoordinate
} from '@/api/sfa'
import type { CoordinateSubmitVo, VisitVo } from '@/types/sfa'
import { confirmAction } from '@/utils/confirm'
import { idText, isValidId, money, text, toPayloadId } from '@/utils/format'
import StatusBadge from '@/components/StatusBadge.vue'

const activeTab = ref<'visits' | 'coordinates'>('visits')

// ==================== 拜访记录 ====================
const visitLoading = ref(false)
const visits = ref<VisitVo[]>([])
const visitFilters = reactive({ status: '', salesmanId: '', storeId: '' })

async function fetchVisits(): Promise<void> {
  visitLoading.value = true
  try {
    const query: { status?: string; salesmanId?: string | number; storeId?: string | number } = {}
    if (visitFilters.status) query.status = visitFilters.status
    if (visitFilters.salesmanId.trim() && isValidId(visitFilters.salesmanId)) {
      query.salesmanId = toPayloadId(visitFilters.salesmanId)
    }
    if (visitFilters.storeId.trim() && isValidId(visitFilters.storeId)) {
      query.storeId = toPayloadId(visitFilters.storeId)
    }
    visits.value = await listVisits(query)
  } catch {
    // 请求层已提示
  } finally {
    visitLoading.value = false
  }
}

const visitAuditVisible = ref(false)
const visitAuditTarget = ref<VisitVo | null>(null)
const visitAuditForm = reactive<{ status: 'APPROVED' | 'REJECTED'; auditRemark: string }>({
  status: 'APPROVED',
  auditRemark: ''
})
const submitting = ref(false)

function showVisitAudit(row: VisitVo, decision: 'APPROVED' | 'REJECTED'): void {
  visitAuditTarget.value = row
  visitAuditForm.status = decision
  visitAuditForm.auditRemark = ''
  visitAuditVisible.value = true
}

async function submitVisitAudit(): Promise<void> {
  if (!visitAuditTarget.value) return
  if (visitAuditForm.status === 'REJECTED' && !visitAuditForm.auditRemark.trim()) {
    ElMessage.warning('驳回拜访记录必须填写审批备注')
    return
  }
  submitting.value = true
  try {
    await auditVisit(
      toPayloadId(visitAuditTarget.value.id),
      visitAuditForm.status,
      visitAuditForm.auditRemark.trim() || undefined
    )
    ElMessage.success(visitAuditForm.status === 'APPROVED' ? '拜访记录已审批通过' : '拜访记录已驳回')
    visitAuditVisible.value = false
    await fetchVisits()
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

function resetVisitFilters(): void {
  visitFilters.status = ''
  visitFilters.salesmanId = ''
  visitFilters.storeId = ''
  void fetchVisits()
}

// ==================== 门店坐标提报 ====================
const coordLoading = ref(false)
const coordinates = ref<CoordinateSubmitVo[]>([])
const coordFilters = reactive({ status: '', storeId: '' })

async function fetchCoordinates(): Promise<void> {
  coordLoading.value = true
  try {
    const query: { status?: string; storeId?: string | number } = {}
    if (coordFilters.status) query.status = coordFilters.status
    if (coordFilters.storeId.trim() && isValidId(coordFilters.storeId)) {
      query.storeId = toPayloadId(coordFilters.storeId)
    }
    coordinates.value = await listStoreCoordinates(query)
  } catch {
    // 请求层已提示
  } finally {
    coordLoading.value = false
  }
}

async function handleApproveCoordinate(row: CoordinateSubmitVo): Promise<void> {
  if (!(await confirmAction(`确认通过门店 ${row.storeId} 的首次坐标提报（${row.lng}, ${row.lat}）？通过后将原子锁定门店坐标，禁止覆盖。`, '通过坐标提报'))) {
    return
  }
  try {
    await approveCoordinate(toPayloadId(row.id))
    ElMessage.success('门店坐标提报已通过并锁定')
    await fetchCoordinates()
  } catch {
    // 请求层已提示
  }
}

const coordRejectVisible = ref(false)
const coordRejectTarget = ref<CoordinateSubmitVo | null>(null)
const coordRejectRemark = ref('')

function showRejectCoordinate(row: CoordinateSubmitVo): void {
  coordRejectTarget.value = row
  coordRejectRemark.value = ''
  coordRejectVisible.value = true
}

async function submitRejectCoordinate(): Promise<void> {
  if (!coordRejectTarget.value) return
  if (!coordRejectRemark.value.trim()) {
    ElMessage.warning('驳回原因必填')
    return
  }
  submitting.value = true
  try {
    await rejectCoordinate(toPayloadId(coordRejectTarget.value.id), coordRejectRemark.value.trim())
    ElMessage.success('门店坐标提报已驳回')
    coordRejectVisible.value = false
    await fetchCoordinates()
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

function handleTabChange(): void {
  if (activeTab.value === 'visits') void fetchVisits()
  else void fetchCoordinates()
}

async function copyKey(key: string): Promise<void> {
  try {
    await navigator.clipboard.writeText(key)
    ElMessage.success('对象 key 已复制')
  } catch {
    ElMessage.warning('复制失败，请手动选择文本复制')
  }
}

onMounted(() => {
  void fetchVisits()
})
</script>

<template>
  <div class="page-card">
    <div class="page-header">
      <div>
        <h2 class="page-title">外勤拜访</h2>
        <p class="page-subtitle">业务员拜访打卡记录审批（水印照片 / 距离 / 降级标）与门店首次坐标提报审批</p>
      </div>
      <el-button :icon="Refresh" @click="handleTabChange">刷新当前列表</el-button>
    </div>

    <el-alert
      type="info"
      :closable="false"
      show-icon
      class="notice"
      title="水印照片 photoUrl 存的是对象存储 key（非可访问 URL）；后端当前未提供对象签名下载/预览接口，页面仅展示并支持复制对象 key，待后端补齐下载接口后开放预览。"
    />

    <el-tabs v-model="activeTab" @tab-change="handleTabChange">
      <el-tab-pane label="拜访记录" name="visits">
        <div class="filter-bar">
          <div class="filter-item">
            <span class="filter-item__label">状态</span>
            <el-select v-model="visitFilters.status" clearable placeholder="全部">
              <el-option label="正常 NORMAL" value="NORMAL" />
              <el-option label="待审核 PENDING_REVIEW" value="PENDING_REVIEW" />
              <el-option label="已通过 APPROVED" value="APPROVED" />
              <el-option label="已驳回 REJECTED" value="REJECTED" />
            </el-select>
          </div>
          <div class="filter-item">
            <span class="filter-item__label">业务员 ID</span>
            <el-input v-model="visitFilters.salesmanId" clearable @keyup.enter="fetchVisits" />
          </div>
          <div class="filter-item">
            <span class="filter-item__label">门店 ID</span>
            <el-input v-model="visitFilters.storeId" clearable @keyup.enter="fetchVisits" />
          </div>
          <div class="filter-item">
            <el-button type="primary" @click="fetchVisits">查询</el-button>
            <el-button @click="resetVisitFilters">重置</el-button>
          </div>
        </div>

        <el-table v-loading="visitLoading" :data="visits" border stripe row-key="id" empty-text="暂无拜访记录">
          <el-table-column label="水印照片（对象 key）" min-width="210">
            <template #default="{ row }">
              <template v-if="row.photoUrl">
                <div class="photo-key num">{{ row.photoUrl }}</div>
                <el-button text type="primary" size="small" @click="copyKey(row.photoUrl)">复制 key</el-button>
              </template>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
          <el-table-column label="拜访时间 / 业务员 / 门店" min-width="210">
            <template #default="{ row }">
              <div class="strong">{{ text(row.punchTime) }}</div>
              <div class="muted">业务员 {{ idText(row.salesmanId) }} · 门店 {{ idText(row.storeId) }}</div>
            </template>
          </el-table-column>
          <el-table-column label="距离 / 阈值" width="130" align="right" class-name="col-qty">
            <template #default="{ row }">
              <div>{{ row.distanceM === null || row.distanceM === undefined ? '—' : row.distanceM + ' m' }}</div>
              <div class="muted">阈值 {{ row.thresholdM ?? '—' }} m</div>
            </template>
          </el-table-column>
          <el-table-column label="定位来源 / 坐标" min-width="190">
            <template #default="{ row }">
              <div>{{ row.coordinateSource }} · {{ row.coordinateSystem }}</div>
              <div class="muted num">{{ money(row.lng) }}, {{ money(row.lat) }}</div>
            </template>
          </el-table-column>
          <el-table-column label="状态 / 标记" width="150" align="center">
            <template #default="{ row }">
              <StatusBadge :status="row.status" />
              <span v-if="row.degradedFlag === 1" class="badge badge--warn ml4">降级打卡</span>
            </template>
          </el-table-column>
          <el-table-column label="异常说明 / 审批" min-width="190">
            <template #default="{ row }">
              <div>{{ text(row.abnormalReason) }}</div>
              <div class="muted">{{ text(row.auditRemark) }}（{{ idText(row.auditBy) }} {{ text(row.auditTime) }}）</div>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="150" fixed="right" class-name="col-op">
            <template #default="{ row }">
              <template v-if="row.status === 'PENDING_REVIEW'">
                <el-button text type="success" @click="showVisitAudit(row, 'APPROVED')">通过</el-button>
                <el-button text type="danger" @click="showVisitAudit(row, 'REJECTED')">驳回</el-button>
              </template>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="门店首次坐标提报" name="coordinates">
        <div class="filter-bar">
          <div class="filter-item">
            <span class="filter-item__label">状态</span>
            <el-select v-model="coordFilters.status" clearable placeholder="全部">
              <el-option label="待审核 PENDING" value="PENDING" />
              <el-option label="已通过 APPROVED" value="APPROVED" />
              <el-option label="已驳回 REJECTED" value="REJECTED" />
            </el-select>
          </div>
          <div class="filter-item">
            <span class="filter-item__label">门店 ID</span>
            <el-input v-model="coordFilters.storeId" clearable @keyup.enter="fetchCoordinates" />
          </div>
          <div class="filter-item">
            <el-button type="primary" @click="fetchCoordinates">查询</el-button>
            <el-button @click="coordFilters.status = ''; coordFilters.storeId = ''; fetchCoordinates()">重置</el-button>
          </div>
        </div>
        <el-table v-loading="coordLoading" :data="coordinates" border stripe row-key="id" empty-text="暂无坐标提报">
          <el-table-column prop="id" label="提报 ID" width="140" />
          <el-table-column label="门店 / 业务员" min-width="170">
            <template #default="{ row }">
              <div>门店 {{ idText(row.storeId) }}</div>
              <div class="muted">业务员 {{ idText(row.salesmanId) }}</div>
            </template>
          </el-table-column>
          <el-table-column label="提报坐标" min-width="180">
            <template #default="{ row }">
              <span class="num">{{ money(row.lng) }}, {{ money(row.lat) }}</span>
              <span class="muted">（{{ row.coordinateSystem }}）</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="110" align="center">
            <template #default="{ row }"><StatusBadge :status="row.status" /></template>
          </el-table-column>
          <el-table-column label="审批信息" min-width="200">
            <template #default="{ row }">
              <div class="muted">{{ idText(row.auditBy) }} {{ text(row.auditTime) }}</div>
              <div>{{ text(row.auditRemark) }}</div>
            </template>
          </el-table-column>
          <el-table-column prop="createTime" label="提报时间" width="170" />
          <el-table-column label="操作" width="150" fixed="right" class-name="col-op">
            <template #default="{ row }">
              <template v-if="row.status === 'PENDING'">
                <el-button text type="success" @click="handleApproveCoordinate(row)">通过</el-button>
                <el-button text type="danger" @click="showRejectCoordinate(row)">驳回</el-button>
              </template>
              <span v-else class="muted">—</span>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="visitAuditVisible" title="审批拜访记录" width="500px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="拜访记录">
          <span>{{ visitAuditTarget?.punchTime }} · 业务员 {{ idText(visitAuditTarget?.salesmanId) }} · 门店 {{ idText(visitAuditTarget?.storeId) }}</span>
        </el-form-item>
        <el-form-item label="审批结果">
          <el-radio-group v-model="visitAuditForm.status">
            <el-radio value="APPROVED">通过 APPROVED</el-radio>
            <el-radio value="REJECTED">驳回 REJECTED</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="审批备注">
          <el-input v-model="visitAuditForm.auditRemark" type="textarea" :rows="3" maxlength="255" show-word-limit :placeholder="visitAuditForm.status === 'REJECTED' ? '驳回时必填' : '可选'" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="visitAuditVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitVisitAudit">提交审批</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="coordRejectVisible" title="驳回门店坐标提报" width="480px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="门店 ID"><span>{{ coordRejectTarget?.storeId }}</span></el-form-item>
        <el-form-item label="驳回原因" required>
          <el-input v-model="coordRejectRemark" type="textarea" :rows="2" maxlength="255" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="coordRejectVisible = false">取消</el-button>
        <el-button type="danger" :loading="submitting" @click="submitRejectCoordinate">确认驳回</el-button>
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

.notice {
  margin-bottom: 12px;
}

.photo-key {
  font-size: var(--fs-12);
  color: var(--text-2);
  word-break: break-all;
  line-height: 1.4;
}

.strong {
  font-weight: 600;
}

.ml4 {
  margin-left: 4px;
}
</style>
