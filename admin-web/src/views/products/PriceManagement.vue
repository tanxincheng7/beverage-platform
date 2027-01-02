<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { confirmAction } from '@/utils/confirm'
import type { FormInstance, FormRules } from 'element-plus'
import { Plus, Refresh } from '@element-plus/icons-vue'
import {
  createLadderPrice,
  createStorePrice,
  createTierRegionPrice,
  deleteLadderPrice,
  deleteStorePrice,
  deleteTierRegionPrice,
  listLadderPrices,
  listStorePrices,
  listTierRegionPrices,
  updateLadderPrice,
  updateStorePrice,
  updateTierRegionPrice
} from '@/api/products'
import type {
  LadderPriceAdminVo,
  LadderPriceSavePayload,
  StorePriceSavePayload,
  StorePriceVo,
  TierRegionPriceSavePayload,
  TierRegionPriceVo
} from '@/types/product'
import { CITIES, PROVINCES, cityLabel, provinceLabel } from '@/utils/regions'
import { idText, isValidId, isValidMoney, money, text, toPayloadId } from '@/utils/format'

const activeTab = ref<'store' | 'tier' | 'ladder'>('store')

const idValidator = (_rule: unknown, value: string, callback: (error?: Error) => void): void => {
  if (!value || isValidId(value)) callback()
  else callback(new Error('ID 必须为纯数字'))
}

const priceValidator = (_rule: unknown, value: string, callback: (error?: Error) => void): void => {
  if (!value || isValidMoney(value, false)) callback()
  else callback(new Error('价格须为大于 0 且最多两位小数的字符串金额'))
}

// ==================== 单店专属价 ====================
const storeLoading = ref(false)
const storeRows = ref<StorePriceVo[]>([])
const storeFilters = reactive({ skuId: '', storeId: '' })

async function fetchStorePrices(): Promise<void> {
  storeLoading.value = true
  try {
    const query: { skuId?: string | number; storeId?: string | number } = {}
    if (storeFilters.skuId.trim() && isValidId(storeFilters.skuId)) {
      query.skuId = toPayloadId(storeFilters.skuId)
    }
    if (storeFilters.storeId.trim() && isValidId(storeFilters.storeId)) {
      query.storeId = toPayloadId(storeFilters.storeId)
    }
    storeRows.value = await listStorePrices(query)
  } catch {
    // 请求层已提示
  } finally {
    storeLoading.value = false
  }
}

const storeDialogVisible = ref(false)
const storeSubmitting = ref(false)
const storeEditing = ref<StorePriceVo | null>(null)
const storeFormRef = ref<FormInstance>()
const storeForm = reactive({
  skuId: '',
  storeId: '',
  price: '',
  effectiveStart: '',
  effectiveEnd: '',
  status: 1
})
const storeRules: FormRules = {
  skuId: [
    { required: true, message: '请输入 SKU ID', trigger: 'blur' },
    { validator: idValidator, trigger: 'blur' }
  ],
  storeId: [
    { required: true, message: '请输入门店 ID', trigger: 'blur' },
    { validator: idValidator, trigger: 'blur' }
  ],
  price: [
    { required: true, message: '请输入专属价格', trigger: 'blur' },
    { validator: priceValidator, trigger: 'blur' }
  ]
}

function openStoreCreate(): void {
  storeEditing.value = null
  storeForm.skuId = ''
  storeForm.storeId = ''
  storeForm.price = ''
  storeForm.effectiveStart = ''
  storeForm.effectiveEnd = ''
  storeForm.status = 1
  storeDialogVisible.value = true
}

function openStoreEdit(row: StorePriceVo): void {
  storeEditing.value = row
  storeForm.skuId = String(row.skuId)
  storeForm.storeId = String(row.storeId)
  storeForm.price = row.price
  storeForm.effectiveStart = row.effectiveStart ?? ''
  storeForm.effectiveEnd = row.effectiveEnd ?? ''
  storeForm.status = row.status
  storeDialogVisible.value = true
}

