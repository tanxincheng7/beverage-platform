<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { confirmAction } from '@/utils/confirm'
import type { FormInstance, FormRules } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import {
  batchDeleteSpus,
  createSpu,
  listCategories,
  listSpus,
  updateSpu
} from '@/api/products'
import type { CategoryVo, ProductStatus, SpuSavePayload, SpuVo } from '@/types/product'
import { idText, text, toPayloadId } from '@/utils/format'

const loading = ref(false)
const spus = ref<SpuVo[]>([])
const categories = ref<CategoryVo[]>([])
const selectedRows = ref<SpuVo[]>([])

const filters = reactive({
  categoryId: '',
  status: '',
  keyword: ''
})

const categoryNameMap = computed(() => {
  const map = new Map<string, string>()
  categories.value.forEach((c) => map.set(String(c.id), c.name))
  return map
})

function categoryName(categoryId: string | number): string {
  return categoryNameMap.value.get(String(categoryId)) ?? `#${categoryId}`
}

async function fetchSpus(): Promise<void> {
  loading.value = true
  try {
    const query: { categoryId?: string | number; status?: string; keyword?: string } = {}
    if (filters.categoryId) {
      query.categoryId = toPayloadId(filters.categoryId)
    }
    if (filters.status) {
      query.status = filters.status
    }
    if (filters.keyword.trim()) {
      query.keyword = filters.keyword.trim()
    }
    spus.value = await listSpus(query)
  } catch {
    // 请求层已提示
  } finally {
    loading.value = false
  }
}

async function loadCategories(): Promise<void> {
  try {
    categories.value = await listCategories()
  } catch {
    // 请求层已提示
  }
}

function resetFilters(): void {
  filters.categoryId = ''
  filters.status = ''
  filters.keyword = ''
  void fetchSpus()
}

const dialogVisible = ref(false)
const submitting = ref(false)
const editing = ref<SpuVo | null>(null)
const formRef = ref<FormInstance>()
const form = reactive({
  categoryId: '',
  spuCode: '',
  name: '',
  brand: '',
  unit: '',
  spec: '',
  mainImage: '',
  imagesText: '',
  description: '',
  sort: 0,
  status: 'OFF_SHELF' as ProductStatus
})

const rules: FormRules = {
  categoryId: [{ required: true, message: '请选择分类', trigger: 'change' }],
  spuCode: [{ required: true, message: '请输入 SPU 编码', trigger: 'blur' }],
  name: [{ required: true, message: '请输入商品名称', trigger: 'blur' }]
}

function openCreate(): void {
  editing.value = null
  form.categoryId = ''
  form.spuCode = ''
  form.name = ''
  form.brand = ''
  form.unit = '箱'
  form.spec = ''
  form.mainImage = ''
  form.imagesText = ''
  form.description = ''
  form.sort = 0
  form.status = 'OFF_SHELF'
  dialogVisible.value = true
}

