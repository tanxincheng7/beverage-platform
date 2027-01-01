<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import { adjustStock, listWarehouses, pageStocks, purchaseInStock } from '@/api/warehouse'
import type { WarehouseStockVo, WarehouseVo } from '@/types/warehouse'
import { isValidId, toPayloadId } from '@/utils/format'

const loading = ref(false)
const rows = ref<WarehouseStockVo[]>([])
const total = ref(0)
const warehouses = ref<WarehouseVo[]>([])

const filters = reactive({
  warehouseId: '',
  skuId: '',
  lowStockThreshold: undefined as number | undefined,
  page: 1,
  size: 10
})

async function loadWarehouses(): Promise<void> {
  try {
    warehouses.value = await listWarehouses()
  } catch {
    // 请求层已提示
  }
}

async function fetchStocks(): Promise<void> {
  loading.value = true
  try {
    const query: {
      warehouseId?: string | number
      skuId?: string | number
      lowStockThreshold?: number
      page: number
      size: number
    } = { page: filters.page, size: filters.size }
    if (filters.warehouseId) {
      query.warehouseId = toPayloadId(filters.warehouseId)
    }
    if (filters.skuId.trim() && isValidId(filters.skuId)) {
      query.skuId = toPayloadId(filters.skuId)
    }
    if (filters.lowStockThreshold !== undefined && filters.lowStockThreshold !== null) {
      query.lowStockThreshold = filters.lowStockThreshold
    }
    const result = await pageStocks(query)
    rows.value = result.records
    total.value = result.total
  } catch {
    // 请求层已提示
  } finally {
    loading.value = false
  }
}

function search(): void {
  filters.page = 1
  void fetchStocks()
}

function resetFilters(): void {
  filters.warehouseId = ''
  filters.skuId = ''
  filters.lowStockThreshold = undefined
  search()
}

const dialogVisible = ref(false)
const dialogMode = ref<'purchase' | 'adjust'>('purchase')
const submitting = ref(false)
const formRef = ref<FormInstance>()
const form = reactive({
  warehouseId: '',
  skuId: '',
  qty: 1,
  deltaQty: -1,
  bizNo: '',
  remark: ''
})

const rules: FormRules = {
  warehouseId: [{ required: true, message: '请选择仓库', trigger: 'change' }],
  skuId: [
    { required: true, message: '请输入 SKU ID', trigger: 'blur' },
    {
      validator: (_rule: unknown, value: string, callback: (error?: Error) => void) => {
        if (!value || isValidId(value)) callback()
        else callback(new Error('SKU ID 必须为纯数字'))
      },
      trigger: 'blur'
    }
  ],
  bizNo: [{ required: true, message: '请输入业务单号 bizNo', trigger: 'blur' }]
}

function openDialog(mode: 'purchase' | 'adjust', row?: WarehouseStockVo): void {
  dialogMode.value = mode
  form.warehouseId = row ? String(row.warehouseId) : filters.warehouseId || ''
  form.skuId = row ? String(row.skuId) : ''
  form.qty = 1
  form.deltaQty = -1
  form.bizNo = ''
  form.remark = ''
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
  submitting.value = true
  try {
    if (dialogMode.value === 'purchase') {
      if (!form.qty || form.qty < 1) {
        ElMessage.warning('入库数量必须 ≥ 1')
        return
      }
      const snap = await purchaseInStock({
        warehouseId: toPayloadId(form.warehouseId),
        skuId: toPayloadId(form.skuId),
        qty: form.qty,
        bizNo: form.bizNo.trim(),
        remark: form.remark.trim() || undefined
      })
      ElMessage.success(`采购入库成功，当前物理库存 ${String(snap.physicalQty ?? '')}`)
    } else {
      if (!form.deltaQty || form.deltaQty === 0) {
        ElMessage.warning('盘点调整 deltaQty 不能为 0')
        return
      }
      const snap = await adjustStock({
        warehouseId: toPayloadId(form.warehouseId),
        skuId: toPayloadId(form.skuId),
        deltaQty: form.deltaQty,
        bizNo: form.bizNo.trim(),
        remark: form.remark.trim() || undefined
      })
      ElMessage.success(`盘点调整成功，当前物理库存 ${String(snap.physicalQty ?? '')}`)
    }
    dialogVisible.value = false
    await fetchStocks()
  } catch {
    // 请求层已提示（如调整后 physical < locked / available < 0）
  } finally {
    submitting.value = false
  }
}

function isLowStock(row: WarehouseStockVo): boolean {
  return filters.lowStockThreshold !== undefined && filters.lowStockThreshold !== null
    && row.availableQty <= filters.lowStockThreshold
}

onMounted(async () => {
  await loadWarehouses()
  await fetchStocks()
})

defineExpose({ refresh: fetchStocks })
</script>