async function submitStorePrice(): Promise<void> {
  if (!storeFormRef.value) {
    return
  }
  const valid = await storeFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  const payload: StorePriceSavePayload = {
    skuId: toPayloadId(storeForm.skuId),
    storeId: toPayloadId(storeForm.storeId),
    price: storeForm.price.trim(),
    effectiveStart: storeForm.effectiveStart || null,
    effectiveEnd: storeForm.effectiveEnd || null,
    status: storeForm.status
  }
  storeSubmitting.value = true
  try {
    if (storeEditing.value) {
      await updateStorePrice(storeEditing.value.id, payload)
      ElMessage.success('单店专属价已更新')
    } else {
      await createStorePrice(payload)
      ElMessage.success('单店专属价已创建')
    }
    storeDialogVisible.value = false
    await fetchStorePrices()
  } catch {
    // 请求层已提示
  } finally {
    storeSubmitting.value = false
  }
}

async function removeStorePrice(row: StorePriceVo): Promise<void> {
  if (!(await confirmAction(`确认删除 SKU ${idText(row.skuId)} 在门店 ${idText(row.storeId)} 的专属价？`, '删除确认'))) {
    return
  }
  try {
    await deleteStorePrice(row.id)
    ElMessage.success('单店专属价已删除')
    await fetchStorePrices()
  } catch {
    // 请求层已提示
  }
}

// ==================== 客户等级/区域价 ====================
const tierLoading = ref(false)
const tierRows = ref<TierRegionPriceVo[]>([])
const tierFilterSkuId = ref('')

async function fetchTierPrices(): Promise<void> {
  tierLoading.value = true
  try {
    const skuRaw = tierFilterSkuId.value.trim()
    tierRows.value = await listTierRegionPrices(skuRaw && isValidId(skuRaw) ? { skuId: toPayloadId(skuRaw) } : {})
  } catch {
    // 请求层已提示
  } finally {
    tierLoading.value = false
  }
}

const tierDialogVisible = ref(false)
const tierSubmitting = ref(false)
const tierEditing = ref<TierRegionPriceVo | null>(null)
const tierFormRef = ref<FormInstance>()
const tierForm = reactive({
  skuId: '',
  customerLevel: '',
  provinceCode: '',
  cityCode: '',
  price: '',
  priority: 0,
  status: 1
})
const tierRules: FormRules = {
  skuId: [
    { required: true, message: '请输入 SKU ID', trigger: 'blur' },
    { validator: idValidator, trigger: 'blur' }
  ],
  price: [
    { required: true, message: '请输入价格', trigger: 'blur' },
    { validator: priceValidator, trigger: 'blur' }
  ]
}

// 仅用户交互切换省份时清空城市（不用异步 watch，避免编辑回填时被微任务清空 cityCode 导致市级价静默变全省价）
function handleTierProvinceChange(): void {
  tierForm.cityCode = ''
}

const tierDialogCities = computed(() => (tierForm.provinceCode ? CITIES[tierForm.provinceCode] ?? [] : []))

function openTierCreate(): void {
  tierEditing.value = null
  tierForm.skuId = tierFilterSkuId.value.trim()
  tierForm.customerLevel = ''
  tierForm.provinceCode = ''
  tierForm.cityCode = ''
  tierForm.price = ''
  tierForm.priority = 0
  tierForm.status = 1
  tierDialogVisible.value = true
}

function openTierEdit(row: TierRegionPriceVo): void {
  tierEditing.value = row
  tierForm.skuId = String(row.skuId)
  tierForm.customerLevel = row.customerLevel ?? ''
  tierForm.provinceCode = row.provinceCode ?? ''
  tierForm.cityCode = row.cityCode ?? ''
  tierForm.price = row.price
  tierForm.priority = row.priority ?? 0
  tierForm.status = row.status
  tierDialogVisible.value = true
}

