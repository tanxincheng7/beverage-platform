<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { confirmAction } from '@/utils/confirm'
import type { FormInstance, FormRules } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import {
  batchDeleteSkus,
  createSku,
  listSpus,
  listSkus,
  updateSku
} from '@/api/products'
import type { ProductStatus, SkuAdminVo, SkuSavePayload, SpuVo } from '@/types/product'
import { isValidMoney, money, text, toPayloadId } from '@/utils/format'

const loading = ref(false)
const skus = ref<SkuAdminVo[]>([])
const spus = ref<SpuVo[]>([])
const selectedRows = ref<SkuAdminVo[]>([])

const filters = reactive({
  spuId: '',
  status: '',
  keyword: ''
})

const spuNameMap = computed(() => {
  const map = new Map<string, string>()
  spus.value.forEach((s) => map.set(String(s.id), `${s.name}（${s.spuCode}）`))
  return map
})

function spuName(spuId: string | number): string {
  return spuNameMap.value.get(String(spuId)) ?? `#${spuId}`
}

async function loadSpus(): Promise<void> {
  try {
    spus.value = await listSpus()
  } catch {
    // 请求层已提示
  }
}

async function fetchSkus(): Promise<void> {
  loading.value = true
  try {
    const query: { spuId?: string | number; status?: string; keyword?: string } = {}
    if (filters.spuId) {
      query.spuId = toPayloadId(filters.spuId)
    }
    if (filters.status) {
      query.status = filters.status
    }
    if (filters.keyword.trim()) {
      query.keyword = filters.keyword.trim()
    }
    skus.value = await listSkus(query)
  } catch {
    // 请求层已提示
  } finally {
    loading.value = false
  }
}

function resetFilters(): void {
  filters.spuId = ''
  filters.status = ''
  filters.keyword = ''
  void fetchSkus()
}

const dialogVisible = ref(false)
const submitting = ref(false)
const editing = ref<SkuAdminVo | null>(null)
const formRef = ref<FormInstance>()
const form = reactive({
  spuId: '',
  skuCode: '',
  name: '',
  flavor: '',
  spec: '',
  boxQty: 1,
  basePrice: '',
  moq: 1,
  mixGroup: '',
  weight: '',
  sort: 0,
  status: 'OFF_SHELF' as ProductStatus,
  isGiftOnly: 0
})

const rules: FormRules = {
  spuId: [{ required: true, message: '请选择所属 SPU', trigger: 'change' }],
  skuCode: [{ required: true, message: '请输入 SKU 编码', trigger: 'blur' }],
  name: [{ required: true, message: '请输入 SKU 名称', trigger: 'blur' }],
  basePrice: [
    { required: true, message: '请输入基础价（字符串金额）', trigger: 'blur' },
    {
      validator: (_rule: unknown, value: string, callback: (error?: Error) => void) => {
        if (!value || isValidMoney(value, true)) {
          callback()
        } else {
          callback(new Error('基础价须为非负数且最多两位小数'))
        }
      },
      trigger: 'blur'
    }
  ]
}

function openCreate(): void {
  editing.value = null
  form.spuId = ''
  form.skuCode = ''
  form.name = ''
  form.flavor = ''
  form.spec = ''
  form.boxQty = 1
  form.basePrice = ''
  form.moq = 1
  form.mixGroup = ''
  form.weight = ''
  form.sort = 0
  form.status = 'OFF_SHELF'
  form.isGiftOnly = 0
  dialogVisible.value = true
}

