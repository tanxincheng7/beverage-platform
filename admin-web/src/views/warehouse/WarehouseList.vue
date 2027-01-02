<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import {
  batchDeleteWarehouses,
  createWarehouse,
  listWarehouses,
  updateWarehouse
} from '@/api/warehouse'
import type { WarehouseSavePayload, WarehouseVo } from '@/types/warehouse'
import { confirmAction } from '@/utils/confirm'
import { text, toPayloadId } from '@/utils/format'
import { CITIES, PROVINCES, cityLabel, provinceLabel } from '@/utils/regions'
import StatusBadge from '@/components/StatusBadge.vue'
import { useAuthStore } from '@/stores/auth'
import { ROLE } from '@/types/auth'

const auth = useAuthStore()
const canWrite = computed(() => auth.hasRole([ROLE.SUPER_ADMIN, ROLE.ADMIN]))

const loading = ref(false)
const rows = ref<WarehouseVo[]>([])
const selectedRows = ref<WarehouseVo[]>([])
const filters = reactive({ status: '', keyword: '' })

async function fetchList(): Promise<void> {
  loading.value = true
  try {
    rows.value = await listWarehouses({ status: filters.status || undefined, keyword: filters.keyword.trim() || undefined })
  } catch {
    // 请求层已提示
  } finally {
    loading.value = false
  }
}

function resetFilters(): void {
  filters.status = ''
  filters.keyword = ''
  void fetchList()
}

const dialogVisible = ref(false)
const submitting = ref(false)
const editing = ref<WarehouseVo | null>(null)
const formRef = ref<FormInstance>()
const form = reactive({
  warehouseNo: '',
  name: '',
  type: 'REGION',
  provinceCode: '',
  cityCode: '',
  address: '',
  contactName: '',
  contactPhone: '',
  isDefault: false,
  sort: 0,
  status: 'ENABLED'
})

const rules: FormRules = {
  warehouseNo: [{ required: true, message: '请输入仓库编码', trigger: 'blur' }],
  name: [{ required: true, message: '请输入仓库名称', trigger: 'blur' }]
}

const dialogCities = computed(() => (form.provinceCode ? CITIES[form.provinceCode] ?? [] : []))

function openCreate(): void {
  editing.value = null
  form.warehouseNo = ''
  form.name = ''
  form.type = 'REGION'
  form.provinceCode = ''
  form.cityCode = ''
  form.address = ''
  form.contactName = ''
  form.contactPhone = ''
  form.isDefault = false
  form.sort = 0
  form.status = 'ENABLED'
  dialogVisible.value = true
}

function openEdit(row: WarehouseVo): void {
  editing.value = row
  form.warehouseNo = row.warehouseNo
  form.name = row.name
  form.type = row.type ?? 'REGION'
  form.provinceCode = row.provinceCode ?? ''
  form.cityCode = row.cityCode ?? ''
  form.address = row.address ?? ''
  form.contactName = row.contactName ?? ''
  form.contactPhone = row.contactPhone ?? ''
  form.isDefault = row.isDefault
  form.sort = row.sort ?? 0
  form.status = row.status
  dialogVisible.value = true
}

function handleProvinceChange(): void {
  form.cityCode = ''
}