async function submitTierPrice(): Promise<void> {
  if (!tierFormRef.value) {
    return
  }
  const valid = await tierFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  const provinceRaw = tierForm.provinceCode.trim()
  const cityRaw = tierForm.cityCode.trim()
  if (provinceRaw && !/^\d{6}$/.test(provinceRaw)) {
    ElMessage.warning('省份编码必须为 6 位数字行政区划代码')
    return
  }
  if (cityRaw && !/^\d{6}$/.test(cityRaw)) {
    ElMessage.warning('城市编码必须为 6 位数字行政区划代码')
    return
  }
  const payload: TierRegionPriceSavePayload = {
    skuId: toPayloadId(tierForm.skuId),
    customerLevel: tierForm.customerLevel || null,
    provinceCode: tierForm.provinceCode || null,
    cityCode: tierForm.cityCode || null,
    price: tierForm.price.trim(),
    priority: tierForm.priority,
    status: tierForm.status
  }
  tierSubmitting.value = true
  try {
    if (tierEditing.value) {
      await updateTierRegionPrice(tierEditing.value.id, payload)
      ElMessage.success('等级/区域价已更新')
    } else {
      await createTierRegionPrice(payload)
      ElMessage.success('等级/区域价已创建')
    }
    tierDialogVisible.value = false
    await fetchTierPrices()
  } catch {
    // 请求层已提示
  } finally {
    tierSubmitting.value = false
  }
}

async function removeTierPrice(row: TierRegionPriceVo): Promise<void> {
  if (!(await confirmAction(`确认删除该条等级/区域价（SKU ${idText(row.skuId)}）？`, '删除确认'))) {
    return
  }
  try {
    await deleteTierRegionPrice(row.id)
    ElMessage.success('等级/区域价已删除')
    await fetchTierPrices()
  } catch {
    // 请求层已提示
  }
}

// ==================== 整箱阶梯价 ====================
const ladderLoading = ref(false)
const ladderRows = ref<LadderPriceAdminVo[]>([])
const ladderFilterSkuId = ref('')

async function fetchLadderPrices(): Promise<void> {
  ladderLoading.value = true
  try {
    const skuRaw = ladderFilterSkuId.value.trim()
    ladderRows.value = await listLadderPrices(skuRaw && isValidId(skuRaw) ? { skuId: toPayloadId(skuRaw) } : {})
  } catch {
    // 请求层已提示
  } finally {
    ladderLoading.value = false
  }
}

const ladderDialogVisible = ref(false)
const ladderSubmitting = ref(false)
const ladderEditing = ref<LadderPriceAdminVo | null>(null)
const ladderFormRef = ref<FormInstance>()
const ladderForm = reactive<{
  skuId: string
  minQty: number | undefined
  maxQty: number | null
  price: string
  status: number
}>({
  skuId: '',
  minQty: 1,
  maxQty: null,
  price: '',
  status: 1
})
const ladderRules: FormRules = {
  skuId: [
    { required: true, message: '请输入 SKU ID', trigger: 'blur' },
    { validator: idValidator, trigger: 'blur' }
  ],
  price: [
    { required: true, message: '请输入阶梯价', trigger: 'blur' },
    { validator: priceValidator, trigger: 'blur' }
  ]
}

function openLadderCreate(): void {
  ladderEditing.value = null
  ladderForm.skuId = ladderFilterSkuId.value.trim()
  ladderForm.minQty = 1
  ladderForm.maxQty = null
  ladderForm.price = ''
  ladderForm.status = 1
  ladderDialogVisible.value = true
}

function openLadderEdit(row: LadderPriceAdminVo): void {
  ladderEditing.value = row
  ladderForm.skuId = String(row.skuId)
  ladderForm.minQty = row.minQty
  ladderForm.maxQty = row.maxQty
  ladderForm.price = row.price
  ladderForm.status = row.status
  ladderDialogVisible.value = true
}

