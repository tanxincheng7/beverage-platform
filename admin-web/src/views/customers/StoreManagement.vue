<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { Refresh, Search } from '@element-plus/icons-vue'
import { assignSalesman, auditStore, getAdminStore, handoverStores, listAdminStores, listSalesmen } from '@/api/customers'
import type { HandoverMode, HandoverPayload, SalesmanOptionVo, StoreDetailVo } from '@/types/customer'
import { useAuthStore } from '@/stores/auth'
import { ROLE } from '@/types/auth'
import { cityLabel, CITIES, PROVINCES, provinceLabel } from '@/utils/regions'
import { idText, isValidId, splitIds, text, toPayloadId } from '@/utils/format'
import SecureImage from '@/components/SecureImage.vue'

const auth = useAuthStore()

const loading = ref(false)
const stores = ref<StoreDetailVo[]>([])
const salesmen = ref<SalesmanOptionVo[]>([])

async function loadSalesmen(): Promise<void> {
  try {
    salesmen.value = await listSalesmen()
  } catch {
    // 请求层已统一提示
  }
}

function salesmanOptionLabel(item: SalesmanOptionVo): string {
  const name = item.nickname || `业务员 ${item.userId}`
  const phone = item.phoneMasked ? ` ${item.phoneMasked}` : ''
  const region = item.salesRegionCode ? ` · 区域 ${item.salesRegionCode}` : ' · 区域 未配置'
  return `${name}${phone}${region}`
}

function salesmanLabel(id: unknown): string {
  if (id === null || id === undefined || id === '') {
    return '—'
  }
  const found = salesmen.value.find((item) => String(item.userId) === String(id))
  if (!found) {
    return `用户 ${String(id)}`
  }
  return `${found.nickname || '未命名'}（${found.phoneMasked ?? '—'}）`
}

const filters = reactive({
  authStatus: '',
  provinceCode: '',
  cityCode: '',
  salesmanId: '',
  keyword: '',
  publicSeaOnly: false
})

const page = ref(1)
const pageSize = ref(10)

// 省市下拉以静态参考表为底，并合并门店列表中出现的任意行政区划编码，避免字典缺口导致无法筛选
const provinceOptions = computed(() => {
  const list = [...PROVINCES]
  const known = new Set(PROVINCES.map((p) => p.code))
  stores.value.forEach((store) => {
    if (store.provinceCode && !known.has(store.provinceCode)) {
      known.add(store.provinceCode)
      list.push({ code: store.provinceCode, name: store.provinceName || store.provinceCode })
    }
  })
  return list
})

const cityOptions = computed(() => {
  if (!filters.provinceCode) {
    return []
  }
  const list = [...(CITIES[filters.provinceCode] ?? [])]
  const known = new Set(list.map((c) => c.code))
  stores.value.forEach((store) => {
    if (store.provinceCode === filters.provinceCode && store.cityCode && !known.has(store.cityCode)) {
      known.add(store.cityCode)
      list.push({ code: store.cityCode, name: store.cityName || store.cityCode })
    }
  })
  return list
})

watch(
  () => filters.provinceCode,
  () => {
    filters.cityCode = ''
  }
)

const filteredStores = computed(() => {
  return stores.value.filter((store) => {
    if (filters.provinceCode && store.provinceCode !== filters.provinceCode) {
      return false
    }
    if (filters.cityCode && store.cityCode !== filters.cityCode) {
      return false
    }
    if (filters.publicSeaOnly && store.salesmanId !== null && store.salesmanId !== undefined) {
      return false
    }
    return true
  })
})

const pagedStores = computed(() => {
  const start = (page.value - 1) * pageSize.value
  return filteredStores.value.slice(start, start + pageSize.value)
})

watch(
  () => [filters.provinceCode, filters.cityCode, filters.publicSeaOnly],
  () => {
    page.value = 1
  }
)