function openEdit(row: SpuVo): void {
  editing.value = row
  form.categoryId = String(row.categoryId)
  form.spuCode = row.spuCode
  form.name = row.name
  form.brand = row.brand ?? ''
  form.unit = row.unit ?? ''
  form.spec = row.spec ?? ''
  form.mainImage = row.mainImage ?? ''
  form.imagesText = (row.images ?? []).join('\n')
  form.description = row.description ?? ''
  form.sort = row.sort ?? 0
  form.status = row.status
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
  const images = form.imagesText
    .split(/[\n,，]+/)
    .map((item) => item.trim())
    .filter((item) => item.length > 0)
  const payload: SpuSavePayload = {
    categoryId: toPayloadId(form.categoryId),
    spuCode: form.spuCode.trim(),
    name: form.name.trim(),
    brand: form.brand.trim() || undefined,
    unit: form.unit.trim() || undefined,
    spec: form.spec.trim() || undefined,
    mainImage: form.mainImage.trim() || undefined,
    images: images.length > 0 ? images : undefined,
    description: form.description.trim() || undefined,
    sort: form.sort,
    status: form.status
  }
  submitting.value = true
  try {
    if (editing.value) {
      await updateSpu(editing.value.id, payload)
      ElMessage.success('SPU 已更新')
    } else {
      await createSpu(payload)
      ElMessage.success('SPU 已创建（默认 OFF_SHELF）')
    }
    dialogVisible.value = false
    await fetchSpus()
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

async function toggleStatus(row: SpuVo): Promise<void> {
  const next: ProductStatus = row.status === 'ON_SHELF' ? 'OFF_SHELF' : 'ON_SHELF'
  try {
    // 后端 applySpuFields 对 unit/sort 缺省会回落默认值，切换上下架必须回传整行现有字段避免静默改写
    await updateSpu(row.id, {
      categoryId: toPayloadId(row.categoryId),
      spuCode: row.spuCode,
      name: row.name,
      brand: row.brand ?? undefined,
      unit: row.unit ?? undefined,
      spec: row.spec ?? undefined,
      mainImage: row.mainImage ?? undefined,
      images: row.images ?? undefined,
      description: row.description ?? undefined,
      sort: row.sort ?? 0,
      status: next
    })
    ElMessage.success(next === 'ON_SHELF' ? 'SPU 已上架' : 'SPU 已下架')
    await fetchSpus()
  } catch {
    // 请求层已提示
  }
}

async function handleBatchDelete(): Promise<void> {
  if (selectedRows.value.length === 0) {
    ElMessage.warning('请先勾选要删除的 SPU')
    return
  }
  if (!(await confirmAction(`确认删除选中的 ${selectedRows.value.length} 个 SPU？存在 SKU 引用时将拒绝。`, '批量删除'))) {
    return
  }
  try {
    const result = await batchDeleteSpus(selectedRows.value.map((row) => row.id))
    ElMessage.success(`已删除 ${result.deleted} 个 SPU`)
    selectedRows.value = []
    await fetchSpus()
  } catch {
    // 请求层已提示
  }
}

function handleSelectionChange(rows: SpuVo[]): void {
  selectedRows.value = rows
}

onMounted(async () => {
  await loadCategories()
  await fetchSpus()
})
</script>

<template>
  <div class="page-card">
    <div class="page-header">
      <div>
        <h2 class="page-title">SPU 管理</h2>
        <p class="page-subtitle">商品 SPU 资料、上下架与批量删除（整箱 SKU 归属 SPU）</p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" :loading="loading" @click="fetchSpus">刷新</el-button>
        <el-button type="danger" plain :disabled="selectedRows.length === 0" @click="handleBatchDelete">
          批量删除（{{ selectedRows.length }}）
        </el-button>
        <el-button type="primary" :icon="Plus" @click="openCreate">新增 SPU</el-button>
      </div>
    </div>

    <div class="filter-bar">
      <el-select v-model="filters.categoryId" placeholder="分类" clearable filterable @change="fetchSpus">
        <el-option v-for="c in categories" :key="String(c.id)" :label="c.name" :value="String(c.id)" />
      </el-select>
      <el-select v-model="filters.status" placeholder="上下架状态" clearable @change="fetchSpus">
        <el-option label="已上架 ON_SHELF" value="ON_SHELF" />
        <el-option label="已下架 OFF_SHELF" value="OFF_SHELF" />
      </el-select>
      <el-input v-model="filters.keyword" placeholder="名称 / SPU 编码" clearable maxlength="64" @keyup.enter="fetchSpus" />
      <el-button type="primary" @click="fetchSpus">查询</el-button>
      <el-button @click="resetFilters">重置</el-button>
    </div>

    <el-table
      v-loading="loading"
      :data="spus"
      border
      stripe
      row-key="id"
      empty-text="暂无 SPU"
      @selection-change="handleSelectionChange"
    >
      <el-table-column type="selection" width="48" />
      <el-table-column label="SPU 编码 / 名称" min-width="200">
        <template #default="{ row }">
          <div class="strong">{{ row.name }}</div>
          <div class="muted">{{ row.spuCode }}</div>
        </template>
      </el-table-column>
      <el-table-column label="分类" min-width="130">
        <template #default="{ row }">{{ categoryName(row.categoryId) }}</template>
      </el-table-column>
      <el-table-column label="品牌 / 单位 / 规格" min-width="180">
        <template #default="{ row }">
          <div>{{ text(row.brand) }} · {{ text(row.unit) }}</div>
          <div class="muted">{{ text(row.spec) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="100" align="center">
        <template #default="{ row }">
          <el-tag :type="row.status === 'ON_SHELF' ? 'success' : 'info'" size="small">
            {{ row.status === 'ON_SHELF' ? '已上架' : '已下架' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="sort" label="排序" width="80" align="center" />
      <el-table-column label="更新时间" width="170">
        <template #default="{ row }">{{ text(row.updateTime) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="160" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link :type="row.status === 'ON_SHELF' ? 'warning' : 'success'" @click="toggleStatus(row)">
            {{ row.status === 'ON_SHELF' ? '下架' : '上架' }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editing ? `编辑 SPU（${idText(editing.id)}）` : '新增 SPU'" width="640px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="分类" prop="categoryId">
              <el-select v-model="form.categoryId" placeholder="请选择分类" filterable style="width: 100%">
                <el-option v-for="c in categories" :key="String(c.id)" :label="c.name" :value="String(c.id)" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="SPU 编码" prop="spuCode">
              <el-input v-model="form.spuCode" maxlength="64" placeholder="如 SPU-COLA" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="商品名称" prop="name">
          <el-input v-model="form.name" maxlength="128" placeholder="请输入商品名称" />
        </el-form-item>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="品牌">
              <el-input v-model="form.brand" maxlength="64" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="单位">
              <el-input v-model="form.unit" maxlength="16" placeholder="如：箱" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="规格">
          <el-input v-model="form.spec" maxlength="128" placeholder="如 330ml*24" />
        </el-form-item>
        <el-form-item label="主图 URL">
          <el-input v-model="form.mainImage" maxlength="255" />
        </el-form-item>
        <el-form-item label="图集 URL">
          <el-input v-model="form.imagesText" type="textarea" :rows="2" placeholder="每行一个图片 URL（可选）" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="form.description" type="textarea" :rows="2" />
        </el-form-item>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="排序">
              <el-input-number v-model="form.sort" :min="0" :max="9999" />
            </el-form-item>
          </el-col>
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