async function submitLadderPrice(): Promise<void> {
  if (!ladderFormRef.value) {
    return
  }
  const valid = await ladderFormRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  if (!ladderForm.minQty || ladderForm.minQty < 1) {
    ElMessage.warning('最小箱数 minQty 必须 ≥ 1')
    return
  }
  if (ladderForm.maxQty !== null && ladderForm.maxQty !== undefined && ladderForm.maxQty < ladderForm.minQty) {
    ElMessage.warning('最大箱数 maxQty 必须 ≥ minQty（留空表示无上限）')
    return
  }
  const payload: LadderPriceSavePayload = {
    skuId: toPayloadId(ladderForm.skuId),
    minQty: ladderForm.minQty,
    maxQty: ladderForm.maxQty ?? null,
    price: ladderForm.price.trim(),
    status: ladderForm.status
  }
  ladderSubmitting.value = true
  try {
    if (ladderEditing.value) {
      await updateLadderPrice(ladderEditing.value.id, payload)
      ElMessage.success('整箱阶梯价已更新')
    } else {
      await createLadderPrice(payload)
      ElMessage.success('整箱阶梯价已创建')
    }
    ladderDialogVisible.value = false
    await fetchLadderPrices()
  } catch {
    // 区间重叠/唯一键冲突等由请求层提示
  } finally {
    ladderSubmitting.value = false
  }
}

async function removeLadderPrice(row: LadderPriceAdminVo): Promise<void> {
  if (!(await confirmAction(`确认删除该条整箱阶梯价（SKU ${idText(row.skuId)}，起订 ${row.minQty} 箱）？`, '删除确认'))) {
    return
  }
  try {
    await deleteLadderPrice(row.id)
    ElMessage.success('整箱阶梯价已删除')
    await fetchLadderPrices()
  } catch {
    // 请求层已提示
  }
}

function handleTabChange(): void {
  if (activeTab.value === 'store') {
    void fetchStorePrices()
  } else if (activeTab.value === 'tier') {
    void fetchTierPrices()
  } else {
    void fetchLadderPrices()
  }
}

onMounted(() => {
  void fetchStorePrices()
})
</script>