watch(pageSize, () => {
  page.value = 1
})

async function fetchStores(): Promise<void> {
  loading.value = true
  try {
    const query: { authStatus?: string; keyword?: string; salesmanId?: string | number } = {}
    if (filters.authStatus) {
      query.authStatus = filters.authStatus
    }
    if (filters.keyword.trim()) {
      query.keyword = filters.keyword.trim()
    }
    const salesmanRaw = filters.salesmanId.trim()
    if (salesmanRaw && isValidId(salesmanRaw)) {
      query.salesmanId = toPayloadId(salesmanRaw)
    }
    stores.value = await listAdminStores(query)
    page.value = 1
  } catch {
    // 错误已由请求层统一提示
  } finally {
    loading.value = false
  }
}

function resetFilters(): void {
  filters.authStatus = ''
  filters.provinceCode = ''
  filters.cityCode = ''
  filters.salesmanId = ''
  filters.keyword = ''
  filters.publicSeaOnly = false
  void fetchStores()
}

function authTagType(status: string): 'warning' | 'success' | 'danger' | 'info' {
  if (status === 'PENDING') return 'warning'
  if (status === 'APPROVED') return 'success'
  if (status === 'REJECTED') return 'danger'
  return 'info'
}

function authLabel(status: string): string {
  if (status === 'PENDING') return '待审核'
  if (status === 'APPROVED') return '已认证'
  if (status === 'REJECTED') return '已驳回'
  return status
}

function storeStatusLabel(status: string): string {
  if (status === 'ACTIVE') return '正常营业'
  if (status === 'DISABLED') return '已停用'
  return status
}

// ---------- 详情抽屉 ----------
const detailVisible = ref(false)
const detailLoading = ref(false)
const detailStore = ref<StoreDetailVo | null>(null)

async function openDetail(row: StoreDetailVo): Promise<void> {
  detailVisible.value = true
  detailLoading.value = true
  detailStore.value = row
  try {
    detailStore.value = await getAdminStore(row.id)
  } catch {
    // 兜底展示列表行数据
  } finally {
    detailLoading.value = false
  }
}

// ---------- 认证审核 ----------
const auditVisible = ref(false)
const auditSubmitting = ref(false)
const auditFormRef = ref<FormInstance>()
const auditTarget = ref<StoreDetailVo | null>(null)
const auditForm = reactive<{ decision: 'APPROVED' | 'REJECTED'; remark: string }>({
  decision: 'APPROVED',
  remark: ''
})
const auditRules: FormRules = {
  decision: [{ required: true, message: '请选择审核结论', trigger: 'change' }]
}

function openAudit(row: StoreDetailVo): void {
  auditTarget.value = row
  auditForm.decision = 'APPROVED'
  auditForm.remark = ''
  auditVisible.value = true
}

async function submitAudit(): Promise<void> {
  if (!auditTarget.value || !auditFormRef.value) {
    return
  }
  const valid = await auditFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  auditSubmitting.value = true
  try {
    await auditStore(auditTarget.value.id, {
      decision: auditForm.decision,
      remark: auditForm.remark.trim() || undefined
    })
    ElMessage.success(auditForm.decision === 'APPROVED' ? '门店认证已通过' : '门店认证已驳回')
    auditVisible.value = false
    await fetchStores()
  } catch {
    // 请求层已提示错误
  } finally {
    auditSubmitting.value = false
  }
}

// ---------- 分配业务员 ----------
const assignVisible = ref(false)
const assignSubmitting = ref(false)
const assignFormRef = ref<FormInstance>()
const assignTarget = ref<StoreDetailVo | null>(null)
const assignForm = reactive({ salesmanId: '' })
const assignRules: FormRules = {
  salesmanId: [
    { required: true, message: '请选择归属业务员', trigger: 'change' },
    {
      validator: (_rule: unknown, value: string, callback: (error?: Error) => void) => {
        if (!value || isValidId(value)) {
          callback()
        } else {
          callback(new Error('业务员 ID 必须为纯数字'))
        }
      },
      trigger: 'change'
    }
  ]
}

