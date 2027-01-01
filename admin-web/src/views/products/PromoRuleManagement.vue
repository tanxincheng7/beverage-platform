<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { confirmAction } from '@/utils/confirm'
import type { FormInstance, FormRules } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import {
  batchDeletePromoRules,
  createPromoRule,
  listPromoRules,
  updatePromoRule
} from '@/api/products'
import type { PromoRuleSavePayload, PromoRuleStatus, PromoRuleType, PromoRuleVo } from '@/types/product'
import { idText, isValidId, isValidMoney, money, text, toPayloadId } from '@/utils/format'

const loading = ref(false)
const rows = ref<PromoRuleVo[]>([])
const selectedRows = ref<PromoRuleVo[]>([])

async function fetchList(): Promise<void> {
  loading.value = true
  try {
    rows.value = await listPromoRules()
  } catch {
    // 请求层已提示
  } finally {
    loading.value = false
  }
}

const dialogVisible = ref(false)
const submitting = ref(false)
const editing = ref<PromoRuleVo | null>(null)
const formRef = ref<FormInstance>()
const form = reactive<{
  name: string
  ruleType: PromoRuleType
  mainSkuId: string
  giftSkuId: string
  thresholdQty: number | null
  thresholdAmount: string
  giftQty: number
  stackable: boolean
  maxGiftQty: number | null
  startTime: string
  endTime: string
  priority: number
  status: PromoRuleStatus
  remark: string
}>({
  name: '',
  ruleType: 'BUY_X_GIFT_Y',
  mainSkuId: '',
  giftSkuId: '',
  thresholdQty: 1,
  thresholdAmount: '',
  giftQty: 1,
  stackable: true,
  maxGiftQty: null,
  startTime: '',
  endTime: '',
  priority: 0,
  status: 'ENABLED',
  remark: ''
})

const rules: FormRules = {
  name: [{ required: true, message: '请输入规则名称', trigger: 'blur' }],
  giftSkuId: [
    { required: true, message: '请输入赠品 SKU ID', trigger: 'blur' },
    {
      validator: (_rule: unknown, value: string, callback: (error?: Error) => void) => {
        if (!value || isValidId(value)) callback()
        else callback(new Error('赠品 SKU ID 必须为纯数字'))
      },
      trigger: 'blur'
    }
  ]
}

function openCreate(): void {
  editing.value = null
  form.name = ''
  form.ruleType = 'BUY_X_GIFT_Y'
  form.mainSkuId = ''
  form.giftSkuId = ''
  form.thresholdQty = 1
  form.thresholdAmount = ''
  form.giftQty = 1
  form.stackable = true
  form.maxGiftQty = null
  form.startTime = ''
  form.endTime = ''
  form.priority = 0
  form.status = 'ENABLED'
  form.remark = ''
  dialogVisible.value = true
}

