<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { confirmAction } from '@/utils/confirm'
import type { FormInstance, FormRules } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { batchDeleteAreaRules, createAreaRule, listAreaRules } from '@/api/products'
import type { AreaRuleCreatePayload, AreaRuleType, AreaRuleVo, AreaTargetType } from '@/types/product'
import { CITIES, PROVINCES, cityLabel, provinceLabel } from '@/utils/regions'
import { isValidId, text, toPayloadId } from '@/utils/format'

const loading = ref(false)
const rows = ref<AreaRuleVo[]>([])
const selectedRows = ref<AreaRuleVo[]>([])

const filters = reactive({
  targetType: '',
  targetId: ''
})

async function fetchList(): Promise<void> {
  loading.value = true
  try {
    const query: { targetType?: string; targetId?: string | number } = {}
    if (filters.targetType) {
      query.targetType = filters.targetType
    }
    if (filters.targetId.trim() && isValidId(filters.targetId)) {
      query.targetId = toPayloadId(filters.targetId)
    }
    rows.value = await listAreaRules(query)
  } catch {
    // 请求层已提示
  } finally {
    loading.value = false
  }
}

function resetFilters(): void {
  filters.targetType = ''
  filters.targetId = ''
  void fetchList()
}

function provinceText(code: string | null): string {
  return code ? provinceLabel(code) : '全国'
}

function cityText(row: AreaRuleVo): string {
  if (!row.cityCode) {
    return '全省通配'
  }
  return cityLabel(row.provinceCode, row.cityCode)
}

const dialogVisible = ref(false)
const submitting = ref(false)
const formRef = ref<FormInstance>()
const form = reactive({
  targetType: 'SKU' as AreaTargetType,
  targetId: '',
  ruleType: 'DENY' as AreaRuleType,
  provinceCode: '',
  cityCode: ''
})

const rules: FormRules = {
  targetId: [
    { required: true, message: '请输入目标 SKU/SPU 的 ID', trigger: 'blur' },
    {
      validator: (_rule: unknown, value: string, callback: (error?: Error) => void) => {
        if (!value || isValidId(value)) callback()
        else callback(new Error('目标 ID 必须为纯数字'))
      },
      trigger: 'blur'
    }
  ],
  ruleType: [{ required: true, message: '请选择规则类型', trigger: 'change' }]
}

function handleProvinceChange(): void {
  form.cityCode = ''
}

const dialogCities = computed(() => (form.provinceCode ? CITIES[form.provinceCode] ?? [] : []))

function isValidRegionCode(value: string): boolean {
  return /^\d{6}$/.test(value)
}

function openCreate(): void {
  form.targetType = 'SKU'
  form.targetId = ''
  form.ruleType = 'DENY'
  form.provinceCode = ''
  form.cityCode = ''
  dialogVisible.value = true
}