function openAssign(row: StoreDetailVo): void {
  assignTarget.value = row
  assignForm.salesmanId = ''
  assignVisible.value = true
}

async function submitAssign(): Promise<void> {
  if (!assignTarget.value || !assignFormRef.value) {
    return
  }
  const valid = await assignFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  assignSubmitting.value = true
  try {
    await assignSalesman(assignTarget.value.id, { salesmanId: toPayloadId(assignForm.salesmanId) })
    ElMessage.success('业务员归属已分配')
    assignVisible.value = false
    await fetchStores()
  } catch {
    // 跨区域时后端返回 409 STORE_409_002，请求层已展示 message
  } finally {
    assignSubmitting.value = false
  }
}

// ---------- 离职/划转交接 ----------
const handoverVisible = ref(false)
const handoverSubmitting = ref(false)
const handoverFormRef = ref<FormInstance>()
const handoverForm = reactive<{
  mode: HandoverMode
  fromSalesmanId: string
  toSalesmanId: string
  storeIdsText: string
  remark: string
}>({
  mode: 'RESIGNATION',
  fromSalesmanId: '',
  toSalesmanId: '',
  storeIdsText: '',
  remark: ''
})

const handoverRules: FormRules = {
  fromSalesmanId: [
    { required: true, message: '请选择原业务员', trigger: 'change' },
    {
      validator: (_rule: unknown, value: string, callback: (error?: Error) => void) => {
        if (!value || isValidId(value)) callback()
        else callback(new Error('原业务员 ID 必须为纯数字'))
      },
      trigger: 'change'
    }
  ],
  toSalesmanId: [
    { required: true, message: '请选择接收业务员', trigger: 'change' },
    {
      validator: (_rule: unknown, value: string, callback: (error?: Error) => void) => {
        if (!value || isValidId(value)) callback()
        else callback(new Error('接收业务员 ID 必须为纯数字'))
      },
      trigger: 'change'
    }
  ]
}

function openHandover(): void {
  handoverForm.mode = 'RESIGNATION'
  handoverForm.fromSalesmanId = ''
  handoverForm.toSalesmanId = ''
  handoverForm.storeIdsText = ''
  handoverForm.remark = ''
  handoverVisible.value = true
}

async function submitHandover(): Promise<void> {
  if (!handoverFormRef.value) {
    return
  }
  const valid = await handoverFormRef.value.validate().catch(() => false)
  if (!valid) {
    ElMessage.warning('请先补全原/接收业务员 ID')
    return
  }
  if (handoverForm.fromSalesmanId.trim() === handoverForm.toSalesmanId.trim()) {
    ElMessage.warning('原业务员与接收业务员不能相同')
    return
  }
  let storeIds: Array<string | number> | undefined
  if (handoverForm.mode === 'PARTIAL_STORE_TRANSFER') {
    const ids = splitIds(handoverForm.storeIdsText)
    if (ids.length === 0) {
      ElMessage.warning('部分门店划转模式必须填写至少一个具体门店 ID')
      return
    }
    if (ids.some((id) => !isValidId(id))) {
      ElMessage.warning('门店 ID 必须为纯数字，多个用逗号分隔')
      return
    }
    storeIds = ids.map((id) => toPayloadId(id))
  }
  const payload: HandoverPayload = {
    mode: handoverForm.mode,
    fromSalesmanId: toPayloadId(handoverForm.fromSalesmanId),
    toSalesmanId: toPayloadId(handoverForm.toSalesmanId),
    remark: handoverForm.remark.trim() || undefined
  }
  if (storeIds) {
    payload.storeIds = storeIds
  }
  handoverSubmitting.value = true
  try {
    const result = await handoverStores(payload)
    ElMessage.success(`交接完成：交接日志 ${idText(result.handoverLogId)}，迁移门店 ${result.transferCount} 家`)
    handoverVisible.value = false
    await fetchStores()
  } catch {
    // 后端返回 STORE_409_002 / STORE_422_001 / STORE_404_002 等由请求层提示
  } finally {
    handoverSubmitting.value = false
  }
}

