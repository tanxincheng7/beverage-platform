<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Refresh, Search } from '@element-plus/icons-vue'
import {
  confirmDelivery,
  getAdminOrder,
  listAdminOrders,
  reassignWarehouse,
  shipOrder,
  startPicking
} from '@/api/orders'
import { listWarehouses } from '@/api/warehouse'
import type { AdminOrderSummaryVo, OrderDetailVo, ShipPayload } from '@/types/order'
import type { WarehouseVo } from '@/types/warehouse'
import { useAuthStore } from '@/stores/auth'
import { ROLE } from '@/types/auth'
import { confirmAction } from '@/utils/confirm'
import { idText, isValidId, money, text, toPayloadId } from '@/utils/format'
import { ORDER_STATUS_OPTIONS } from '@/utils/status'
import StatusBadge from '@/components/StatusBadge.vue'
import SecureFileLink from '@/components/SecureFileLink.vue'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
/** 订单列表对 FINANCE 只读开放；详情/履约/打印仅 SUPER_ADMIN / ADMIN / WAREHOUSE 可操作 */
const canOperate = computed(() => auth.hasRole([ROLE.SUPER_ADMIN, ROLE.ADMIN, ROLE.WAREHOUSE]))

// ==================== 订单分页列表 ====================
const listLoading = ref(false)
const orders = ref<AdminOrderSummaryVo[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const dateRange = ref<[string, string] | null>(null)
const filters = reactive({
  orderNo: '',
  storeId: '',
  status: '',
  deliveryType: '',
  settlementType: '',
  isProxyOrder: ''
})

async function fetchOrders(): Promise<void> {
  listLoading.value = true
  try {
    const query = {
      orderNo: filters.orderNo.trim() || undefined,
      storeId: filters.storeId.trim() && isValidId(filters.storeId) ? toPayloadId(filters.storeId) : undefined,
      status: filters.status || undefined,
      deliveryType: filters.deliveryType || undefined,
      settlementType: filters.settlementType || undefined,
      isProxyOrder:
        filters.isProxyOrder === 'true' ? true : filters.isProxyOrder === 'false' ? false : undefined,
      startTime: dateRange.value?.[0] || undefined,
      endTime: dateRange.value?.[1] || undefined,
      page: page.value,
      size: size.value
    }
    const result = await listAdminOrders(query)
    orders.value = result.records
    total.value = result.total
  } catch {
    // 请求层已统一提示
  } finally {
    listLoading.value = false
  }
}

function handleSearch(): void {
  page.value = 1
  void fetchOrders()
}

function handleReset(): void {
  filters.orderNo = ''
  filters.storeId = ''
  filters.status = ''
  filters.deliveryType = ''
  filters.settlementType = ''
  filters.isProxyOrder = ''
  dateRange.value = null
  page.value = 1
  void fetchOrders()
}

function handlePageChange(next: number): void {
  page.value = next
  void fetchOrders()
}

function handleSizeChange(next: number): void {
  size.value = next
  page.value = 1
  void fetchOrders()
}

// ==================== 订单详情与履约 ====================
const detailVisible = ref(false)
const detailLoading = ref(false)
const order = ref<OrderDetailVo | null>(null)
const warehouses = ref<WarehouseVo[]>([])

const PRICE_TYPE_LABELS: Record<string, string> = {
  BASE: '基础价',
  LADDER: '阶梯价',
  TIER_REGION: '等级/区域价',
  STORE_SPECIFIC: '门店专属价'
}
const DELIVERY_LABELS: Record<string, string> = {
  THIRD_PARTY_LOGISTICS: '第三方物流',
  OWN_DELIVERY: '自有货车',
  STORE_PICKUP: '门店自提'
}
const SOURCE_LABELS: Record<string, string> = {
  SELF: '门店自下单',
  ASSISTED: '业务员代下单'
}
const SETTLEMENT_LABELS: Record<string, string> = {
  CASH: '现结',
  CREDIT: '月结赊销'
}

async function loadWarehouses(): Promise<void> {
  try {
    warehouses.value = await listWarehouses({ status: 'ENABLED' })
  } catch {
    // 请求层已提示
  }
}

async function loadDetail(id: string | number, syncQuery = true): Promise<void> {
  detailVisible.value = true
  detailLoading.value = true
  try {
    order.value = await getAdminOrder(toPayloadId(id))
    if (syncQuery) {
      void router.replace({ query: { ...route.query, orderId: String(id) } })
    }
  } catch {
    order.value = null
  } finally {
    detailLoading.value = false
  }
}

function openDetail(row: AdminOrderSummaryVo): void {
  if (!canOperate.value) {
    return
  }
  void loadDetail(row.id)
}

function openPrintSlip(orderId?: string | number): void {
  const target = orderId ?? order.value?.id
  if (!target || !canOperate.value) {
    return
  }
  const routeData = router.resolve({ name: 'DeliverySlipPrint', params: { orderId: String(target) } })
  window.open(routeData.href, '_blank', 'noopener')
}

const canPick = computed(() => order.value?.status === 'PAID_WAIT_PICK')
const canReassign = computed(() => order.value?.status === 'PAID_WAIT_PICK')
const canShip = computed(() => order.value?.status === 'PICKING')
const canConfirmDelivery = computed(
  () => order.value?.status === 'SHIPPED' && order.value.deliveryType === 'OWN_DELIVERY'
)
const canPrint = computed(() => order.value?.status === 'PICKING' || order.value?.status === 'SHIPPED')

function isGiftLine(itemType: string): boolean {
  return itemType === 'GIFT'
}

function priceTypeLabel(value: string | null): string {
  if (!value) {
    return '—'
  }
  return PRICE_TYPE_LABELS[value] ?? value
}

async function refreshAfterAction(): Promise<void> {
  await fetchOrders()
}

// ---------- 开始配货 ----------
async function handleStartPicking(): Promise<void> {
  if (!order.value) return
  if (!(await confirmAction(`确认对订单 ${order.value.orderNo} 开始配货？PAID_WAIT_PICK → PICKING。`, '开始配货'))) {
    return
  }
  try {
    order.value = await startPicking(toPayloadId(order.value.id))
    ElMessage.success('已开始配货（PICKING）')
    await refreshAfterAction()
  } catch {
    // 请求层已提示
  }
}

// ---------- 改派仓库 ----------
const reassignVisible = ref(false)
const reassignSubmitting = ref(false)
const reassignForm = reactive({ warehouseId: '' })

function openReassign(): void {
  reassignForm.warehouseId = order.value?.warehouseId ? String(order.value.warehouseId) : ''
  if (warehouses.value.length === 0) {
    void loadWarehouses()
  }
  reassignVisible.value = true
}

async function submitReassign(): Promise<void> {
  if (!order.value) return
  if (!reassignForm.warehouseId) {
    ElMessage.warning('请选择目标仓库')
    return
  }
  if (String(reassignForm.warehouseId) === String(order.value.warehouseId)) {
    ElMessage.warning('目标仓与原仓相同')
    return
  }
  reassignSubmitting.value = true
  try {
    order.value = await reassignWarehouse(toPayloadId(order.value.id), toPayloadId(reassignForm.warehouseId))
    ElMessage.success('仓库改派成功')
    reassignVisible.value = false
    await refreshAfterAction()
  } catch {
    // 请求层已提示
  } finally {
    reassignSubmitting.value = false
  }
}

// ---------- 出库发货 ----------
const shipVisible = ref(false)
const shipSubmitting = ref(false)
const shipForm = reactive({ logisticsNo: '', driverName: '', driverPlate: '' })
const deliveryType = computed(() => order.value?.deliveryType ?? '')

function openShip(): void {
  shipForm.logisticsNo = ''
  shipForm.driverName = ''
  shipForm.driverPlate = ''
  shipVisible.value = true
}

async function submitShip(): Promise<void> {
  if (!order.value) return
  if (deliveryType.value === 'THIRD_PARTY_LOGISTICS' && !shipForm.logisticsNo.trim()) {
    ElMessage.warning('第三方物流必须填写物流单号')
    return
  }
  if (deliveryType.value === 'OWN_DELIVERY' && (!shipForm.driverName.trim() || !shipForm.driverPlate.trim())) {
    ElMessage.warning('自有货车配送必须填写司机姓名与车牌号')
    return
  }
  const payload: ShipPayload = {}
  if (shipForm.logisticsNo.trim()) payload.logisticsNo = shipForm.logisticsNo.trim()
  if (shipForm.driverName.trim()) payload.driverName = shipForm.driverName.trim()
  if (shipForm.driverPlate.trim()) payload.driverPlate = shipForm.driverPlate.trim()
  shipSubmitting.value = true
  try {
    order.value = await shipOrder(toPayloadId(order.value.id), payload)
    ElMessage.success('出库发货成功（SHIPPED）')
    shipVisible.value = false
    await refreshAfterAction()
  } catch {
    // 请求层已提示
  } finally {
    shipSubmitting.value = false
  }
}

// ---------- 自有货车签收确认 ----------
const deliveryVisible = ref(false)
const deliverySubmitting = ref(false)
const deliveryProofUrl = ref('')

function openConfirmDelivery(): void {
  deliveryProofUrl.value = ''
  deliveryVisible.value = true
}

async function submitConfirmDelivery(): Promise<void> {
  if (!order.value) return
  if (!deliveryProofUrl.value.trim()) {
    ElMessage.warning('请填写签收凭证 URL 或对象 key')
    return
  }
  deliverySubmitting.value = true
  try {
    order.value = await confirmDelivery(toPayloadId(order.value.id), deliveryProofUrl.value.trim())
    ElMessage.success('签收单回传成功，订单已确认送达（RECEIVED）')
    deliveryVisible.value = false
    await refreshAfterAction()
  } catch {
    // 请求层已提示
  } finally {
    deliverySubmitting.value = false
  }
}

onMounted(async () => {
  if (canOperate.value) {
    await Promise.all([loadWarehouses(), fetchOrders()])
  } else {
    // FINANCE 仅可访问订单分页列表，不调用无权限的仓库接口
    await fetchOrders()
  }
  const queryId = typeof route.query.orderId === 'string' ? route.query.orderId : ''
  if (queryId && isValidId(queryId) && canOperate.value) {
    await loadDetail(queryId, false)
  }
})
</script>

<template>
  <div class="page-card">
    <div class="page-header">
      <div>
        <h2 class="page-title">订单与三联送货单</h2>
        <p class="page-subtitle">后台订单分页查询与履约：配货、改派仓库、出库发货、自有货车签收与 241mm × 140mm 三联送货单打印</p>
      </div>
      <el-button :icon="Refresh" :loading="listLoading" @click="fetchOrders">刷新列表</el-button>
    </div>

    <div class="filter-bar">
      <div class="filter-item">
        <span class="filter-item__label">订单号</span>
        <el-input v-model="filters.orderNo" clearable placeholder="订单号（模糊）" maxlength="32" style="width: 170px" @keyup.enter="handleSearch" />
      </div>
      <div class="filter-item">
        <span class="filter-item__label">门店 ID</span>
        <el-input v-model="filters.storeId" clearable placeholder="纯数字门店 ID" maxlength="32" style="width: 140px" @keyup.enter="handleSearch" />
      </div>
      <div class="filter-item">
        <span class="filter-item__label">订单状态</span>
        <el-select v-model="filters.status" clearable placeholder="全部" style="width: 140px">
          <el-option v-for="st in ORDER_STATUS_OPTIONS" :key="st" :label="st" :value="st" />
        </el-select>
      </div>
      <div class="filter-item">
        <span class="filter-item__label">配送方式</span>
        <el-select v-model="filters.deliveryType" clearable placeholder="全部" style="width: 150px">
          <el-option v-for="(label, value) in DELIVERY_LABELS" :key="value" :label="label" :value="value" />
        </el-select>
      </div>
      <div class="filter-item">
        <span class="filter-item__label">结算方式</span>
        <el-select v-model="filters.settlementType" clearable placeholder="全部" style="width: 120px">
          <el-option v-for="(label, value) in SETTLEMENT_LABELS" :key="value" :label="label" :value="value" />
        </el-select>
      </div>
      <div class="filter-item">
        <span class="filter-item__label">来源</span>
        <el-select v-model="filters.isProxyOrder" clearable placeholder="全部" style="width: 130px">
          <el-option label="业务员代下单" value="true" />
          <el-option label="门店自下单" value="false" />
        </el-select>
      </div>
      <div class="filter-item">
        <span class="filter-item__label">下单时间</span>
        <el-date-picker
          v-model="dateRange"
          type="datetimerange"
          range-separator="至"
          start-placeholder="开始时间"
          end-placeholder="结束时间"
          value-format="YYYY-MM-DD HH:mm:ss"
          style="width: 360px"
        />
      </div>
      <div class="filter-item">
        <el-button type="primary" :icon="Search" @click="handleSearch">查询</el-button>
        <el-button @click="handleReset">重置</el-button>
      </div>
    </div>

    <el-table v-loading="listLoading" :data="orders" border stripe row-key="id" empty-text="暂无符合条件的订单">
      <el-table-column label="订单号 / 来源" min-width="190">
        <template #default="{ row }">
          <div class="order-no-cell">{{ row.orderNo }}</div>
          <div class="muted">
            ID {{ idText(row.id) }} ·
            <span class="badge" :class="row.proxyOrder ? 'badge--warn' : 'badge--neutral'">
              {{ SOURCE_LABELS[row.source] ?? row.source }}
            </span>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="门店 / 收货人" min-width="180">
        <template #default="{ row }">
          <div class="strong">{{ text(row.storeName) }}</div>
          <div class="muted">门店 {{ idText(row.storeId) }} · {{ text(row.receiverName) }} {{ text(row.receiverPhoneMasked) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="110" align="center">
        <template #default="{ row }"><StatusBadge :status="row.status" /></template>
      </el-table-column>
      <el-table-column label="结算 / 配送" min-width="150">
        <template #default="{ row }">
          <div>{{ SETTLEMENT_LABELS[row.settlementType] ?? row.settlementType }}</div>
          <div class="muted">{{ DELIVERY_LABELS[row.deliveryType] ?? row.deliveryType }}</div>
        </template>
      </el-table-column>
      <el-table-column label="应付 / 已付" width="130" align="right" class-name="col-money">
        <template #default="{ row }">
          <div class="amount-strong">{{ money(row.totalAmount) }}</div>
          <div class="muted">已付 {{ money(row.paidAmount) }}</div>
        </template>
      </el-table-column>
      <el-table-column label="对公核销" width="110" align="center">
        <template #default="{ row }">
          <StatusBadge v-if="row.offlineVerifyStatus && row.offlineVerifyStatus !== 'NOT_REQUIRED'" :status="row.offlineVerifyStatus" />
          <span v-else class="muted">—</span>
        </template>
      </el-table-column>
      <el-table-column prop="createTime" label="下单时间" width="170" />
      <el-table-column v-if="canOperate" label="操作" width="150" fixed="right" class-name="col-op">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">详情 / 履约</el-button>
          <el-button
            v-if="row.status === 'PICKING' || row.status === 'SHIPPED'"
            link
            type="primary"
            @click="openPrintSlip(row.id)"
          >
            打印
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <div class="pagination-bar">
      <el-pagination
        :current-page="page"
        :page-size="size"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        background
        @current-change="handlePageChange"
        @size-change="handleSizeChange"
      />
    </div>

    <!-- 订单详情与履约抽屉 -->
    <el-drawer v-model="detailVisible" title="订单详情与履约" size="940px" class="drawer--lg">
      <div v-loading="detailLoading">
        <div v-if="order" class="order-detail">
          <div class="section-card">
            <div class="order-head">
              <div class="order-head__left">
                <div class="order-no">{{ order.orderNo }}</div>
                <div class="order-tags">
                  <StatusBadge :status="order.status" />
                  <span class="badge badge--neutral">{{ SOURCE_LABELS[order.source] ?? order.source }}</span>
                  <span class="badge badge--info">{{ DELIVERY_LABELS[order.deliveryType] ?? order.deliveryType }}</span>
                  <span class="badge" :class="order.settlementType === 'CREDIT' ? 'badge--warn' : 'badge--neutral'">
                    {{ order.settlementType === 'CREDIT' ? '月结赊销' : '现结' }}
                  </span>
                </div>
              </div>
              <div class="order-actions">
                <el-button v-if="canPick" type="primary" @click="handleStartPicking">开始配货</el-button>
                <el-button v-if="canReassign" plain @click="openReassign">改派仓库</el-button>
                <el-button v-if="canShip" type="primary" @click="openShip">出库发货</el-button>
                <el-button v-if="canConfirmDelivery" type="success" @click="openConfirmDelivery">签收回传</el-button>
                <el-button v-if="canPrint" plain @click="openPrintSlip()">打印三联送货单</el-button>
              </div>
            </div>
            <dl class="drawer-desc order-desc">
              <div><dt>门店</dt><dd>{{ text(order.storeName) }}（ID {{ idText(order.storeId) }}）</dd></div>
              <div><dt>下单用户 / 业务员</dt><dd>{{ idText(order.userId) }} / {{ idText(order.salesmanId) }}</dd></div>
              <div><dt>发货仓</dt><dd>{{ idText(order.warehouseId) }}</dd></div>
              <div><dt>支付方式 / 渠道</dt><dd>{{ text(order.payChannel) }} / 对公核销：{{ text(order.offlineVerifyStatus) }}</dd></div>
              <div><dt>收货人</dt><dd>{{ text(order.receiverName) }} {{ text(order.receiverPhone) }}</dd></div>
              <div><dt>收货地址</dt><dd>{{ text(order.receiverAddress) }}</dd></div>
              <div><dt>下单时间</dt><dd>{{ text(order.createTime) }}</dd></div>
              <div><dt>支付 / 核销时间</dt><dd>{{ text(order.payTime) }} / {{ text(order.offlineVerifyTime) }}</dd></div>
              <div><dt>配货</dt><dd>{{ text(order.pickTime) }}（操作人 {{ idText(order.pickBy) }}）</dd></div>
              <div><dt>出库 / 自动收货</dt><dd>{{ text(order.shippedTime) }} / {{ text(order.autoReceiveAt) }}</dd></div>
              <div><dt>物流单号</dt><dd>{{ text(order.logisticsNo) }}</dd></div>
              <div><dt>司机 / 车牌</dt><dd>{{ text(order.driverName) }} / {{ text(order.driverPlate) }}</dd></div>
              <div>
                <dt>签收凭证</dt>
                <dd>
                  <SecureFileLink
                    v-if="order.deliveryProofUrl"
                    :source="order.deliveryProofUrl"
                    title="签收凭证"
                    label="查看签收凭证"
                  />
                  <span v-else class="muted">—</span>
                </dd>
              </div>
              <div><dt>打印次数 / 改派次数</dt><dd>{{ text(order.printCount) }} / {{ text(order.reassignSeq) }}</dd></div>
              <div><dt>备注</dt><dd>{{ text(order.remark) }}</dd></div>
              <div v-if="order.cancelReason"><dt>取消/退款原因</dt><dd>{{ order.cancelReason }}</dd></div>
            </dl>
          </div>

          <div class="section-card">
            <h4 class="section-card__title">商品明细（主品 / 赠品）</h4>
            <el-table :data="order.items" border stripe>
              <el-table-column label="类型" width="80" align="center">
                <template #default="{ row }">
                  <span v-if="isGiftLine(row.itemType)" class="badge badge--gift badge--solid">赠</span>
                  <span v-else class="muted">主品</span>
                </template>
              </el-table-column>
              <el-table-column label="商品" min-width="220">
                <template #default="{ row }">
                  <div class="strong">{{ row.skuName }}</div>
                  <div class="muted">SKU {{ row.skuId }} · {{ text(row.spec) }}</div>
                </template>
              </el-table-column>
              <el-table-column label="箱数" width="80" align="right" class-name="col-qty">
                <template #default="{ row }">{{ row.qty }}</template>
              </el-table-column>
              <el-table-column label="已退箱数" width="90" align="right" class-name="col-qty">
                <template #default="{ row }">{{ text(row.refundedQty ?? 0) }}</template>
              </el-table-column>
              <el-table-column label="单价" width="110" align="right" class-name="col-money">
                <template #default="{ row }">{{ money(row.unitPrice) }}</template>
              </el-table-column>
              <el-table-column label="价格来源快照" width="130" align="center">
                <template #default="{ row }">{{ priceTypeLabel(row.priceType) }}</template>
              </el-table-column>
              <el-table-column label="行金额" width="120" align="right" class-name="col-money">
                <template #default="{ row }">{{ isGiftLine(row.itemType) ? '0.00（赠品）' : money(row.lineAmount) }}</template>
              </el-table-column>
            </el-table>

            <div class="totals">
              <span>商品金额 <b class="num amount-strong">{{ money(order.goodsAmount) }}</b></span>
              <span>运费 <b class="num amount-strong">{{ money(order.freightAmount) }}</b></span>
              <span>赠品参考价 <b class="num amount-strong">{{ money(order.giftRefAmount) }}</b></span>
              <span>应付总额 <b class="num amount-strong amount-total">{{ money(order.totalAmount) }}</b></span>
              <span>已付 <b class="num amount-strong">{{ money(order.paidAmount) }}</b></span>
              <span>已退 <b class="num amount-strong">{{ money(order.refundedAmount) }}</b></span>
            </div>
          </div>
        </div>
        <el-empty v-else description="订单详情加载失败或不存在" />
      </div>
    </el-drawer>

    <!-- 改派仓库 -->
    <el-dialog v-model="reassignVisible" title="人工改派仓库" width="480px" destroy-on-close>
      <el-alert title="仅 PAID_WAIT_PICK 可改派；库存将原子释放原仓并锁定新仓，任一步失败整体回滚。" type="info" :closable="false" show-icon class="dialog-alert" />
      <el-form label-width="90px">
        <el-form-item label="当前仓库">
          <span>{{ idText(order?.warehouseId) }}</span>
        </el-form-item>
        <el-form-item label="目标仓库">
          <el-select v-model="reassignForm.warehouseId" filterable placeholder="请选择目标仓库" style="width: 100%">
            <el-option v-for="w in warehouses" :key="String(w.id)" :label="`${w.name}（${w.warehouseNo}）`" :value="String(w.id)" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="reassignVisible = false">取消</el-button>
        <el-button type="primary" :loading="reassignSubmitting" @click="submitReassign">确认改派</el-button>
      </template>
    </el-dialog>

    <!-- 出库发货 -->
    <el-dialog v-model="shipVisible" title="出库发货" width="520px" destroy-on-close>
      <el-alert :title="`配送方式：${DELIVERY_LABELS[deliveryType] ?? deliveryType}。出库将实扣锁定库存并进入 SHIPPED。`" type="info" :closable="false" show-icon class="dialog-alert" />
      <el-form :model="shipForm" label-width="100px">
        <el-form-item label="物流单号" :required="deliveryType === 'THIRD_PARTY_LOGISTICS'">
          <el-input v-model="shipForm.logisticsNo" maxlength="64" :disabled="deliveryType !== 'THIRD_PARTY_LOGISTICS'" placeholder="第三方物流必填" />
        </el-form-item>
        <el-form-item label="司机姓名" :required="deliveryType === 'OWN_DELIVERY'">
          <el-input v-model="shipForm.driverName" maxlength="64" :disabled="deliveryType !== 'OWN_DELIVERY'" placeholder="自有货车配送必填" />
        </el-form-item>
        <el-form-item label="司机车牌" :required="deliveryType === 'OWN_DELIVERY'">
          <el-input v-model="shipForm.driverPlate" maxlength="32" :disabled="deliveryType !== 'OWN_DELIVERY'" placeholder="自有货车配送必填" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="shipVisible = false">取消</el-button>
        <el-button type="primary" :loading="shipSubmitting" @click="submitShip">确认出库</el-button>
      </template>
    </el-dialog>

    <!-- 签收单回传 -->
    <el-dialog v-model="deliveryVisible" title="自有货车签收单回传" width="520px" destroy-on-close>
      <el-form label-width="100px">
        <el-form-item label="签收凭证" required>
          <el-input v-model="deliveryProofUrl" maxlength="255" placeholder="https://... 或对象 key（如 delivery/xxx.jpg）" />
          <div class="field-hint">确认送达后订单状态 SHIPPED → RECEIVED。</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="deliveryVisible = false">取消</el-button>
        <el-button type="primary" :loading="deliverySubmitting" @click="submitConfirmDelivery">确认送达</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.order-no-cell {
  font-family: var(--font-num);
  font-weight: 600;
}

.order-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 16px;
}

.order-no {
  font-size: var(--fs-20);
  font-weight: 600;
  color: var(--text-1);
}

.order-tags {
  display: flex;
  gap: 8px;
  margin-top: 8px;
  flex-wrap: wrap;
}

.order-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.order-desc {
  margin: 0;
}

.totals {
  display: flex;
  gap: 24px;
  flex-wrap: wrap;
  justify-content: flex-end;
  margin-top: 14px;
  color: var(--text-3);
  font-size: var(--fs-13);
}

.amount-total {
  font-size: var(--fs-18);
  color: var(--brand-700);
}

.strong {
  font-weight: 600;
}

.dialog-alert {
  margin-bottom: 12px;
}

.filter-item {
  display: flex;
  align-items: center;
  gap: 6px;
}

.filter-item__label {
  font-size: var(--fs-13);
  color: var(--text-3);
  white-space: nowrap;
}
</style>