function openEdit(row: PromoRuleVo): void {
  editing.value = row
  form.name = row.name
  form.ruleType = row.ruleType
  form.mainSkuId = row.mainSkuId === null || row.mainSkuId === undefined ? '' : String(row.mainSkuId)
  form.giftSkuId = String(row.giftSkuId)
  form.thresholdQty = row.thresholdQty ?? null
  form.thresholdAmount = row.thresholdAmount ?? ''
  form.giftQty = row.giftQty ?? 1
  form.stackable = row.stackable
  form.maxGiftQty = row.maxGiftQty ?? null
  form.startTime = row.startTime ?? ''
  form.endTime = row.endTime ?? ''
  form.priority = row.priority ?? 0
  form.status = row.status
  form.remark = row.remark ?? ''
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
  if (form.mainSkuId.trim() && !isValidId(form.mainSkuId)) {
    ElMessage.warning('主品 SKU ID 必须为纯数字（留空表示适用全部主品）')
    return
  }
  if (form.mainSkuId.trim() && form.mainSkuId.trim() === form.giftSkuId.trim()) {
    ElMessage.warning('赠品 SKU 不能与主品 SKU 相同')
    return
  }
  if (!form.giftQty || form.giftQty < 1) {
    ElMessage.warning('赠送数量 giftQty 必须 ≥ 1')
    return
  }
  if (form.maxGiftQty !== null && form.maxGiftQty !== undefined && form.maxGiftQty < 1) {
    ElMessage.warning('单次赠送上限 maxGiftQty 必须 ≥ 1（留空表示不限制）')
    return
  }
  if (form.startTime && form.endTime && form.startTime > form.endTime) {
    ElMessage.warning('生效开始时间不得晚于结束时间')
    return
  }
  let thresholdQty: number | null = null
  let thresholdAmount: string | null = null
  if (form.ruleType === 'BUY_X_GIFT_Y') {
    if (!form.thresholdQty || form.thresholdQty < 1) {
      ElMessage.warning('买 X 送 Y 规则的 thresholdQty 必须 ≥ 1')
      return
    }
    thresholdQty = form.thresholdQty
  } else {
    if (!isValidMoney(form.thresholdAmount, false)) {
      ElMessage.warning('满额送规则的 thresholdAmount 必须为大于 0 且最多两位小数的字符串金额')
      return
    }
    thresholdAmount = form.thresholdAmount.trim()
  }
  const payload: PromoRuleSavePayload = {
    name: form.name.trim(),
    ruleType: form.ruleType,
    mainSkuId: form.mainSkuId.trim() ? toPayloadId(form.mainSkuId) : null,
    giftSkuId: toPayloadId(form.giftSkuId),
    thresholdQty,
    thresholdAmount,
    giftQty: form.giftQty,
    stackable: form.stackable,
    maxGiftQty: form.maxGiftQty ?? null,
    startTime: form.startTime || null,
    endTime: form.endTime || null,
    priority: form.priority,
    status: form.status,
    remark: form.remark.trim() || undefined
  }
  submitting.value = true
  try {
    if (editing.value) {
      await updatePromoRule(editing.value.id, payload)
      ElMessage.success('买赠/满赠规则已更新')
    } else {
      await createPromoRule(payload)
      ElMessage.success('买赠/满赠规则已创建')
    }
    dialogVisible.value = false
    await fetchList()
  } catch {
    // 请求层已提示（如 422 PRODUCT_422_005）
  } finally {
    submitting.value = false
  }
}

async function handleBatchDelete(): Promise<void> {
  if (selectedRows.value.length === 0) {
    ElMessage.warning('请先勾选要删除的规则')
    return
  }
  if (!(await confirmAction(`确认删除选中的 ${selectedRows.value.length} 条买赠/满赠规则？`, '批量删除'))) {
    return
  }
  try {
    const result = await batchDeletePromoRules(selectedRows.value.map((row) => row.id))
    ElMessage.success(`已删除 ${result.deleted} 条规则`)
    selectedRows.value = []
    await fetchList()
  } catch {
    // 请求层已提示
  }
}

