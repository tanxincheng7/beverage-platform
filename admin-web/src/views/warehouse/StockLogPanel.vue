<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { Refresh } from '@element-plus/icons-vue'
import { listWarehouses, pageStockLogs } from '@/api/warehouse'
import type { StockLogVo, WarehouseVo } from '@/types/warehouse'
import { isValidId, text, toPayloadId } from '@/utils/format'
import { LOG_TYPE_LABELS } from '@/utils/status'

const loading = ref(false)
const rows = ref<StockLogVo[]>([])
const total = ref(0)
const warehouses = ref<WarehouseVo[]>([])

const filters = reactive({
  warehouseId: '',
  skuId: '',
  logType: '',
  bizNo: '',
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

async function fetchLogs(): Promise<void> {
  loading.value = true
  try {
    const query: {
      warehouseId?: string | number
      skuId?: string | number
      logType?: string
      bizNo?: string
      page: number
      size: number
    } = { page: filters.page, size: filters.size }
    if (filters.warehouseId) {
      query.warehouseId = toPayloadId(filters.warehouseId)
    }
    if (filters.skuId.trim() && isValidId(filters.skuId)) {
      query.skuId = toPayloadId(filters.skuId)
    }
    if (filters.logType) {
      query.logType = filters.logType
    }
    if (filters.bizNo.trim()) {
      query.bizNo = filters.bizNo.trim()
    }
    const result = await pageStockLogs(query)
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
  void fetchLogs()
}

function resetFilters(): void {
  filters.warehouseId = ''
  filters.skuId = ''
  filters.logType = ''
  filters.bizNo = ''
  search()
}

function logTypeLabel(type: string): string {
  return LOG_TYPE_LABELS[type] ?? type
}

onMounted(async () => {
  await loadWarehouses()
  await fetchLogs()
})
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
        <span class="filter-item__label">流水类型</span>
        <el-select v-model="filters.logType" clearable placeholder="全部类型">
          <el-option v-for="(label, code) in LOG_TYPE_LABELS" :key="code" :label="label" :value="code" />
        </el-select>
      </div>
      <div class="filter-item">
        <span class="filter-item__label">业务单号</span>
        <el-input v-model="filters.bizNo" clearable placeholder="bizNo 精确/模糊" @keyup.enter="search" />
      </div>
      <div class="filter-item">
        <el-button type="primary" @click="search">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
        <el-button :icon="Refresh" :loading="loading" @click="fetchLogs">刷新</el-button>
      </div>
    </div>

    <el-table v-loading="loading" :data="rows" border stripe row-key="id" empty-text="暂无库存流水">
      <el-table-column prop="id" label="流水 ID" width="140" />
      <el-table-column label="仓库 / SKU" min-width="170">
        <template #default="{ row }">
          <div>仓库 {{ row.warehouseId }}</div>
          <div class="muted">SKU {{ row.skuId }}</div>
        </template>
      </el-table-column>
      <el-table-column label="类型" width="140">
        <template #default="{ row }">
          <span class="badge" :class="row.changeQty >= 0 ? 'badge--info' : 'badge--warn'">{{ logTypeLabel(row.logType) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="变动数量" width="100" align="right" class-name="col-qty">
        <template #default="{ row }">
          <span class="num" :class="row.changeQty >= 0 ? 'num--up' : 'num--down'">
            {{ row.changeQty > 0 ? '+' : '' }}{{ row.changeQty }}
          </span>
        </template>
      </el-table-column>
      <el-table-column label="变动前 → 变动后" width="150" align="right" class-name="col-qty">
        <template #default="{ row }">{{ row.beforeQty }} → {{ row.afterQty }}</template>
      </el-table-column>
      <el-table-column label="业务类型 / 单号" min-width="190">
        <template #default="{ row }">
          <div>{{ text(row.bizType) }}</div>
          <div class="muted">{{ text(row.bizNo) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="操作人 / 备注" min-width="180">
        <template #default="{ row }">
          <div class="muted">操作人 {{ text(row.operatorId) }}</div>
          <div>{{ text(row.remark) }}</div>
        </template>
      </el-table-column>
      <el-table-column prop="createTime" label="时间" width="170" />
    </el-table>

    <div class="table-page__pager">
      <el-pagination
        v-model:current-page="filters.page"
        v-model:page-size="filters.size"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        background
        @current-change="fetchLogs"
        @size-change="search"
      />
    </div>
  </div>
</template>
