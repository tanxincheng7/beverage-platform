<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { confirmAction } from '@/utils/confirm'
import type { FormInstance, FormRules } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import {
  batchDeleteCategories,
  createCategory,
  listCategories,
  updateCategory
} from '@/api/products'
import type { CategoryStatus, CategoryUpdatePayload, CategoryVo } from '@/types/product'
import { text, toPayloadId } from '@/utils/format'

interface CategoryNode extends CategoryVo {
  children?: CategoryNode[]
}

const loading = ref(false)
const categories = ref<CategoryVo[]>([])
const selectedRows = ref<CategoryVo[]>([])

const treeData = computed<CategoryNode[]>(() => {
  const map = new Map<string, CategoryNode>()
  categories.value.forEach((item) => map.set(String(item.id), { ...item }))
  const roots: CategoryNode[] = []
  map.forEach((node) => {
    const parentKey = node.parentId === null || node.parentId === undefined ? '0' : String(node.parentId)
    if (parentKey === '0' || !map.has(parentKey)) {
      roots.push(node)
    } else {
      const parent = map.get(parentKey)
      if (parent) {
        parent.children = parent.children ?? []
        parent.children.push(node)
      }
    }
  })
  return roots
})

const flatCategories = computed<CategoryVo[]>(() => categories.value)

async function fetchList(): Promise<void> {
  loading.value = true
  try {
    categories.value = await listCategories()
  } catch {
    // 请求层已提示
  } finally {
    loading.value = false
  }
}

const dialogVisible = ref(false)
const submitting = ref(false)
const editing = ref<CategoryVo | null>(null)
const formRef = ref<FormInstance>()
const form = reactive({
  parentId: '',
  name: '',
  icon: '',
  sort: 0
})

const rules: FormRules = {
  name: [{ required: true, message: '请输入分类名称', trigger: 'blur' }]
}

function openCreate(parent?: CategoryVo): void {
  editing.value = null
  form.parentId = parent ? String(parent.id) : ''
  form.name = ''
  form.icon = ''
  form.sort = 0
  dialogVisible.value = true
}

function openEdit(row: CategoryVo): void {
  editing.value = row
  form.parentId = row.parentId === null || row.parentId === undefined || String(row.parentId) === '0'
    ? ''
    : String(row.parentId)
  form.name = row.name
  form.icon = row.icon ?? ''
  form.sort = row.sort ?? 0
  dialogVisible.value = true
}

const parentOptions = computed(() =>
  flatCategories.value.filter((c) => !editing.value || String(c.id) !== String(editing.value.id))
)

async function submitForm(): Promise<void> {
  if (!formRef.value) {
    return
  }
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  const payload: CategoryUpdatePayload = {
    parentId: form.parentId ? toPayloadId(form.parentId) : 0,
    name: form.name.trim(),
    icon: form.icon.trim() || undefined,
    sort: form.sort
  }
  submitting.value = true
  try {
    if (editing.value) {
      payload.status = editing.value.status
      await updateCategory(editing.value.id, payload)
      ElMessage.success('分类已更新')
    } else {
      await createCategory({
        parentId: payload.parentId,
        name: payload.name ?? '',
        icon: payload.icon,
        sort: payload.sort
      })
      ElMessage.success('分类已创建')
    }
    dialogVisible.value = false
    await fetchList()
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

async function toggleStatus(row: CategoryVo): Promise<void> {
  const next: CategoryStatus = row.status === 'ENABLED' ? 'DISABLED' : 'ENABLED'
  try {
    await updateCategory(row.id, {
      parentId: row.parentId === null || row.parentId === undefined ? 0 : toPayloadId(row.parentId),
      name: row.name,
      icon: row.icon ?? undefined,
      sort: row.sort ?? 0,
      status: next
    })
    ElMessage.success(next === 'ENABLED' ? '分类已启用' : '分类已停用')
    await fetchList()
  } catch {
    // 请求层已提示
  }
}

async function handleBatchDelete(): Promise<void> {
  if (selectedRows.value.length === 0) {
    ElMessage.warning('请先勾选要删除的分类')
    return
  }
  if (!(await confirmAction(`确认删除选中的 ${selectedRows.value.length} 个分类？存在子分类或商品时将拒绝。`, '批量删除'))) {
    return
  }
  try {
    const result = await batchDeleteCategories(selectedRows.value.map((row) => row.id))
    ElMessage.success(`已删除 ${result.deleted} 个分类`)
    selectedRows.value = []
    await fetchList()
  } catch {
    // 409 PRODUCT_409_003 等由请求层提示
  }
}

function handleSelectionChange(rows: CategoryVo[]): void {
  selectedRows.value = rows
}

onMounted(() => {
  void fetchList()
})
</script>

<template>
  <div class="page-card">
    <div class="page-header">
      <div>
        <h2 class="page-title">商品分类</h2>
        <p class="page-subtitle">分类树/列表管理（树形展示，支持新增子分类、编辑、启停与批量删除）</p>
      </div>
      <div class="header-actions">
        <el-button :icon="Refresh" :loading="loading" @click="fetchList">刷新</el-button>
        <el-button type="danger" plain :disabled="selectedRows.length === 0" @click="handleBatchDelete">
          批量删除（{{ selectedRows.length }}）
        </el-button>
        <el-button type="primary" :icon="Plus" @click="openCreate()">新增分类</el-button>
      </div>
    </div>

    <el-table
      v-loading="loading"
      :data="treeData"
      row-key="id"
      border
      default-expand-all
      :tree-props="{ children: 'children' }"
      empty-text="暂无分类"
      @selection-change="handleSelectionChange"
    >
      <el-table-column type="selection" width="48" />
      <el-table-column prop="name" label="分类名称" min-width="200" />
      <el-table-column label="图标" min-width="140">
        <template #default="{ row }">
          <span class="muted">{{ text(row.icon) }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="sort" label="排序" width="90" align="center" />
      <el-table-column label="状态" width="100" align="center">
        <template #default="{ row }">
          <el-tag :type="row.status === 'ENABLED' ? 'success' : 'info'" size="small">
            {{ row.status === 'ENABLED' ? '启用' : '停用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="创建时间" width="170">
        <template #default="{ row }">{{ text(row.createTime) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="230" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openCreate(row)">新增子分类</el-button>
          <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          <el-button link :type="row.status === 'ENABLED' ? 'warning' : 'success'" @click="toggleStatus(row)">
            {{ row.status === 'ENABLED' ? '停用' : '启用' }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editing ? '编辑分类' : '新增分类'" width="480px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="父分类">
          <el-select v-model="form.parentId" placeholder="顶级分类（空白）" clearable filterable style="width: 100%">
            <el-option v-for="item in parentOptions" :key="String(item.id)" :label="item.name" :value="String(item.id)" />
          </el-select>
        </el-form-item>
        <el-form-item label="分类名称" prop="name">
          <el-input v-model="form.name" maxlength="64" placeholder="请输入分类名称" />
        </el-form-item>
        <el-form-item label="图标">
          <el-input v-model="form.icon" maxlength="255" placeholder="图标 URL 或标识（可选）" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sort" :min="0" :max="9999" />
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
</style>