function handleSelectionChange(selection: PromoRuleVo[]): void {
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
        <h2 class="page-title">买赠 / 满赠规则</h2>
        <p class="page-subtitle">BUY_X_GIFT_Y（买 X 送 Y）与 FULL_AMOUNT_GIFT（满额送），支持叠加开关、赠送上限与生效时间窗</p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" :loading="loading" @click="fetchList">刷新</el-button>
        <el-button type="danger" plain :disabled="selectedRows.length === 0" @click="handleBatchDelete">
          批量删除（{{ selectedRows.length }}）
        </el-button>
        <el-button type="primary" :icon="Plus" @click="openCreate">新增规则</el-button>
      </div>
    </div>

    <el-table v-loading="loading" :data="rows" border stripe row-key="id" empty-text="暂无买赠/满赠规则" @selection-change="handleSelectionChange">
      <el-table-column type="selection" width="48" />
      <el-table-column prop="name" label="规则名称" min-width="150" />
      <el-table-column label="规则类型" width="150" align="center">
        <template #default="{ row }">
          <el-tag :type="row.ruleType === 'BUY_X_GIFT_Y' ? 'primary' : 'success'" size="small">{{ row.ruleType }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="主品 / 赠品 SKU" min-width="180">
        <template #default="{ row }">
          <div>主品：{{ row.mainSkuId === null || row.mainSkuId === undefined ? '全部主品' : idText(row.mainSkuId) }}</div>
          <div class="muted">赠品：{{ idText(row.giftSkuId) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="门槛 / 赠送" min-width="170">
        <template #default="{ row }">
          <div v-if="row.ruleType === 'BUY_X_GIFT_Y'">买满 {{ text(row.thresholdQty) }} 箱</div>
          <div v-else>满 {{ money(row.thresholdAmount) }} 元</div>
          <div class="muted">送 {{ text(row.giftQty) }} 箱 · 上限 {{ row.maxGiftQty === null || row.maxGiftQty === undefined ? '不限' : row.maxGiftQty }}</div>
        </template>
      </el-table-column>
      <el-table-column label="叠加 / 状态" width="140" align="center">
        <template #default="{ row }">
          <el-tag :type="row.stackable ? 'success' : 'info'" size="small">{{ row.stackable ? '可叠加' : '单档' }}</el-tag>
          <el-tag :type="row.status === 'ENABLED' ? 'success' : 'info'" size="small" class="tag-gap">
            {{ row.status === 'ENABLED' ? '启用' : '停用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="生效时间窗" min-width="220">
        <template #default="{ row }">
          <div class="muted">{{ text(row.startTime) }} ~ {{ text(row.endTime) }}</div>
        </template>
      </el-table-column>
      <el-table-column prop="priority" label="优先级" width="80" align="center" />
      <el-table-column label="操作" width="120" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editing ? '编辑买赠/满赠规则' : '新增买赠/满赠规则'" width="680px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <el-row :gutter="16">
          <el-col :span="14">
            <el-form-item label="规则名称" prop="name">
              <el-input v-model="form.name" maxlength="128" placeholder="如：买5送1" />
            </el-form-item>
          </el-col>
          <el-col :span="10">
            <el-form-item label="规则类型">
              <el-select v-model="form.ruleType" style="width: 100%">
                <el-option label="BUY_X_GIFT_Y（买 X 送 Y）" value="BUY_X_GIFT_Y" />
                <el-option label="FULL_AMOUNT_GIFT（满额送）" value="FULL_AMOUNT_GIFT" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="主品 SKU ID">
              <el-input v-model="form.mainSkuId" maxlength="32" placeholder="留空表示适用全部主品" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="赠品 SKU ID" prop="giftSkuId">
              <el-input v-model="form.giftSkuId" maxlength="32" placeholder="必填，纯数字" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row v-if="form.ruleType === 'BUY_X_GIFT_Y'" :gutter="16">
          <el-col :span="12">
            <el-form-item label="门槛箱数">
              <el-input-number v-model="form.thresholdQty" :min="1" :max="99999" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="赠送箱数">
              <el-input-number v-model="form.giftQty" :min="1" :max="99999" style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row v-else :gutter="16">
          <el-col :span="12">
            <el-form-item label="满额门槛">
              <el-input v-model="form.thresholdAmount" maxlength="20" placeholder="字符串金额，如 100.00" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="赠送箱数">
              <el-input-number v-model="form.giftQty" :min="1" :max="99999" style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="可叠加">
              <el-switch v-model="form.stackable" active-text="按档位叠加" inactive-text="仅满足最高一档" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="赠送上限">
              <el-input-number v-model="form.maxGiftQty" :min="1" :max="99999" :value-on-clear="null" placeholder="留空不限" style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="开始时间">
              <el-date-picker v-model="form.startTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="可选" clearable style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="结束时间">
              <el-date-picker v-model="form.endTime" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="可选" clearable style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="优先级">
              <el-input-number v-model="form.priority" :min="0" :max="99999" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="状态">
              <el-select v-model="form.status" style="width: 100%">
                <el-option label="启用 ENABLED" value="ENABLED" />
                <el-option label="停用 DISABLED" value="DISABLED" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="255" show-word-limit />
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

.tag-gap {
  margin-left: 6px;
}
</style>
