<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import {
  batchDeleteFreightTemplates,
  createFreightTemplate,
  listFreightTemplates,
  updateFreightTemplate
} from '@/api/warehouse'
import type { FreightTemplateSavePayload, FreightTemplateVo, RegionRule } from '@/types/warehouse'
import { confirmAction } from '@/utils/confirm'
import { isValidMoney, money, toPayloadId } from '@/utils/format'
import { CITIES, PROVINCES } from '@/utils/regions'
import { useAuthStore } from '@/stores/auth'
import { ROLE } from '@/types/auth'

const auth = useAuthStore()
const canWrite = computed(() => auth.hasRole([ROLE.SUPER_ADMIN, ROLE.ADMIN]))

const loading = ref(false)
const rows = ref<FreightTemplateVo[]>([])
const selectedRows = ref<FreightTemplateVo[]>([])

const CHARGE_LABELS: Record<string, string> = { FIXED: '固定运费', FREE: '免运费', BY_AMOUNT: '满额包邮' }

async function fetchList(): Promise<void> {
  loading.value = true
  try {
    rows.value = await listFreightTemplates()
  } catch {
    // 请求层已提示
  } finally {
    loading.value = false
  }
}

const dialogVisible = ref(false)
const submitting = ref(false)
const editing = ref<FreightTemplateVo | null>(null)
const formRef = ref<FormInstance>()
const form = reactive<{
  name: string
  chargeType: string
  baseFee: string
  freeThreshold: string
  status: number
  regionRules: Array<{ provinceCode: string; cityCode: string; fee: string }>
}>({
  name: '',
  chargeType: 'FIXED',
  baseFee: '',
  freeThreshold: '',
  status: 1,
  regionRules: []
})

const rules: FormRules = {
  name: [{ required: true, message: '请输入模板名称', trigger: 'blur' }],
  chargeType: [{ required: true, message: '请选择计费类型', trigger: 'change' }]
}

const showBaseFee = computed(() => form.chargeType === 'FIXED')
const showFreeThreshold = computed(() => form.chargeType === 'BY_AMOUNT')
const showRegionRules = computed(() => form.chargeType === 'FIXED')

function regionSummary(row: FreightTemplateVo): string {
  const rulesList = row.regionRules ?? []
  if (rulesList.length === 0) {
    return '—'
  }
  return rulesList
    .map((r) => `${r.provinceCode || '全国'}${r.cityCode ? '/' + r.cityCode : ''}: ${r.fee ?? '0.00'}`)
    .join('；')
}

function openCreate(): void {
  editing.value = null
  form.name = ''
  form.chargeType = 'FIXED'
  form.baseFee = ''
  form.freeThreshold = ''
  form.status = 1
  form.regionRules = []
  dialogVisible.value = true
}

function openEdit(row: FreightTemplateVo): void {
  editing.value = row
  form.name = row.name
  form.chargeType = row.chargeType
  form.baseFee = row.baseFee ?? ''
  form.freeThreshold = row.freeThreshold ?? ''
  form.status = row.status
  const list = Array.isArray(row.regionRules) ? row.regionRules : []
  form.regionRules = list.map((r) => ({
    provinceCode: r.provinceCode ?? '',
    cityCode: r.cityCode ?? '',
    fee: r.fee == null ? '' : String(r.fee)
  }))
  dialogVisible.value = true
}

function addRegionRule(): void {
  form.regionRules.push({ provinceCode: '', cityCode: '', fee: '' })
}

function removeRegionRule(index: number): void {
  form.regionRules.splice(index, 1)
}

function citiesOf(provinceCode: string): Array<{ code: string; name: string }> {
  return provinceCode ? CITIES[provinceCode] ?? [] : []
}

function handleRuleProvinceChange(index: number): void {
  const item = form.regionRules[index]
  if (item) {
    item.cityCode = ''
  }
}

async function submitForm(): Promise<void> {
  if (!formRef.value) {
    return
  }
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  const baseFeeRaw = form.baseFee.trim()
  if (form.chargeType === 'FIXED') {
    if (!baseFeeRaw || !isValidMoney(baseFeeRaw, true)) {
      ElMessage.warning('固定运费 baseFee 须为非负且最多两位小数的字符串金额')
      return
    }
  }
  const freeThresholdRaw = form.freeThreshold.trim()
  if (form.chargeType === 'BY_AMOUNT') {
    if (!freeThresholdRaw || !isValidMoney(freeThresholdRaw, false)) {
      ElMessage.warning('满额包邮门槛 freeThreshold 须为大于 0 且最多两位小数的字符串金额')
      return
    }
  }
  const regionRules: RegionRule[] = []
  if (form.chargeType === 'FIXED') {
    for (const item of form.regionRules) {
      if (!item.provinceCode && !item.cityCode && !item.fee) {
        continue
      }
      if (!item.provinceCode) {
        ElMessage.warning('区域运费规则必须选择省份')
        return
      }
      if (item.fee.trim() && !isValidMoney(item.fee, true)) {
        ElMessage.warning('区域运费 fee 须为非负且最多两位小数的字符串金额')
        return
      }
      regionRules.push({
        provinceCode: item.provinceCode,
        cityCode: item.cityCode || undefined,
        fee: item.fee.trim() || undefined
      })
    }
  }
  const payload: FreightTemplateSavePayload = {
    name: form.name.trim(),
    chargeType: form.chargeType,
    baseFee: form.chargeType === 'FIXED' ? baseFeeRaw : null,
    freeThreshold: form.chargeType === 'BY_AMOUNT' ? freeThresholdRaw : null,
    regionRules: form.chargeType === 'FIXED' ? regionRules : null,
    status: form.status
  }
  submitting.value = true
  try {
    if (editing.value) {
      await updateFreightTemplate(toPayloadId(editing.value.id), payload)
      ElMessage.success('运费模板已更新')
    } else {
      await createFreightTemplate(payload)
      ElMessage.success('运费模板已创建')
    }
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
    ElMessage.warning('请先勾选要删除的运费模板')
    return
  }
  if (!(await confirmAction(`确认删除选中的 ${selectedRows.value.length} 个运费模板？`, '批量删除'))) {
    return
  }
  try {
    const result = await batchDeleteFreightTemplates(selectedRows.value.map((r) => toPayloadId(r.id)))
    ElMessage.success(`已删除 ${result.deleted} 个模板`)
    selectedRows.value = []
    await fetchList()
  } catch {
    // 请求层已提示
  }
}