async function submitForm(): Promise<void> {
  if (!formRef.value) {
    return
  }
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  const provinceRaw = form.provinceCode.trim()
  const cityRaw = form.cityCode.trim()
  if (provinceRaw && !isValidRegionCode(provinceRaw)) {
    ElMessage.warning('省份编码必须为 6 位数字行政区划代码')
    return
  }
  if (cityRaw && !isValidRegionCode(cityRaw)) {
    ElMessage.warning('城市编码必须为 6 位数字行政区划代码')
    return
  }
  const payload: AreaRuleCreatePayload = {
    targetType: form.targetType,
    targetId: toPayloadId(form.targetId),
    ruleType: form.ruleType,
    provinceCode: form.provinceCode || undefined,
    cityCode: form.cityCode || undefined
  }
  submitting.value = true
  try {
    await createAreaRule(payload)
    ElMessage.success('区域限售规则已创建')
    dialogVisible.value = false
    await fetchList()
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

async function handleBatchDelete(): Promise<void> {
  if (selectedRows.value.length === 0) {
    ElMessage.warning('请先勾选要删除的规则')
    return
  }
  if (!(await confirmAction(`确认删除选中的 ${selectedRows.value.length} 条区域限售规则？`, '批量删除'))) {
    return
  }
  try {
    const result = await batchDeleteAreaRules(selectedRows.value.map((row) => row.id))
    ElMessage.success(`已删除 ${result.deleted} 条规则`)
    selectedRows.value = []
    await fetchList()
  } catch {
    // 请求层已提示
  }
}

function handleSelectionChange(selection: AreaRuleVo[]): void {
  selectedRows.value = selection
}

onMounted(() => {
  void fetchList()
})
</script>

<template>
  <div class="page-card">
    <div class="page-header">
      <div>
        <h2 class="page-title">区域限售规则（防串货）</h2>
        <p class="page-subtitle">SKU/SPU 维度 ALLOW（白名单）/ DENY（黑名单，优先）规则；省为空=全国，市为空=全省通配</p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" :loading="loading" @click="fetchList">刷新</el-button>
        <el-button type="danger" plain :disabled="selectedRows.length === 0" @click="handleBatchDelete">
          批量删除（{{ selectedRows.length }}）
        </el-button>
        <el-button type="primary" :icon="Plus" @click="openCreate">新增规则</el-button>
      </div>
    </div>

    <div class="filter-bar">
      <el-select v-model="filters.targetType" placeholder="作用对象" clearable @change="fetchList">
        <el-option label="SKU" value="SKU" />
        <el-option label="SPU" value="SPU" />
      </el-select>
      <el-input v-model="filters.targetId" placeholder="目标 ID" clearable maxlength="32" @keyup.enter="fetchList" />
      <el-button type="primary" @click="fetchList">查询</el-button>
      <el-button @click="resetFilters">重置</el-button>
    </div>

    <el-table v-loading="loading" :data="rows" border stripe row-key="id" empty-text="暂无区域规则" @selection-change="handleSelectionChange">
      <el-table-column type="selection" width="48" />
      <el-table-column label="作用对象" width="150">
        <template #default="{ row }">
          <el-tag size="small" effect="plain">{{ row.targetType }}</el-tag>
          <span class="target-id">{{ text(row.targetId) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="规则类型" width="110" align="center">
        <template #default="{ row }">
          <el-tag :type="row.ruleType === 'DENY' ? 'danger' : 'success'" size="small">{{ row.ruleType }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="省份" min-width="140">
        <template #default="{ row }">{{ provinceText(row.provinceCode) }}</template>
      </el-table-column>
      <el-table-column label="城市" min-width="140">
        <template #default="{ row }">{{ cityText(row) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">{{ row.status === 1 ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="创建时间" width="170">
        <template #default="{ row }">{{ text(row.createTime) }}</template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" title="新增区域限售规则" width="520px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="作用对象">
          <el-radio-group v-model="form.targetType">
            <el-radio value="SKU">SKU</el-radio>
            <el-radio value="SPU">SPU</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="目标 ID" prop="targetId">
          <el-input v-model="form.targetId" placeholder="SKU 或 SPU 的 ID（纯数字）" maxlength="32" />
        </el-form-item>
        <el-form-item label="规则类型" prop="ruleType">
          <el-radio-group v-model="form.ruleType">
            <el-radio value="DENY">DENY（黑名单，禁止销售）</el-radio>
            <el-radio value="ALLOW">ALLOW（白名单，仅允许）</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="省份">
          <el-select
            v-model="form.provinceCode"
            placeholder="全国（不限制省份）；可搜索或输入 6 位省码"
            clearable
            filterable
            allow-create
            default-first-option
            style="width: 100%"
            @change="handleProvinceChange"
          >
            <el-option v-for="p in PROVINCES" :key="p.code" :label="`${p.name}（${p.code}）`" :value="p.code" />
          </el-select>
        </el-form-item>
        <el-form-item label="城市">
          <el-select
            v-model="form.cityCode"
            :placeholder="form.provinceCode ? '全省通配（不限城市）；可搜索或输入 6 位市码' : '请先选择省份'"
            :disabled="!form.provinceCode"
            clearable
            filterable
            allow-create
            default-first-option
            style="width: 100%"
          >
            <el-option v-for="c in dialogCities" :key="c.code" :label="`${c.name}（${c.code}）`" :value="c.code" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.header-actions {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}

.target-id {
  margin-left: 6px;
  font-weight: 600;
}
</style>