<template>
  <div class="page-card">
    <div class="page-header">
      <div>
        <h2 class="page-title">专属价格配置</h2>
        <p class="page-subtitle">单店专属价 / 客户等级与区域价 / 整箱阶梯价（价格统一为字符串 BigDecimal，> 0 且最多两位小数）</p>
      </div>
      <el-button :icon="Refresh" @click="handleTabChange">刷新当前列表</el-button>
    </div>

    <el-tabs v-model="activeTab" @tab-change="handleTabChange">
      <el-tab-pane label="单店专属价" name="store">
        <div class="filter-bar">
          <el-input v-model="storeFilters.skuId" placeholder="SKU ID" clearable maxlength="32" @keyup.enter="fetchStorePrices" />
          <el-input v-model="storeFilters.storeId" placeholder="门店 ID" clearable maxlength="32" @keyup.enter="fetchStorePrices" />
          <el-button type="primary" @click="fetchStorePrices">查询</el-button>
          <el-button @click="storeFilters.skuId = ''; storeFilters.storeId = ''; fetchStorePrices()">重置</el-button>
          <el-button type="primary" :icon="Plus" @click="openStoreCreate">新增单店专属价</el-button>
        </div>
        <el-table v-loading="storeLoading" :data="storeRows" border stripe row-key="id" empty-text="暂无单店专属价">
          <el-table-column label="SKU ID" min-width="140">
            <template #default="{ row }">{{ idText(row.skuId) }}</template>
          </el-table-column>
          <el-table-column label="门店 ID" min-width="140">
            <template #default="{ row }">{{ idText(row.storeId) }}</template>
          </el-table-column>
          <el-table-column label="专属价" width="120" align="right">
            <template #default="{ row }"><span class="money">{{ money(row.price) }}</span></template>
          </el-table-column>
          <el-table-column label="生效区间" min-width="280">
            <template #default="{ row }">{{ text(row.effectiveStart) }} ~ {{ text(row.effectiveEnd) }}</template>
          </el-table-column>
          <el-table-column label="状态" width="90" align="center">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">{{ row.status === 1 ? '启用' : '停用' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="150" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click="openStoreEdit(row)">编辑</el-button>
              <el-button link type="danger" @click="removeStorePrice(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="等级/区域价" name="tier">
        <div class="filter-bar">
          <el-input v-model="tierFilterSkuId" placeholder="SKU ID" clearable maxlength="32" @keyup.enter="fetchTierPrices" />
          <el-button type="primary" @click="fetchTierPrices">查询</el-button>
          <el-button @click="tierFilterSkuId = ''; fetchTierPrices()">重置</el-button>
          <el-button type="primary" :icon="Plus" @click="openTierCreate">新增等级/区域价</el-button>
        </div>
        <el-table v-loading="tierLoading" :data="tierRows" border stripe row-key="id" empty-text="暂无等级/区域价">
          <el-table-column label="SKU ID" min-width="130">
            <template #default="{ row }">{{ idText(row.skuId) }}</template>
          </el-table-column>
          <el-table-column label="客户等级" width="120">
            <template #default="{ row }">{{ row.customerLevel || '不限' }}</template>
          </el-table-column>
          <el-table-column label="省份" min-width="130">
            <template #default="{ row }">{{ row.provinceCode ? provinceLabel(row.provinceCode) : '不限' }}</template>
          </el-table-column>
          <el-table-column label="城市" min-width="130">
            <template #default="{ row }">{{ row.cityCode ? cityLabel(row.provinceCode, row.cityCode) : '不限' }}</template>
          </el-table-column>
          <el-table-column label="价格" width="110" align="right">
            <template #default="{ row }"><span class="money">{{ money(row.price) }}</span></template>
          </el-table-column>
          <el-table-column prop="priority" label="优先级" width="90" align="center" />
          <el-table-column label="状态" width="90" align="center">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">{{ row.status === 1 ? '启用' : '停用' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="150" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click="openTierEdit(row)">编辑</el-button>
              <el-button link type="danger" @click="removeTierPrice(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="整箱阶梯价" name="ladder">
        <div class="filter-bar">
          <el-input v-model="ladderFilterSkuId" placeholder="SKU ID" clearable maxlength="32" @keyup.enter="fetchLadderPrices" />
          <el-button type="primary" @click="fetchLadderPrices">查询</el-button>
          <el-button @click="ladderFilterSkuId = ''; fetchLadderPrices()">重置</el-button>
          <el-button type="primary" :icon="Plus" @click="openLadderCreate">新增阶梯价</el-button>
        </div>
        <el-table v-loading="ladderLoading" :data="ladderRows" border stripe row-key="id" empty-text="暂无整箱阶梯价">
          <el-table-column label="SKU ID" min-width="140">
            <template #default="{ row }">{{ idText(row.skuId) }}</template>
          </el-table-column>
          <el-table-column prop="minQty" label="最小箱数（含）" width="130" align="center" />
          <el-table-column label="最大箱数（含）" width="130" align="center">
            <template #default="{ row }">{{ row.maxQty === null || row.maxQty === undefined ? '无上限' : row.maxQty }}</template>
          </el-table-column>
          <el-table-column label="阶梯价" width="120" align="right">
            <template #default="{ row }"><span class="money">{{ money(row.price) }}</span></template>
          </el-table-column>
          <el-table-column label="状态" width="90" align="center">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">{{ row.status === 1 ? '启用' : '停用' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="150" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" @click="openLadderEdit(row)">编辑</el-button>
              <el-button link type="danger" @click="removeLadderPrice(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>

    <!-- 单店专属价弹窗 -->
    <el-dialog v-model="storeDialogVisible" :title="storeEditing ? '编辑单店专属价' : '新增单店专属价'" width="520px" destroy-on-close>
      <el-form ref="storeFormRef" :model="storeForm" :rules="storeRules" label-width="110px">
        <el-form-item label="SKU ID" prop="skuId">
          <el-input v-model="storeForm.skuId" maxlength="32" placeholder="纯数字 ID" />
        </el-form-item>
        <el-form-item label="门店 ID" prop="storeId">
          <el-input v-model="storeForm.storeId" maxlength="32" placeholder="纯数字 ID" />
        </el-form-item>
        <el-form-item label="专属价" prop="price">
          <el-input v-model="storeForm.price" maxlength="20" placeholder="如 35.00" />
        </el-form-item>
        <el-form-item label="生效开始">
          <el-date-picker v-model="storeForm.effectiveStart" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="可选" clearable style="width: 100%" />
        </el-form-item>
        <el-form-item label="生效结束">
          <el-date-picker v-model="storeForm.effectiveEnd" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" placeholder="可选" clearable style="width: 100%" />
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="storeForm.status" :active-value="1" :inactive-value="0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="storeDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="storeSubmitting" @click="submitStorePrice">保存</el-button>
      </template>
    </el-dialog>

    <!-- 等级/区域价弹窗 -->
    <el-dialog v-model="tierDialogVisible" :title="tierEditing ? '编辑等级/区域价' : '新增等级/区域价'" width="520px" destroy-on-close>
      <el-form ref="tierFormRef" :model="tierForm" :rules="tierRules" label-width="110px">
        <el-form-item label="SKU ID" prop="skuId">
          <el-input v-model="tierForm.skuId" maxlength="32" placeholder="纯数字 ID" />
        </el-form-item>
        <el-form-item label="客户等级">
          <el-select v-model="tierForm.customerLevel" placeholder="不限" clearable style="width: 100%">
            <el-option label="STANDARD" value="STANDARD" />
          </el-select>
        </el-form-item>
        <el-form-item label="省份">
          <el-select
            v-model="tierForm.provinceCode"
            placeholder="不限；可搜索或输入 6 位省码"
            clearable
            filterable
            allow-create
            default-first-option
            style="width: 100%"
            @change="handleTierProvinceChange"
          >
            <el-option v-for="p in PROVINCES" :key="p.code" :label="`${p.name}（${p.code}）`" :value="p.code" />
          </el-select>
        </el-form-item>
        <el-form-item label="城市">
          <el-select
            v-model="tierForm.cityCode"
            :disabled="!tierForm.provinceCode"
            placeholder="不限；可搜索或输入 6 位市码"
            clearable
            filterable
            allow-create
            default-first-option
            style="width: 100%"
          >
            <el-option v-for="c in tierDialogCities" :key="c.code" :label="`${c.name}（${c.code}）`" :value="c.code" />
          </el-select>
        </el-form-item>
        <el-form-item label="价格" prop="price">
          <el-input v-model="tierForm.price" maxlength="20" placeholder="如 33.00" />
        </el-form-item>
        <el-form-item label="优先级">
          <el-input-number v-model="tierForm.priority" :min="0" :max="99999" />
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="tierForm.status" :active-value="1" :inactive-value="0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="tierDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="tierSubmitting" @click="submitTierPrice">保存</el-button>
      </template>
    </el-dialog>

    <!-- 整箱阶梯价弹窗 -->
    <el-dialog v-model="ladderDialogVisible" :title="ladderEditing ? '编辑整箱阶梯价' : '新增整箱阶梯价'" width="520px" destroy-on-close>
      <el-form ref="ladderFormRef" :model="ladderForm" :rules="ladderRules" label-width="120px">
        <el-form-item label="SKU ID" prop="skuId">
          <el-input v-model="ladderForm.skuId" maxlength="32" placeholder="纯数字 ID" />
        </el-form-item>
        <el-form-item label="最小箱数">
          <el-input-number v-model="ladderForm.minQty" :min="1" :max="999999" />
        </el-form-item>
        <el-form-item label="最大箱数">
          <el-input-number v-model="ladderForm.maxQty" :min="1" :max="999999" :value-on-clear="null" placeholder="留空表示无上限" />
          <div class="field-hint">闭区间 [minQty, maxQty]；留空表示无上限；区间不得与同 SKU 其他阶梯重叠。</div>
        </el-form-item>
        <el-form-item label="阶梯价" prop="price">
          <el-input v-model="ladderForm.price" maxlength="20" placeholder="如 35.00" />
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="ladderForm.status" :active-value="1" :inactive-value="0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="ladderDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="ladderSubmitting" @click="submitLadderPrice">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>
