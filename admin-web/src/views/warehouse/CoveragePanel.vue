<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import { createCoverage, deleteCoverage, listCoverages, listWarehouses } from '@/api/warehouse'
import type { CoverageVo, WarehouseVo } from '@/types/warehouse'
import { confirmAction } from '@/utils/confirm'
import { toPayloadId } from '@/utils/format'
import { CITIES, PROVINCES, cityLabel, provinceLabel } from '@/utils/regions'
import { useAuthStore } from '@/stores/auth'
import { ROLE } from '@/types/auth'

const auth = useAuthStore()
const canWrite = computed(() => auth.hasRole([ROLE.SUPER_ADMIN, ROLE.ADMIN]))

const warehouses = ref<WarehouseVo[]>([])
const selectedWarehouseId = ref('')
const rows = ref<CoverageVo[]>([])
const loading = ref(false)

async function loadWarehouses(): Promise<void> {
  try {
    warehouses.value = await listWarehouses()
    if (!selectedWarehouseId.value && warehouses.value.length > 0) {
      selectedWarehouseId.value = String(warehouses.value[0].id)
    }
    if (selectedWarehouseId.value) {
      await fetchCoverages()
    }
  } catch {
    // 请求层已提示
  }
}

async function fetchCoverages(): Promise<void> {
  if (!selectedWarehouseId.value) {
    rows.value = []
    return
  }
  loading.value = true
  try {
    rows.value = await listCoverages(toPayloadId(selectedWarehouseId.value))
  } catch {
    rows.value = []
  } finally {
    loading.value = false
  }
}

const dialogVisible = ref(false)
const submitting = ref(false)
const formRef = ref<FormInstance>()
const form = reactive({ provinceCode: '', cityCode: '', priority: 0 })
const rules: FormRules = {
  provinceCode: [{ required: true, message: '请选择覆盖省份', trigger: 'change' }]
}
const dialogCities = computed(() => (form.provinceCode ? CITIES[form.provinceCode] ?? [] : []))

function openCreate(): void {
  if (!selectedWarehouseId.value) {
    ElMessage.warning('请先选择仓库')
    return
  }
  form.provinceCode = ''
  form.cityCode = ''
  form.priority = 0
  dialogVisible.value = true
}

function handleProvinceChange(): void {
  form.cityCode = ''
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
    await createCoverage(toPayloadId(selectedWarehouseId.value), {
      provinceCode: form.provinceCode,
      cityCode: form.cityCode || undefined,
      priority: form.priority
    })
    ElMessage.success('覆盖区域已新增')
    dialogVisible.value = false
    await fetchCoverages()
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

async function removeCoverage(row: CoverageVo): Promise<void> {
  if (!(await confirmAction(`确认删除覆盖区域「${provinceLabel(row.provinceCode)} / ${cityLabel(row.provinceCode, row.cityCode)}」？`, '删除覆盖区域'))) {
    return
  }
  try {
    await deleteCoverage(toPayloadId(row.id))
    ElMessage.success('覆盖区域已删除')
    await fetchCoverages()
  } catch {
    // 请求层已提示
  }
}

onMounted(() => {
  void loadWarehouses()
})
</script>

<template>
  <div class="table-page">
    <div class="table-page__toolbar">
      <div class="filter-bar" style="flex: 1">
        <div class="filter-item">
          <span class="filter-item__label">仓库</span>
          <el-select v-model="selectedWarehouseId" filterable placeholder="请选择仓库" @change="fetchCoverages">
            <el-option
              v-for="w in warehouses"
              :key="String(w.id)"
              :label="`${w.name}（${w.warehouseNo}）`"
              :value="String(w.id)"
            />
          </el-select>
        </div>
        <div class="filter-item">
          <el-button :icon="Refresh" :loading="loading" @click="fetchCoverages">刷新</el-button>
        </div>
      </div>
      <el-button v-if="canWrite" type="primary" :icon="Plus" @click="openCreate">新增覆盖区域</el-button>
    </div>

    <el-table v-loading="loading" :data="rows" border stripe row-key="id" empty-text="该仓库暂未配置覆盖区域">
      <el-table-column label="省份" min-width="180">
        <template #default="{ row }">{{ provinceLabel(row.provinceCode) }}（{{ row.provinceCode }}）</template>
      </el-table-column>
      <el-table-column label="城市" min-width="180">
        <template #default="{ row }">
          <span v-if="row.cityCode">{{ cityLabel(row.provinceCode, row.cityCode) }}（{{ row.cityCode }}）</span>
          <span v-else class="badge badge--info">全省通配</span>
        </template>
      </el-table-column>
      <el-table-column prop="priority" label="优先级" width="100" align="center" />
      <el-table-column label="状态" width="100" align="center">
        <template #default="{ row }">
          <span class="badge" :class="row.status === 1 ? 'badge--done' : 'badge--void'">{{ row.status === 1 ? '启用' : '停用' }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="createTime" label="创建时间" width="170" />
      <el-table-column v-if="canWrite" label="操作" width="110" fixed="right" class-name="col-op">
        <template #default="{ row }">
          <el-button text type="danger" @click="removeCoverage(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" title="新增仓库覆盖区域" width="520px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="省份" prop="provinceCode">
          <el-select v-model="form.provinceCode" filterable allow-create default-first-option style="width: 100%" @change="handleProvinceChange">
            <el-option v-for="p in PROVINCES" :key="p.code" :label="`${p.name}（${p.code}）`" :value="p.code" />
          </el-select>
        </el-form-item>
        <el-form-item label="城市">
          <el-select v-model="form.cityCode" :disabled="!form.provinceCode" clearable filterable allow-create default-first-option placeholder="留空 = 全省通配" style="width: 100%">
            <el-option v-for="c in dialogCities" :key="c.code" :label="`${c.name}（${c.code}）`" :value="c.code" />
          </el-select>
        </el-form-item>
        <el-form-item label="优先级">
          <el-input-number v-model="form.priority" :min="0" :max="9999" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>