<template>
  <div class="table-page">
    <div class="filter-bar">
      <div class="filter-item">
        <span class="filter-item__label">仓库</span>
        <el-select v-model="filters.warehouseId" clearable filterable placeholder="全部仓库">
          <el-option v-for="w in warehouses" :key="String(w.id)" :label="w.name" :value="String(w.id)" />
        </el-select>
      </div>
      <div class="filter-item">
        <span class="filter-item__label">SKU ID</span>
        <el-input v-model="filters.skuId" clearable placeholder="精确 SKU ID" @keyup.enter="search" />
      </div>
      <div class="filter-item">
        <span class="filter-item__label">低库存阈值</span>
        <el-input-number v-model="filters.lowStockThreshold" :min="0" :max="999999" placeholder="可用≤阈值" controls-position="right" style="width: 100%" />
      </div>
      <div class="filter-item filter-bar__actions">
        <el-button type="primary" @click="search">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
        <el-button :icon="Refresh" :loading="loading" @click="fetchStocks">刷新</el-button>
      </div>
    </div>

    <div class="table-page__toolbar">
      <div class="muted">分仓实时库存：物理 / 锁定 / 可用 / 报损；勾选低库存阈值后可用库存 ≤ 阈值将高亮。</div>
      <div class="toolbar-actions">
        <el-button type="primary" plain @click="openDialog('purchase')">采购 / 期初入库</el-button>
        <el-button type="warning" plain @click="openDialog('adjust')">盘点调整</el-button>
      </div>
    </div>

    <el-table v-loading="loading" :data="rows" border stripe row-key="id" empty-text="暂无库存数据">
      <el-table-column label="仓库" min-width="160">
        <template #default="{ row }">{{ row.warehouseName }}（{{ row.warehouseId }}）</template>
      </el-table-column>
      <el-table-column label="SKU ID" width="150">
        <template #default="{ row }"><span class="num">{{ row.skuId }}</span></template>
      </el-table-column>
      <el-table-column label="物理库存" width="100" align="right" class-name="col-qty">
        <template #default="{ row }">{{ row.physicalQty }}</template>
      </el-table-column>
      <el-table-column label="锁定库存" width="100" align="right" class-name="col-qty">
        <template #default="{ row }">{{ row.lockedQty }}</template>
      </el-table-column>
      <el-table-column label="可用库存" width="120" align="right" class-name="col-qty">
        <template #default="{ row }">
          <span :class="isLowStock(row) ? 'low-stock' : ''">{{ row.availableQty }}</span>
          <span v-if="isLowStock(row)" class="badge badge--danger low-badge">低库存</span>
        </template>
      </el-table-column>
      <el-table-column label="报损库存" width="100" align="right" class-name="col-qty">
        <template #default="{ row }">{{ row.scrapQty }}</template>
      </el-table-column>
      <el-table-column prop="updateTime" label="更新时间" width="170" />
      <el-table-column label="操作" width="160" fixed="right" class-name="col-op">
        <template #default="{ row }">
          <el-button text type="primary" @click="openDialog('purchase', row)">入库</el-button>
          <el-button text type="warning" @click="openDialog('adjust', row)">盘点调整</el-button>
        </template>
      </el-table-column>
    </el-table>

    <div class="table-page__pager">
      <el-pagination
        v-model:current-page="filters.page"
        v-model:page-size="filters.size"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        background
        @current-change="fetchStocks"
        @size-change="search"
      />
    </div>

    <el-dialog v-model="dialogVisible" :title="dialogMode === 'purchase' ? '采购 / 期初入库' : '盘点调整'" width="520px" destroy-on-close>
      <el-alert
        v-if="dialogMode === 'adjust'"
        title="盘点调整 deltaQty 可为正（盘盈）或负（盘亏）；调整后不得导致 physical < locked 或 available < 0。"
        type="warning"
        :closable="false"
        show-icon
        class="dialog-alert"
      />
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="仓库" prop="warehouseId">
          <el-select v-model="form.warehouseId" filterable style="width: 100%">
            <el-option v-for="w in warehouses" :key="String(w.id)" :label="`${w.name}（${w.warehouseNo}）`" :value="String(w.id)" />
          </el-select>
        </el-form-item>
        <el-form-item label="SKU ID" prop="skuId">
          <el-input v-model="form.skuId" maxlength="32" placeholder="纯数字 SKU ID" />
        </el-form-item>
        <el-form-item v-if="dialogMode === 'purchase'" label="入库数量">
          <el-input-number v-model="form.qty" :min="1" :max="9999999" />
        </el-form-item>
        <el-form-item v-else label="调整数量">
          <el-input-number v-model="form.deltaQty" :min="-9999999" :max="9999999" />
          <div class="field-hint">正数盘盈，负数盘亏；不能为 0。</div>
        </el-form-item>
        <el-form-item label="业务单号" prop="bizNo">
          <el-input v-model="form.bizNo" maxlength="64" placeholder="幂等业务单号（唯一）" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" maxlength="255" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">确认提交</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.toolbar-actions {
  display: flex;
  gap: 8px;
}

.filter-bar__actions {
  grid-column: span 1;
}

.low-stock {
  color: var(--danger-500);
  font-weight: 600;
}

.low-badge {
  margin-left: 6px;
}

.dialog-alert {
  margin-bottom: 12px;
}
</style>