function toPayload(): WarehouseSavePayload {
  return {
    warehouseNo: form.warehouseNo.trim(),
    name: form.name.trim(),
    type: form.type,
    provinceCode: form.provinceCode || undefined,
    cityCode: form.cityCode || undefined,
    address: form.address.trim() || undefined,
    contactName: form.contactName.trim() || undefined,
    contactPhone: form.contactPhone.trim() || undefined,
    isDefault: form.isDefault,
    sort: form.sort,
    status: form.status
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
  submitting.value = true
  try {
    if (editing.value) {
      await updateWarehouse(editing.value.id, toPayload())
      ElMessage.success('仓库已更新')
    } else {
      await createWarehouse(toPayload())
      ElMessage.success('仓库已创建')
    }
    dialogVisible.value = false
    await fetchList()
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

async function toggleStatus(row: WarehouseVo): Promise<void> {
  const next = row.status === 'ENABLED' ? 'DISABLED' : 'ENABLED'
  try {
    await updateWarehouse(row.id, {
      warehouseNo: row.warehouseNo,
      name: row.name,
      type: row.type ?? undefined,
      provinceCode: row.provinceCode ?? undefined,
      cityCode: row.cityCode ?? undefined,
      address: row.address ?? undefined,
      contactName: row.contactName ?? undefined,
      contactPhone: row.contactPhone ?? undefined,
      isDefault: row.isDefault,
      sort: row.sort ?? 0,
      status: next
    })
    ElMessage.success(next === 'ENABLED' ? '仓库已启用' : '仓库已停用')
    await fetchList()
  } catch {
    // 请求层已提示
  }
}

async function handleBatchDelete(): Promise<void> {
  if (selectedRows.value.length === 0) {
    ElMessage.warning('请先勾选要删除的仓库')
    return
  }
  if (!(await confirmAction(`确认删除选中的 ${selectedRows.value.length} 个仓库？存在覆盖区域或库存时将拒绝。`, '批量删除'))) {
    return
  }
  try {
    const result = await batchDeleteWarehouses(selectedRows.value.map((r) => toPayloadId(r.id)))
    ElMessage.success(`已删除 ${result.deleted} 个仓库`)
    selectedRows.value = []
    await fetchList()
  } catch {
    // 请求层已提示
  }
}

function handleSelectionChange(selection: WarehouseVo[]): void {
  selectedRows.value = selection
}

onMounted(() => {
  void fetchList()
})
</script>

<template>
  <div class="table-page">
    <div class="table-page__toolbar">
      <div class="filter-bar" style="flex: 1">
        <div class="filter-item">
          <span class="filter-item__label">状态</span>
          <el-select v-model="filters.status" clearable placeholder="全部" @change="fetchList">
            <el-option label="启用" value="ENABLED" />
            <el-option label="停用" value="DISABLED" />
          </el-select>
        </div>
        <div class="filter-item">
          <span class="filter-item__label">关键词</span>
          <el-input v-model="filters.keyword" clearable placeholder="仓库名称 / 编码" @keyup.enter="fetchList" />
        </div>
        <div class="filter-item">
          <el-button type="primary" @click="fetchList">查询</el-button>
          <el-button @click="resetFilters">重置</el-button>
        </div>
      </div>
      <div class="toolbar-actions">
        <el-button :icon="Refresh" :loading="loading" @click="fetchList">刷新</el-button>
        <template v-if="canWrite">
          <el-button type="danger" plain :disabled="selectedRows.length === 0" @click="handleBatchDelete">
            批量删除（{{ selectedRows.length }}）
          </el-button>
          <el-button type="primary" :icon="Plus" @click="openCreate">新增仓库</el-button>
        </template>
      </div>
    </div>

    <el-table v-loading="loading" :data="rows" border stripe row-key="id" empty-text="暂无仓库" @selection-change="handleSelectionChange">
      <el-table-column v-if="canWrite" type="selection" width="46" />
      <el-table-column label="仓库编码 / 名称" min-width="200">
        <template #default="{ row }">
          <div class="strong">{{ row.name }}</div>
          <div class="muted">{{ row.warehouseNo }}</div>
        </template>
      </el-table-column>
      <el-table-column label="类型" width="100" align="center">
        <template #default="{ row }">
          <span class="badge" :class="row.type === 'FACTORY' ? 'badge--info' : 'badge--neutral'">
            {{ row.type === 'FACTORY' ? '总厂仓' : '区域仓' }}
          </span>
        </template>
      </el-table-column>
      <el-table-column label="所在地区" min-width="160">
        <template #default="{ row }">{{ provinceLabel(row.provinceCode) }} / {{ cityLabel(row.provinceCode, row.cityCode) }}</template>
      </el-table-column>
      <el-table-column label="地址 / 联系人" min-width="220">
        <template #default="{ row }">
          <div>{{ text(row.address) }}</div>
          <div class="muted">{{ text(row.contactName) }} {{ text(row.contactPhone) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="默认仓" width="90" align="center">
        <template #default="{ row }">
          <span v-if="row.isDefault" class="badge badge--solid badge--gift">默认</span>
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column prop="sort" label="排序" width="80" align="center" />
      <el-table-column label="状态" width="90" align="center">
        <template #default="{ row }"><StatusBadge :status="row.status" /></template>
      </el-table-column>
      <el-table-column v-if="canWrite" label="操作" width="150" fixed="right" class-name="col-op">
        <template #default="{ row }">
          <el-button text type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button text :type="row.status === 'ENABLED' ? 'warning' : 'success'" @click="toggleStatus(row)">
            {{ row.status === 'ENABLED' ? '停用' : '启用' }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editing ? '编辑仓库' : '新增仓库'" width="640px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="92px">
        <div class="form-grid">
          <el-form-item label="仓库编码" prop="warehouseNo">
            <el-input v-model="form.warehouseNo" maxlength="32" placeholder="如 WH-HZ-01" />
          </el-form-item>
          <el-form-item label="仓库名称" prop="name">
            <el-input v-model="form.name" maxlength="128" />
          </el-form-item>
          <el-form-item label="仓库类型">
            <el-select v-model="form.type" style="width: 100%">
              <el-option label="总厂仓 FACTORY" value="FACTORY" />
              <el-option label="区域仓 REGION" value="REGION" />
            </el-select>
          </el-form-item>
          <el-form-item label="状态">
            <el-select v-model="form.status" style="width: 100%">
              <el-option label="启用 ENABLED" value="ENABLED" />
              <el-option label="停用 DISABLED" value="DISABLED" />
            </el-select>
          </el-form-item>
          <el-form-item label="省份">
            <el-select v-model="form.provinceCode" clearable filterable allow-create default-first-option style="width: 100%" @change="handleProvinceChange">
              <el-option v-for="p in PROVINCES" :key="p.code" :label="`${p.name}（${p.code}）`" :value="p.code" />
            </el-select>
          </el-form-item>
          <el-form-item label="城市">
            <el-select v-model="form.cityCode" :disabled="!form.provinceCode" clearable filterable allow-create default-first-option style="width: 100%">
              <el-option v-for="c in dialogCities" :key="c.code" :label="`${c.name}（${c.code}）`" :value="c.code" />
            </el-select>
          </el-form-item>
          <el-form-item label="联系人">
            <el-input v-model="form.contactName" maxlength="64" />
          </el-form-item>
          <el-form-item label="联系电话">
            <el-input v-model="form.contactPhone" maxlength="20" />
          </el-form-item>
        </div>
        <el-form-item label="详细地址">
          <el-input v-model="form.address" maxlength="255" />
        </el-form-item>
        <div class="form-grid">
          <el-form-item label="默认总厂仓">
            <el-switch v-model="form.isDefault" active-text="是" inactive-text="否" />
          </el-form-item>
          <el-form-item label="排序">
            <el-input-number v-model="form.sort" :min="0" :max="9999" />
          </el-form-item>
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

.strong {
  font-weight: 600;
  color: var(--text-1);
}
</style>