function openEdit(row: SkuAdminVo): void {
  editing.value = row
  form.spuId = String(row.spuId)
  form.skuCode = row.skuCode
  form.name = row.name
  form.flavor = row.flavor ?? ''
  form.spec = row.spec ?? ''
  form.boxQty = row.boxQty ?? 1
  form.basePrice = row.basePrice ?? ''
  form.moq = row.moq ?? 1
  form.mixGroup = row.mixGroup ?? ''
  form.weight = row.weight ?? ''
  form.sort = row.sort ?? 0
  form.status = row.status
  form.isGiftOnly = row.isGiftOnly ?? 0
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
  if (!form.boxQty || form.boxQty < 1) {
    ElMessage.warning('每箱数量 boxQty 必须 ≥ 1')
    return
  }
  if (!form.moq || form.moq < 1) {
    ElMessage.warning('起订量 moq 必须 ≥ 1')
    return
  }
  const weightRaw = form.weight.trim()
  if (weightRaw && !isValidMoney(weightRaw, true)) {
    ElMessage.warning('重量须为非负数且最多两位小数')
    return
  }
  const payload: SkuSavePayload = {
    spuId: toPayloadId(form.spuId),
    skuCode: form.skuCode.trim(),
    name: form.name.trim(),
    flavor: form.flavor.trim() || undefined,
    spec: form.spec.trim() || undefined,
    boxQty: form.boxQty,
    basePrice: form.basePrice.trim(),
    moq: form.moq,
    mixGroup: form.mixGroup.trim() || undefined,
    weight: weightRaw || undefined,
    sort: form.sort,
    status: form.status,
    isGiftOnly: form.isGiftOnly
  }
  submitting.value = true
  try {
    if (editing.value) {
      await updateSku(editing.value.id, payload)
      ElMessage.success('SKU 已更新')
    } else {
      await createSku(payload)
      ElMessage.success('SKU 已创建（默认 OFF_SHELF）')
    }
    dialogVisible.value = false
    await fetchSkus()
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

async function toggleStatus(row: SkuAdminVo): Promise<void> {
  const next: ProductStatus = row.status === 'ON_SHELF' ? 'OFF_SHELF' : 'ON_SHELF'
  try {
    await updateSku(row.id, {
      spuId: toPayloadId(row.spuId),
      skuCode: row.skuCode,
      name: row.name,
      basePrice: row.basePrice ?? '0.00',
      status: next,
      isGiftOnly: row.isGiftOnly ?? 0
    })
    ElMessage.success(next === 'ON_SHELF' ? 'SKU 已上架' : 'SKU 已下架')
    await fetchSkus()
  } catch {
    // 请求层已提示
  }
}

async function handleBatchDelete(): Promise<void> {
  if (selectedRows.value.length === 0) {
    ElMessage.warning('请先勾选要删除的 SKU')
    return
  }
  if (!(await confirmAction(`确认删除选中的 ${selectedRows.value.length} 个 SKU？`, '批量删除'))) {
    return
  }
  try {
    const result = await batchDeleteSkus(selectedRows.value.map((row) => row.id))
    ElMessage.success(`已删除 ${result.deleted} 个 SKU`)
    selectedRows.value = []
    await fetchSkus()
  } catch {
    // 请求层已提示
  }
}

function handleSelectionChange(rows: SkuAdminVo[]): void {
  selectedRows.value = rows
}

onMounted(async () => {
  await loadSpus()
  await fetchSkus()
})
</script>

<template>
  <div class="page-card">
    <div class="page-header">
      <div>
        <h2 class="page-title">整箱 SKU 管理</h2>
        <p class="page-subtitle">整箱售卖 SKU、基础价（字符串 BigDecimal）、MOQ、混批组、赠品专用开关与上下架</p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" :loading="loading" @click="fetchSkus">刷新</el-button>
        <el-button type="danger" plain :disabled="selectedRows.length === 0" @click="handleBatchDelete">
          批量删除（{{ selectedRows.length }}）
        </el-button>
        <el-button type="primary" :icon="Plus" @click="openCreate">新增 SKU</el-button>
      </div>
    </div>

    <div class="filter-bar">
      <el-select v-model="filters.spuId" placeholder="所属 SPU" clearable filterable @change="fetchSkus">
        <el-option v-for="s in spus" :key="String(s.id)" :label="`${s.name}（${s.spuCode}）`" :value="String(s.id)" />
      </el-select>
      <el-select v-model="filters.status" placeholder="上下架状态" clearable @change="fetchSkus">
        <el-option label="已上架 ON_SHELF" value="ON_SHELF" />
        <el-option label="已下架 OFF_SHELF" value="OFF_SHELF" />
      </el-select>
      <el-input v-model="filters.keyword" placeholder="SKU 名称 / 编码" clearable maxlength="64" @keyup.enter="fetchSkus" />
      <el-button type="primary" @click="fetchSkus">查询</el-button>
      <el-button @click="resetFilters">重置</el-button>
    </div>

    <el-table
      v-loading="loading"
      :data="skus"
      border
      stripe
      row-key="id"
      empty-text="暂无 SKU"
      @selection-change="handleSelectionChange"
    >
      <el-table-column type="selection" width="48" />
      <el-table-column label="SKU 编码 / 名称" min-width="200">
        <template #default="{ row }">
          <div class="strong">{{ row.name }}</div>
          <div class="muted">{{ row.skuCode }}</div>
        </template>
      </el-table-column>
      <el-table-column label="所属 SPU" min-width="160">
        <template #default="{ row }">{{ spuName(row.spuId) }}</template>
      </el-table-column>
      <el-table-column label="口味 / 规格" min-width="150">
        <template #default="{ row }">
          <div>{{ text(row.flavor) }}</div>
          <div class="muted">{{ text(row.spec) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="整箱参数" min-width="160">
        <template #default="{ row }">
          <div>每箱 {{ text(row.boxQty) }} / MOQ {{ text(row.moq) }}</div>
          <div class="muted">混批组：{{ text(row.mixGroup) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="基础价" width="110" align="right">
        <template #default="{ row }"><span class="money">{{ money(row.basePrice) }}</span></template>
      </el-table-column>
      <el-table-column label="重量" width="90" align="right">
        <template #default="{ row }">{{ text(row.weight) }}</template>
      </el-table-column>
      <el-table-column label="类型" width="100" align="center">
        <template #default="{ row }">
          <el-tag v-if="row.isGiftOnly === 1" type="warning" size="small">赠品专用</el-tag>
          <el-tag v-else type="info" size="small">普通商品</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }">
          <el-tag :type="row.status === 'ON_SHELF' ? 'success' : 'info'" size="small">
            {{ row.status === 'ON_SHELF' ? '已上架' : '已下架' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="150" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link :type="row.status === 'ON_SHELF' ? 'warning' : 'success'" @click="toggleStatus(row)">
            {{ row.status === 'ON_SHELF' ? '下架' : '上架' }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editing ? '编辑 SKU' : '新增整箱 SKU'" width="660px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="所属 SPU" prop="spuId">
              <el-select v-model="form.spuId" placeholder="请选择 SPU" filterable style="width: 100%">
                <el-option v-for="s in spus" :key="String(s.id)" :label="`${s.name}（${s.spuCode}）`" :value="String(s.id)" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="SKU 编码" prop="skuCode">
              <el-input v-model="form.skuCode" maxlength="64" placeholder="如 SKU-COLA-330" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="SKU 名称" prop="name">
          <el-input v-model="form.name" maxlength="128" placeholder="如 XX 可乐 330ml 整箱" />
        </el-form-item>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="口味">
              <el-input v-model="form.flavor" maxlength="64" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="规格">
              <el-input v-model="form.spec" maxlength="128" placeholder="如 330ml*24" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="基础价" prop="basePrice">
              <el-input v-model="form.basePrice" placeholder="字符串金额，如 36.00" maxlength="20" />
              <div class="field-hint">仅接受非负数字字符串，最多两位小数；前端不做浮点运算。</div>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="重量">
              <el-input v-model="form.weight" placeholder="可选，如 13.50" maxlength="20" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="8">
            <el-form-item label="每箱数量">
              <el-input-number v-model="form.boxQty" :min="1" :max="99999" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="起订量 MOQ">
              <el-input-number v-model="form.moq" :min="1" :max="99999" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="排序">
              <el-input-number v-model="form.sort" :min="0" :max="99999" style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="混批组">
              <el-input v-model="form.mixGroup" maxlength="32" placeholder="可选，如 COLA-330" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="赠品专用">
              <el-switch
                v-model="form.isGiftOnly"
                :active-value="1"
                :inactive-value="0"
                active-text="是（不可单独购买）"
                inactive-text="否"
              />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="状态">
              <el-select v-model="form.status" style="width: 100%">
                <el-option label="已下架 OFF_SHELF" value="OFF_SHELF" />
                <el-option label="已上架 ON_SHELF" value="ON_SHELF" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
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

.strong {
  font-weight: 600;
}
</style>