function handleSelectionChange(selection: FreightTemplateVo[]): void {
  selectedRows.value = selection
}

onMounted(() => {
  void fetchList()
})
</script>

<template>
  <div class="table-page">
    <div class="table-page__toolbar">
      <div class="muted">支持固定运费（可按省市配置区域运费）、免运费、满额包邮三类模板；金额均为字符串 BigDecimal。</div>
      <div class="toolbar-actions">
        <el-button :icon="Refresh" :loading="loading" @click="fetchList">刷新</el-button>
        <template v-if="canWrite">
          <el-button type="danger" plain :disabled="selectedRows.length === 0" @click="handleBatchDelete">
            批量删除（{{ selectedRows.length }}）
          </el-button>
          <el-button type="primary" :icon="Plus" @click="openCreate">新增运费模板</el-button>
        </template>
      </div>
    </div>

    <el-table v-loading="loading" :data="rows" border stripe row-key="id" empty-text="暂无运费模板" @selection-change="handleSelectionChange">
      <el-table-column v-if="canWrite" type="selection" width="46" />
      <el-table-column prop="name" label="模板名称" min-width="160" />
      <el-table-column label="计费类型" width="120" align="center">
        <template #default="{ row }">
          <span class="badge" :class="row.chargeType === 'FREE' ? 'badge--done' : 'badge--info'">
            {{ CHARGE_LABELS[row.chargeType] ?? row.chargeType }}
          </span>
        </template>
      </el-table-column>
      <el-table-column label="基础运费" width="110" align="right" class-name="col-money">
        <template #default="{ row }">{{ money(row.baseFee) }}</template>
      </el-table-column>
      <el-table-column label="包邮门槛" width="110" align="right" class-name="col-money">
        <template #default="{ row }">{{ money(row.freeThreshold) }}</template>
      </el-table-column>
      <el-table-column label="区域运费规则" min-width="240">
        <template #default="{ row }">{{ regionSummary(row) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <span class="badge" :class="row.status === 1 ? 'badge--done' : 'badge--void'">{{ row.status === 1 ? '启用' : '停用' }}</span>
        </template>
      </el-table-column>
      <el-table-column v-if="canWrite" label="操作" width="100" fixed="right" class-name="col-op">
        <template #default="{ row }">
          <el-button text type="primary" @click="openEdit(row)">编辑</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editing ? '编辑运费模板' : '新增运费模板'" width="720px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <div class="form-grid">
          <el-form-item label="模板名称" prop="name">
            <el-input v-model="form.name" maxlength="128" />
          </el-form-item>
          <el-form-item label="计费类型" prop="chargeType">
            <el-select v-model="form.chargeType" style="width: 100%">
              <el-option label="固定运费 FIXED" value="FIXED" />
              <el-option label="免运费 FREE" value="FREE" />
              <el-option label="满额包邮 BY_AMOUNT" value="BY_AMOUNT" />
            </el-select>
          </el-form-item>
          <el-form-item v-if="showBaseFee" label="基础运费">
            <el-input v-model="form.baseFee" maxlength="20" placeholder="如 10.00" />
          </el-form-item>
          <el-form-item v-if="showFreeThreshold" label="包邮门槛">
            <el-input v-model="form.freeThreshold" maxlength="20" placeholder="满该金额包邮，如 500.00" />
          </el-form-item>
          <el-form-item label="启用">
            <el-switch v-model="form.status" :active-value="1" :inactive-value="0" />
          </el-form-item>
        </div>

        <div v-if="showRegionRules">
          <div class="rule-head">
            <span class="section-title-inline">区域运费规则（可选）</span>
            <el-button text type="primary" :icon="Plus" @click="addRegionRule">添加区域规则</el-button>
          </div>
          <div v-for="(rule, index) in form.regionRules" :key="index" class="rule-row">
            <el-select v-model="rule.provinceCode" placeholder="省份" filterable allow-create default-first-option @change="handleRuleProvinceChange(index)">
              <el-option v-for="p in PROVINCES" :key="p.code" :label="`${p.name}（${p.code}）`" :value="p.code" />
            </el-select>
            <el-select v-model="rule.cityCode" :disabled="!rule.provinceCode" placeholder="全省通配" clearable filterable allow-create default-first-option>
              <el-option v-for="c in citiesOf(rule.provinceCode)" :key="c.code" :label="`${c.name}（${c.code}）`" :value="c.code" />
            </el-select>
            <el-input v-model="rule.fee" placeholder="运费，如 15.00" maxlength="20" />
            <el-button text type="danger" @click="removeRegionRule(index)">删除</el-button>
          </div>
          <div v-if="form.regionRules.length === 0" class="muted">未配置区域规则时使用基础运费。</div>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.toolbar-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.rule-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}

.section-title-inline {
  font-size: var(--fs-13);
  font-weight: 600;
  color: var(--text-2);
}

.rule-row {
  display: grid;
  grid-template-columns: 1.2fr 1.2fr 1fr auto;
  gap: 8px;
  margin-bottom: 8px;
}
</style>