const canAudit = computed(() => auth.hasRole([ROLE.SUPER_ADMIN, ROLE.ADMIN]))
const canHandover = computed(() => auth.hasRole([ROLE.SUPER_ADMIN, ROLE.SALES_MANAGER]))

onMounted(() => {
  void fetchStores()
  void loadSalesmen()
})
</script>

<template>
  <div>
    <div class="page-card">
      <div class="page-header">
        <div>
          <h2 class="page-title">门店管理</h2>
          <p class="page-subtitle">门店列表、详情、认证审核、业务员归属分配与离职/划转交接（对接真实 /api/v1/admin/customers 接口）</p>
        </div>
        <div class="header-actions">
          <el-button :icon="Refresh" :loading="loading" @click="fetchStores">刷新</el-button>
          <el-button v-if="canHandover" type="primary" @click="openHandover">离职 / 划转交接</el-button>
        </div>
      </div>

      <div class="filter-bar">
        <el-select v-model="filters.authStatus" placeholder="认证状态" clearable @change="fetchStores">
          <el-option label="待审核" value="PENDING" />
          <el-option label="已认证" value="APPROVED" />
          <el-option label="已驳回" value="REJECTED" />
        </el-select>
        <el-select v-model="filters.provinceCode" placeholder="省份" clearable filterable>
          <el-option v-for="p in provinceOptions" :key="p.code" :label="`${p.name}（${p.code}）`" :value="p.code" />
        </el-select>
        <el-select v-model="filters.cityCode" placeholder="城市（先选省份）" clearable filterable :disabled="!filters.provinceCode">
          <el-option v-for="c in cityOptions" :key="c.code" :label="c.name" :value="c.code" />
        </el-select>
        <el-select
          v-model="filters.salesmanId"
          filterable
          clearable
          placeholder="归属业务员（可搜索）"
          style="width: 250px"
        >
          <el-option
            v-for="s in salesmen"
            :key="String(s.userId)"
            :label="salesmanOptionLabel(s)"
            :value="String(s.userId)"
          />
        </el-select>
        <el-input v-model="filters.keyword" placeholder="门店名称 / 编号" clearable maxlength="64" @keyup.enter="fetchStores">
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-switch v-model="filters.publicSeaOnly" active-text="仅看公海（未分配业务员）" />
        <el-button type="primary" @click="fetchStores">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </div>

      <el-table v-loading="loading" :data="pagedStores" border stripe row-key="id" empty-text="暂无符合条件的门店">
        <el-table-column label="门店" min-width="200">
          <template #default="{ row }">
            <div class="store-name">{{ row.storeName }}</div>
            <div class="muted">{{ row.storeNo }}</div>
          </template>
        </el-table-column>
        <el-table-column label="联系人 / 电话" min-width="160">
          <template #default="{ row }">
            <div>{{ text(row.contactName) }}</div>
            <div class="muted">{{ text(row.contactPhone) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="地区 / 地址" min-width="220">
          <template #default="{ row }">
            <div>{{ provinceLabel(row.provinceCode) }} / {{ cityLabel(row.provinceCode, row.cityCode) }}</div>
            <div class="muted">{{ row.address }}</div>
          </template>
        </el-table-column>
        <el-table-column label="认证状态" width="110" align="center">
          <template #default="{ row }">
            <el-tag :type="authTagType(row.authStatus)" size="small">{{ authLabel(row.authStatus) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="归属业务员" width="140" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.salesmanId === null || row.salesmanId === undefined" type="info" size="small">公海</el-tag>
            <span v-else>{{ salesmanLabel(row.salesmanId) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="营业状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'" size="small">{{ storeStatusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="最近下单 / 绑定时间" min-width="170">
          <template #default="{ row }">
            <div class="muted">下单：{{ text(row.lastOrderAt) }}</div>
            <div class="muted">绑定：{{ text(row.bindTime) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="220" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
            <el-button v-if="row.authStatus === 'PENDING' && canAudit" link type="warning" @click="openAudit(row)">
              认证审核
            </el-button>
            <el-button
              v-if="row.salesmanId === null || row.salesmanId === undefined"
              link
              type="primary"
              @click="openAssign(row)"
            >
              分配业务员
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pagination-bar">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="pageSize"
          :total="filteredStores.length"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next"
          background
        />
      </div>
    </div>

    <!-- 门店详情抽屉 -->
    <el-drawer v-model="detailVisible" title="门店详情" size="600px">
      <div v-loading="detailLoading">
        <template v-if="detailStore">
          <el-descriptions :column="2" border>
            <el-descriptions-item label="门店名称">{{ detailStore.storeName }}</el-descriptions-item>
            <el-descriptions-item label="门店编号">{{ detailStore.storeNo }}</el-descriptions-item>
            <el-descriptions-item label="认证状态">
              <el-tag :type="authTagType(detailStore.authStatus)" size="small">{{ authLabel(detailStore.authStatus) }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="营业状态">{{ storeStatusLabel(detailStore.status) }}</el-descriptions-item>
            <el-descriptions-item label="负责人用户 ID">{{ idText(detailStore.ownerUserId) }}</el-descriptions-item>
            <el-descriptions-item label="客户等级">{{ text(detailStore.customerLevel) }}</el-descriptions-item>
            <el-descriptions-item label="联系人">{{ text(detailStore.contactName) }}</el-descriptions-item>
            <el-descriptions-item label="联系电话">{{ text(detailStore.contactPhone) }}</el-descriptions-item>
            <el-descriptions-item label="省 / 市">
              {{ provinceLabel(detailStore.provinceCode) }} / {{ cityLabel(detailStore.provinceCode, detailStore.cityCode) }}
            </el-descriptions-item>
            <el-descriptions-item label="区县">
              {{ text(detailStore.districtName || detailStore.districtCode) }}
            </el-descriptions-item>
            <el-descriptions-item label="详细地址" :span="2">{{ detailStore.address }}</el-descriptions-item>
            <el-descriptions-item label="坐标（gcj02）" :span="2">
              经度 {{ text(detailStore.lng) }} / 纬度 {{ text(detailStore.lat) }}（{{ text(detailStore.coordinateSystem) }}）
            </el-descriptions-item>
            <el-descriptions-item label="批发价可见">
              {{ detailStore.wholesalePriceVisible ? '是' : '否' }}
            </el-descriptions-item>
            <el-descriptions-item label="归属业务员">
              {{ detailStore.salesmanId === null || detailStore.salesmanId === undefined ? '公海' : salesmanLabel(detailStore.salesmanId) }}
            </el-descriptions-item>
            <el-descriptions-item label="备注" :span="2">{{ text(detailStore.remark) }}</el-descriptions-item>
          </el-descriptions>

          <h4 class="section-label">门头照 / 营业执照预览</h4>
          <div class="image-row">
            <div class="image-box">
              <div class="muted">门头照</div>
              <SecureImage
                v-if="detailStore.storefrontUrl"
                :src="detailStore.storefrontUrl"
                :alt="`${detailStore.storeName} 门头照`"
                class="preview-img"
              />
              <div v-else class="img-empty">未上传门头照</div>
            </div>
            <div class="image-box">
              <div class="muted">营业执照</div>
              <SecureImage
                v-if="detailStore.licenseUrl"
                :src="detailStore.licenseUrl"
                :alt="`${detailStore.storeName} 营业执照`"
                class="preview-img"
              />
              <div v-else class="img-empty">未上传营业执照</div>
            </div>
          </div>

          <h4 class="section-label">归属历史与认证时间线（门店快照字段）</h4>
          <el-timeline>
            <el-timeline-item :timestamp="text(detailStore.createTime)" type="primary">门店入驻建档</el-timeline-item>
            <el-timeline-item v-if="detailStore.authTime" :timestamp="detailStore.authTime" :type="detailStore.authStatus === 'APPROVED' ? 'success' : 'danger'">
              认证审核：{{ authLabel(detailStore.authStatus) }}<span v-if="detailStore.authRemark">（{{ detailStore.authRemark }}）</span>
            </el-timeline-item>
            <el-timeline-item v-if="detailStore.bindTime" :timestamp="detailStore.bindTime" type="warning">
              归属业务员绑定：{{ salesmanLabel(detailStore.salesmanId) }}
            </el-timeline-item>
            <el-timeline-item v-if="detailStore.lastOrderAt" :timestamp="detailStore.lastOrderAt">最近一次下单</el-timeline-item>
          </el-timeline>
        </template>
      </div>
    </el-drawer>

    <!-- 认证审核弹窗 -->
    <el-dialog v-model="auditVisible" title="门店认证审核" width="480px" destroy-on-close>
      <el-alert v-if="auditTarget" :title="`${auditTarget.storeName}（${auditTarget.storeNo}）当前状态：${authLabel(auditTarget.authStatus)}`" type="info" :closable="false" show-icon class="dialog-alert" />
      <el-form ref="auditFormRef" :model="auditForm" :rules="auditRules" label-width="90px">
        <el-form-item label="审核结论" prop="decision">
          <el-radio-group v-model="auditForm.decision">
            <el-radio value="APPROVED">通过（APPROVED）</el-radio>
            <el-radio value="REJECTED">驳回（REJECTED）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="审核备注">
          <el-input v-model="auditForm.remark" type="textarea" :rows="3" maxlength="255" show-word-limit placeholder="可选，最多 255 字" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="auditVisible = false">取消</el-button>
        <el-button type="primary" :loading="auditSubmitting" @click="submitAudit">提交审核</el-button>
      </template>
    </el-dialog>

    <!-- 分配业务员弹窗 -->
    <el-dialog v-model="assignVisible" title="分配归属业务员" width="480px" destroy-on-close>
      <el-alert v-if="assignTarget" :title="`门店：${assignTarget.storeName}（${provinceLabel(assignTarget.provinceCode)} / ${cityLabel(assignTarget.provinceCode, assignTarget.cityCode)}）`" type="info" :closable="false" show-icon class="dialog-alert" />
      <el-alert title="仅公海门店（未分配业务员）可分配；目标业务员须具备 SALESMAN 角色且区域覆盖门店省市，跨区域时后端返回 409 STORE_409_002。" type="warning" :closable="false" show-icon class="dialog-alert" />
      <el-form ref="assignFormRef" :model="assignForm" :rules="assignRules" label-width="110px">
        <el-form-item label="归属业务员" prop="salesmanId">
          <el-select
            v-model="assignForm.salesmanId"
            filterable
            clearable
            placeholder="搜索选择业务员（姓名 / 手机号 / 区域）"
            style="width: 100%"
          >
            <el-option
              v-for="s in salesmen"
              :key="String(s.userId)"
              :label="salesmanOptionLabel(s)"
              :value="String(s.userId)"
            />
          </el-select>
          <div class="field-hint">
            仅列出启用且具备 SALESMAN 角色的业务员（手机号脱敏）；选项后为负责区域编码（* 表示全部，空=无覆盖），跨区域将被后端拒绝（409 STORE_409_002）。
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="assignVisible = false">取消</el-button>
        <el-button type="primary" :loading="assignSubmitting" @click="submitAssign">确认分配</el-button>
      </template>
    </el-dialog>

    <!-- 离职/划转交接弹窗 -->
    <el-dialog v-model="handoverVisible" title="离职 / 部分门店划转交接" width="560px" destroy-on-close>
      <el-form ref="handoverFormRef" :model="handoverForm" :rules="handoverRules" label-width="130px">
        <el-form-item label="交接模式">
          <el-radio-group v-model="handoverForm.mode">
            <el-radio value="RESIGNATION">RESIGNATION（整人离职交接）</el-radio>
            <el-radio value="PARTIAL_STORE_TRANSFER">PARTIAL_STORE_TRANSFER（部分门店划转）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-alert
          v-if="handoverForm.mode === 'RESIGNATION'"
          title="离职模式将迁移整条推广组织树并停用原业务员节点！将交接原业务员名下全部门店，且不得仍有未划转门店。"
          type="error"
          :closable="false"
          show-icon
          class="dialog-alert"
        />
        <el-alert
          v-else
          title="部分门店划转仅迁移门店归属，不迁移组织树、不停用业务员节点；必须填写具体门店 ID。"
          type="warning"
          :closable="false"
          show-icon
          class="dialog-alert"
        />
        <el-form-item label="原业务员" prop="fromSalesmanId">
          <el-select
            v-model="handoverForm.fromSalesmanId"
            filterable
            clearable
            placeholder="搜索选择原业务员（姓名 / 手机号 / 区域）"
            style="width: 100%"
          >
            <el-option
              v-for="s in salesmen"
              :key="String(s.userId)"
              :label="salesmanOptionLabel(s)"
              :value="String(s.userId)"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="接收业务员" prop="toSalesmanId">
          <el-select
            v-model="handoverForm.toSalesmanId"
            filterable
            clearable
            placeholder="搜索选择接收业务员（姓名 / 手机号 / 区域）"
            style="width: 100%"
          >
            <el-option
              v-for="s in salesmen"
              :key="String(s.userId)"
              :label="salesmanOptionLabel(s)"
              :value="String(s.userId)"
            />
          </el-select>
          <div class="field-hint">下拉仅列出启用且具备 SALESMAN 角色的业务员；选项后展示脱敏手机号与负责区域编码。</div>
        </el-form-item>
        <el-form-item v-if="handoverForm.mode === 'PARTIAL_STORE_TRANSFER'" label="划转门店 ID">
          <el-input
            v-model="handoverForm.storeIdsText"
            type="textarea"
            :rows="3"
            placeholder="多个门店 ID 用英文逗号分隔，例如：9201,9202"
          />
          <div class="field-hint">部分划转必填；对应后端 HandoverRequest.storeIds。</div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="handoverForm.remark" type="textarea" :rows="2" maxlength="255" show-word-limit placeholder="可选" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="handoverVisible = false">取消</el-button>
        <el-button type="primary" :loading="handoverSubmitting" @click="submitHandover">确认交接</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.header-actions {
  display: flex;
  gap: 10px;
}

.store-name {
  font-weight: 600;
  color: var(--color-text-primary);
}

.section-label {
  margin: 20px 0 10px;
  font-size: var(--font-size-base);
  font-weight: 600;
}

.image-row {
  display: flex;
  gap: 16px;
}

.image-box {
  flex: 1;
  min-width: 0;
}

.preview-img {
  margin-top: 6px;
  width: 100%;
  height: 160px;
  border-radius: var(--radius-sm);
  border: 1px solid var(--color-border);
  background: var(--color-bg-page);
}

.img-error,
.img-empty {
  height: 160px;
  margin-top: 6px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: var(--radius-sm);
  border: 1px dashed var(--color-border);
  color: var(--color-text-secondary);
  font-size: var(--font-size-sm);
  background: var(--color-bg-page);
}

.dialog-alert {
  margin-bottom: 14px;
}
</style>
