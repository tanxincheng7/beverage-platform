<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, Printer } from '@element-plus/icons-vue'
import { getDeliverySlip } from '@/api/orders'
import type { DeliverySlipVo } from '@/types/order'
import { encodeCode128B } from '@/utils/code128'
import { money, text } from '@/utils/format'

const route = useRoute()
const router = useRouter()

const loading = ref(true)
const errorMessage = ref('')
const slip = ref<DeliverySlipVo | null>(null)
const mode = ref<'roll' | 'a4'>('roll')

const COPY_TITLES = ['存根联', '客户联', '回单联']
const DELIVERY_LABELS: Record<string, string> = {
  THIRD_PARTY_LOGISTICS: '第三方物流',
  OWN_DELIVERY: '自有货车',
  STORE_PICKUP: '门店自提'
}

const barcode = computed(() => encodeCode128B(slip.value?.orderNo ?? ' '))
const pageCss = computed(() =>
  mode.value === 'a4' ? '@page { size: A4 portrait; margin: 8mm; }' : '@page { size: 241mm 140mm; margin: 0; }'
)

function syncPrintStyle(): void {
  let el = document.getElementById('delivery-print-page-rule')
  if (!el) {
    el = document.createElement('style')
    el.id = 'delivery-print-page-rule'
    document.head.appendChild(el)
  }
  el.textContent = pageCss.value
  document.documentElement.classList.toggle('a4-mode', mode.value === 'a4')
}

watch(mode, () => {
  syncPrintStyle()
})

async function loadSlip(): Promise<void> {
  loading.value = true
  errorMessage.value = ''
  try {
    slip.value = await getDeliverySlip(String(route.params.orderId ?? ''))
  } catch {
    slip.value = null
    errorMessage.value = '送货单数据加载失败（仅 PICKING/SHIPPED 状态订单可打印，或订单不存在/无权限）'
  } finally {
    loading.value = false
  }
}

function handlePrint(): void {
  window.print()
}

function goBack(): void {
  if (window.opener) {
    window.close()
  } else {
    void router.push('/orders')
  }
}

onMounted(() => {
  syncPrintStyle()
  void loadSlip()
})

onBeforeUnmount(() => {
  document.documentElement.classList.remove('a4-mode')
  document.getElementById('delivery-print-page-rule')?.remove()
})
</script>

<template>
  <div class="delivery-print-page">
    <div class="print-toolbar no-print">
      <el-button :icon="ArrowLeft" @click="goBack">返回</el-button>
      <el-radio-group v-model="mode">
        <el-radio-button value="roll">241mm × 140mm 连续纸三联</el-radio-button>
        <el-radio-button value="a4">A4 等分三联（缩放 70%）</el-radio-button>
      </el-radio-group>
      <el-button type="primary" :icon="Printer" :disabled="!slip" @click="handlePrint">打印送货单</el-button>
      <span v-if="slip" class="muted">打印次数：{{ slip.printCount }}（每次调用后端打印接口 print_count 原子 +1）</span>
    </div>

    <div v-if="loading" class="state-box no-print">正在加载送货单数据…</div>
    <div v-else-if="errorMessage" class="state-box no-print">{{ errorMessage }}</div>

    <div v-else-if="slip" class="sheet-wrap" :class="{ 'sheet-wrap--a4': mode === 'a4' }">
      <div class="delivery-sheet" :class="{ 'delivery-sheet--a4': mode === 'a4' }">
        <div v-for="(copyTitle, copyIndex) in COPY_TITLES" :key="copyTitle" class="copy">
          <div class="copy-head">
            <div class="copy-title">饮料整箱订货送货单</div>
            <div class="copy-sub">
              <span class="copy-label">{{ copyTitle }}</span>
              <span class="sheet-no">{{ slip.orderNo }}</span>
            </div>
          </div>

          <div class="barcode-block">
            <svg
              class="barcode-svg"
              :viewBox="`0 0 ${barcode.modules} 34`"
              preserveAspectRatio="none"
              role="img"
              aria-label="Code128 条码"
            >
              <rect
                v-for="(bar, bi) in barcode.bars"
                :key="bi"
                :x="bar.x"
                y="0"
                :width="bar.width"
                height="34"
                fill="#000"
              />
            </svg>
            <div class="barcode-text sheet-no">{{ slip.orderNo }}</div>
          </div>

          <table class="meta-table">
            <tbody>
              <tr>
                <td class="label">下单时间</td>
                <td>{{ text(slip.createTime) }}</td>
                <td class="label">配送方式</td>
                <td>{{ DELIVERY_LABELS[slip.deliveryType ?? ''] ?? text(slip.deliveryType) }}</td>
              </tr>
              <tr>
                <td class="label">{{ slip.shippedAt ? '发货时间' : '打印时间' }}</td>
                <td>{{ slip.shippedAt ? text(slip.shippedAt) : text(slip.printedAt) }}</td>
                <td class="label">打印次数</td>
                <td>{{ slip.printCount }}</td>
              </tr>
              <tr>
                <td class="label">门店</td>
                <td colspan="3">{{ text(slip.storeName) }}</td>
              </tr>
              <tr>
                <td class="label">收货人</td>
                <td>{{ text(slip.receiverName) }} {{ text(slip.receiverPhone) }}</td>
                <td class="label">发货仓</td>
                <td>{{ text(slip.warehouseName) }}</td>
              </tr>
              <tr>
                <td class="label">收货地址</td>
                <td colspan="3">{{ text(slip.receiverAddress) }}</td>
              </tr>
            </tbody>
          </table>

          <table class="items-table">
            <thead>
              <tr>
                <th class="col-name">品名 / 规格</th>
                <th class="col-qty">箱数</th>
                <th class="col-price">单价</th>
                <th class="col-amount">金额</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(item, index) in slip.items" :key="index" :class="{ 'gift-row': item.itemType === 'GIFT' }">
                <td class="col-name">
                  <span v-if="item.itemType === 'GIFT'" class="gift-mark">[赠品]</span>
                  {{ item.skuName }}<span v-if="item.spec"> / {{ item.spec }}</span>
                </td>
                <td class="col-qty">{{ item.qty }}</td>
                <td class="col-price">{{ money(item.unitPrice) }}</td>
                <td class="col-amount">{{ money(item.lineAmount) }}</td>
              </tr>
            </tbody>
            <tfoot>
              <tr>
                <td colspan="2" class="label">商品金额：{{ money(slip.goodsAmount) }}　运费：{{ money(slip.freightAmount) }}</td>
                <td colspan="2" class="total">应付合计：{{ money(slip.totalAmount) }}</td>
              </tr>
            </tfoot>
          </table>

          <div class="remark-line">备注：{{ text(slip.remark) }}　业务员：{{ text(slip.salesmanId) }}　司机：{{ text(slip.driverName) }} {{ text(slip.driverPlate) }}　物流单号：{{ text(slip.logisticsNo) }}</div>

          <div class="receiver-line">
            <span v-if="copyIndex === 0">制单人：____________　仓管：____________</span>
            <span v-else>收货人签字：________________　日期：______________</span>
          </div>
          <div class="notice-line">签收说明：签收前请核对箱数与外包装，如有漏液、破损请当场拍照并注明；签收后恕不负责。本单为 241mm×140mm 三联连续纸格式（存根联/客户联/回单联）。</div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.delivery-print-page {
  min-height: 100vh;
  padding: 16px;
  background: var(--bg-page);
}

