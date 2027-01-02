<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import type { FormInstance, FormRules } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import {
  cancelTransfer,
  createTransfer,
  getTransfer,
  listWarehouses,
  pageTransfers,
  receiveTransfer,
  shipTransfer
} from '@/api/warehouse'
import type { StockTransferVo, TransferItem, WarehouseVo } from '@/types/warehouse'
import { confirmAction } from '@/utils/confirm'
import { isValidId, text, toPayloadId } from '@/utils/format'
import StatusBadge from '@/components/StatusBadge.vue'

const loading = ref(false)
const rows = ref<StockTransferVo[]>([])
const total = ref(0)
const warehouses = ref<WarehouseVo[]>([])

const filters = reactive({
  status: '',
  fromWarehouseId: '',
  toWarehouseId: '',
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

async function fetchTransfers(): Promise<void> {
  loading.value = true
  try {
    const query: {
      status?: string
      fromWarehouseId?: string | number
      toWarehouseId?: string | number
      page: number
      size: number
    } = { page: filters.page, size: filters.size }
    if (filters.status) query.status = filters.status
    if (filters.fromWarehouseId) query.fromWarehouseId = toPayloadId(filters.fromWarehouseId)
    if (filters.toWarehouseId) query.toWarehouseId = toPayloadId(filters.toWarehouseId)
    const result = await pageTransfers(query)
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
  void fetchTransfers()
}

function resetFilters(): void {
  filters.status = ''
  filters.fromWarehouseId = ''
  filters.toWarehouseId = ''
  search()
}

function warehouseName(id: string | number | null | undefined): string {
  if (id === null || id === undefined) return '—'
  const found = warehouses.value.find((w) => String(w.id) === String(id))
  return found ? found.name : `#${id}`
}

const dialogVisible = ref(false)
const submitting = ref(false)
const formRef = ref<FormInstance>()
const form = reactive<{
  fromWarehouseId: string
  toWarehouseId: string
  remark: string
  items: Array<{ skuId: string; qty: number }>
}>({
  fromWarehouseId: '',
  toWarehouseId: '',
  remark: '',
  items: [{ skuId: '', qty: 1 }]
})

const rules: FormRules = {
  fromWarehouseId: [{ required: true, message: '请选择调出仓库', trigger: 'change' }],
  toWarehouseId: [{ required: true, message: '请选择调入仓库', trigger: 'change' }]
}

function openCreate(): void {
  form.fromWarehouseId = ''
  form.toWarehouseId = ''
  form.remark = ''
  form.items = [{ skuId: '', qty: 1 }]
  dialogVisible.value = true
}

function addItem(): void {
  form.items.push({ skuId: '', qty: 1 })
}

function removeItem(index: number): void {
  form.items.splice(index, 1)
}

async function submitCreate(): Promise<void> {
  if (!formRef.value) {
    return
  }
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  if (form.fromWarehouseId === form.toWarehouseId) {
    ElMessage.warning('调出仓库与调入仓库不能相同')
    return
  }
  if (form.items.length === 0) {
    ElMessage.warning('至少添加一条调拨明细')
    return
  }
  const items: TransferItem[] = []
  for (const item of form.items) {
    if (!item.skuId.trim() || !isValidId(item.skuId)) {
      ElMessage.warning('调拨明细 SKU ID 必须为纯数字')
      return
    }
    if (!item.qty || item.qty < 1) {
      ElMessage.warning('调拨数量必须 ≥ 1')
      return
    }
    items.push({ skuId: toPayloadId(item.skuId), qty: item.qty })
  }
  submitting.value = true
  try {
    await createTransfer({
      fromWarehouseId: toPayloadId(form.fromWarehouseId),
      toWarehouseId: toPayloadId(form.toWarehouseId),
      items,
      remark: form.remark.trim() || undefined
    })
    ElMessage.success('调拨单已创建（WAIT_SHIP）')
    dialogVisible.value = false
    await fetchTransfers()
  } catch {
    // 请求层已提示
  } finally {
    submitting.value = false
  }
}

async function doShip(row: StockTransferVo): Promise<void> {
  if (!(await confirmAction(`确认调出调拨单 ${row.transferNo}？源仓将扣减库存。`, '调出确认'))) {
    return
  }
  try {
    await shipTransfer(toPayloadId(row.id))
    ElMessage.success('调拨已调出（IN_TRANSIT）')
    await fetchTransfers()
  } catch {
    // 请求层已提示
  }
}

async function doReceive(row: StockTransferVo): Promise<void> {
  if (!(await confirmAction(`确认入库调拨单 ${row.transferNo}？目标仓将增加库存。`, '入库确认'))) {
    return
  }
  try {
    await receiveTransfer(toPayloadId(row.id))
    ElMessage.success('调拨已入库完成（COMPLETED）')
    await fetchTransfers()
  } catch {
    // 请求层已提示
  }
}

async function doCancel(row: StockTransferVo): Promise<void> {
  if (!(await confirmAction(`确认取消调拨单 ${row.transferNo}？仅 WAIT_SHIP 可取消。`, '取消调拨单'))) {
    return
  }
  try {
    await cancelTransfer(toPayloadId(row.id))
    ElMessage.success('调拨单已取消')
    await fetchTransfers()
  } catch {
    // 请求层已提示
  }
}

const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<StockTransferVo | null>(null)

async function openDetail(row: StockTransferVo): Promise<void> {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = row
  try {
    detail.value = await getTransfer(toPayloadId(row.id))
  } catch {
    // 保留列表行数据
  } finally {
    detailLoading.value = false
  }
}

onMounted(async () => {
  await loadWarehouses()
  await fetchTransfers()
})
</script>

<template>
  <div class="table-page">
    <div class="filter-bar">
      <div class="filter-item">
        <span class="filter-item__label">状态</span>
        <el-select v-model="filters.status" clearable placeholder="全部">
          <el-option label="待调出 WAIT_SHIP" value="WAIT_SHIP" />
          <el-option label="在途中 IN_TRANSIT" value="IN_TRANSIT" />
          <el-option label="已完成 COMPLETED" value="COMPLETED" />
          <el-option label="已取消 CANCELLED" value="CANCELLED" />
        </el-select>
      </div>
      <div class="filter-item">
        <span class="filter-item__label">调出仓</span>
        <el-select v-model="filters.fromWarehouseId" clearable filterable placeholder="全部仓库">
          <el-option v-for="w in warehouses" :key="String(w.id)" :label="w.name" :value="String(w.id)" />
        </el-select>
      </div>
      <div class="filter-item">
        <span class="filter-item__label">调入仓</span>
        <el-select v-model="filters.toWarehouseId" clearable filterable placeholder="全部仓库">
          <el-option v-for="w in warehouses" :key="String(w.id)" :label="w.name" :value="String(w.id)" />
        </el-select>
      </div>
      <div class="filter-item">
        <el-button type="primary" @click="search">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </div>
    </div>

    <div class="table-page__toolbar">
      <div class="muted">调拨流程：WAIT_SHIP（新建）→ 调出 → IN_TRANSIT → 入库 → COMPLETED；仅 WAIT_SHIP 可取消。</div>
      <div class="toolbar-actions">
        <el-button :icon="Refresh" :loading="loading" @click="fetchTransfers">刷新</el-button>
        <el-button type="primary" :icon="Plus" @click="openCreate">新建调拨单</el-button>
      </div>
    </div>

    <el-table v-loading="loading" :data="rows" border stripe row-key="id" empty-text="暂无调拨单">
      <el-table-column prop="transferNo" label="调拨单号" min-width="180" />
      <el-table-column label="调出 → 调入" min-width="200">
        <template #default="{ row }">
          {{ warehouseName(row.fromWarehouseId) }} → {{ warehouseName(row.toWarehouseId) }}
        </template>
      </el-table-column>
      <el-table-column label="明细" min-width="200">
        <template #default="{ row }">
          <span v-for="(it, idx) in row.items" :key="idx" class="muted">
            SKU {{ it.skuId }} × {{ it.qty }}<span v-if="idx !== row.items.length - 1">；</span>
          </span>
        </template>
      </el-table-column>
      <el-table-column label="总箱数" width="90" align="right" class-name="col-qty">
        <template #default="{ row }">{{ text(row.totalQty) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="110" align="center" class-name="col-status">
        <template #default="{ row }"><StatusBadge :status="row.status" /></template>
      </el-table-column>
      <el-table-column prop="createTime" label="创建时间" width="170" />
      <el-table-column label="操作" width="220" fixed="right" class-name="col-op">
        <template #default="{ row }">
          <el-button text type="primary" @click="openDetail(row)">详情</el-button>
          <el-button v-if="row.status === 'WAIT_SHIP'" text type="success" @click="doShip(row)">调出</el-button>
          <el-button v-if="row.status === 'IN_TRANSIT'" text type="success" @click="doReceive(row)">入库</el-button>
          <el-button v-if="row.status === 'WAIT_SHIP'" text type="danger" @click="doCancel(row)">取消</el-button>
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
        @current-change="fetchTransfers"
        @size-change="search"
      />
    </div>

    <el-dialog v-model="dialogVisible" title="新建调拨单" width="640px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <div class="form-grid">
          <el-form-item label="调出仓库" prop="fromWarehouseId">
            <el-select v-model="form.fromWarehouseId" filterable style="width: 100%">
              <el-option v-for="w in warehouses" :key="String(w.id)" :label="`${w.name}（${w.warehouseNo}）`" :value="String(w.id)" />
            </el-select>
          </el-form-item>
          <el-form-item label="调入仓库" prop="toWarehouseId">
            <el-select v-model="form.toWarehouseId" filterable style="width: 100%">
              <el-option v-for="w in warehouses" :key="String(w.id)" :label="`${w.name}（${w.warehouseNo}）`" :value="String(w.id)" />
            </el-select>
          </el-form-item>
        </div>
        <el-form-item label="调拨明细">
          <div class="transfer-items">
            <div v-for="(item, index) in form.items" :key="index" class="transfer-item-row">
              <el-input v-model="item.skuId" placeholder="SKU ID（纯数字）" maxlength="32" />
              <el-input-number v-model="item.qty" :min="1" :max="999999" />
              <el-button text type="danger" :disabled="form.items.length <= 1" @click="removeItem(index)">删除</el-button>
            </div>
            <el-button text type="primary" :icon="Plus" @click="addItem">添加一行</el-button>
          </div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" maxlength="255" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitCreate">创建调拨单</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="detailVisible" title="调拨单详情" size="480px" class="drawer--sm">
      <div v-loading="detailLoading">
        <template v-if="detail">
          <div class="section-card">
            <h4 class="section-card__title">基本信息</h4>
            <dl class="drawer-desc">
              <div><dt>调拨单号</dt><dd>{{ detail.transferNo }}</dd></div>
              <div><dt>状态</dt><dd><StatusBadge :status="detail.status" /></dd></div>
              <div><dt>调出仓库</dt><dd>{{ warehouseName(detail.fromWarehouseId) }}</dd></div>
              <div><dt>调入仓库</dt><dd>{{ warehouseName(detail.toWarehouseId) }}</dd></div>
              <div><dt>总箱数</dt><dd class="num">{{ text(detail.totalQty) }}</dd></div>
              <div><dt>操作人</dt><dd>{{ text(detail.operatorId) }}</dd></div>
              <div><dt>调出时间</dt><dd>{{ text(detail.shippedTime) }}</dd></div>
              <div><dt>入库时间</dt><dd>{{ text(detail.receivedTime) }}</dd></div>
              <div><dt>创建时间</dt><dd>{{ text(detail.createTime) }}</dd></div>
              <div><dt>备注</dt><dd>{{ text(detail.remark) }}</dd></div>
            </dl>
          </div>
          <div class="section-card">
            <h4 class="section-card__title">调拨明细</h4>
            <el-table :data="detail.items" border size="small">
              <el-table-column label="SKU ID" prop="skuId" />
              <el-table-column label="数量" prop="qty" align="right" class-name="col-qty" />
            </el-table>
          </div>
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
.toolbar-actions {
  display: flex;
  gap: 8px;
}

.transfer-items {
  width: 100%;
}

.transfer-item-row {
  display: grid;
  grid-template-columns: 1.4fr 1fr auto;
  gap: 8px;
  margin-bottom: 8px;
}
</style>