.print-toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 16px;
}

.state-box {
  padding: 40px;
  text-align: center;
  color: var(--text-3);
  background: var(--bg-surface);
  border: 1px solid var(--border-subtle);
  border-radius: var(--r-lg);
}

.sheet-wrap {
  overflow: auto;
  background: var(--bg-surface);
  padding: 8px;
  border: 1px solid var(--border-subtle);
  border-radius: var(--r-md);
  width: fit-content;
}

.sheet-wrap--a4 {
  width: min-content;
}

.delivery-sheet {
  width: 241mm;
  height: 140mm;
  display: flex;
  background: #fff;
  color: #000;
  font-family: 'SimSun', 'Noto Sans SC', monospace;
  font-size: 9pt;
  line-height: 1.25;
}

.delivery-sheet--a4 {
  transform: scale(0.7);
  transform-origin: top left;
}

.copy {
  width: 80.33mm;
  height: 140mm;
  box-sizing: border-box;
  padding: 2mm 2.5mm;
  border-right: 0.2mm dashed #000;
  overflow: hidden;
}

.copy:last-child {
  border-right: none;
}

.copy-head {
  text-align: center;
  margin-bottom: 0.8mm;
}

.copy-title {
  font-size: 11pt;
  font-weight: bold;
  letter-spacing: 0.3mm;
}

.copy-sub {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 0.4mm;
}

.copy-label {
  font-weight: bold;
  border: 0.2mm solid #000;
  padding: 0 1mm;
}

.sheet-no {
  letter-spacing: 0.2mm;
  font-family: 'Courier New', monospace;
}

.barcode-block {
  margin: 0.5mm 0 0.8mm;
  text-align: center;
}

.barcode-svg {
  width: 100%;
  height: 10mm;
  display: block;
}

.barcode-text {
  font-size: 8pt;
  letter-spacing: 0.4mm;
}

.meta-table,
.items-table {
  width: 100%;
  border-collapse: collapse;
  table-layout: fixed;
}

.meta-table td,
.items-table th,
.items-table td {
  border: 0.2mm solid #000;
  padding: 0.4mm 0.8mm;
  word-break: break-all;
}

.meta-table .label {
  width: 16%;
  font-weight: bold;
  background: transparent;
}

.items-table {
  margin-top: 0.8mm;
}

.items-table th {
  font-size: 8pt;
  font-weight: bold;
}

.items-table thead {
  display: table-header-group;
}

.items-table tr {
  page-break-inside: avoid;
}

.col-name {
  width: 46%;
}

.col-qty {
  width: 12%;
  text-align: right;
}

.col-price,
.col-amount {
  width: 21%;
  text-align: right;
}

.items-table tfoot td {
  font-weight: bold;
}

.items-table tfoot .total {
  text-align: right;
}

.gift-row {
  font-style: italic;
}

.gift-mark {
  font-weight: bold;
}

.remark-line {
  margin-top: 0.6mm;
  font-size: 8pt;
}

.receiver-line {
  margin-top: 1.2mm;
  font-size: 8.5pt;
}

.notice-line {
  margin-top: 0.6mm;
  font-size: 7pt;
  line-height: 1.2;
}

@media print {
  :global(html),
  :global(body) {
    margin: 0;
    padding: 0;
    background: #fff;
  }

  :global(html) {
    width: 241mm;
    height: 140mm;
  }

  :global(html.a4-mode) {
    width: auto;
    height: auto;
  }

  .no-print {
    display: none !important;
  }

  .delivery-print-page {
    padding: 0;
    background: #fff;
    min-height: 0;
  }

  .sheet-wrap {
    padding: 0;
    border: none;
    border-radius: 0;
    overflow: visible;
  }

  .sheet-wrap--a4 {
    width: auto;
    overflow: hidden;
  }

  .delivery-sheet {
    page-break-after: always;
  }

  .delivery-sheet:last-child {
    page-break-after: auto;
  }

  .delivery-sheet--a4 {
    transform: scale(0.7);
    transform-origin: top left;
  }
}
</style>
