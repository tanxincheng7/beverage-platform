<script setup lang="ts">
import { ref } from 'vue'
import WarehouseList from './WarehouseList.vue'
import CoveragePanel from './CoveragePanel.vue'
import FreightTemplatePanel from './FreightTemplatePanel.vue'
import StockPanel from './StockPanel.vue'
import StockLogPanel from './StockLogPanel.vue'
import TransferPanel from './TransferPanel.vue'

const activeTab = ref('warehouses')
</script>

<template>
  <div class="page-card">
    <div class="page-header">
      <div>
        <h2 class="page-title">仓储与库存</h2>
        <p class="page-subtitle">仓库档案、覆盖区域、运费模板、实时库存、库存流水与调拨单（对接 /api/v1/admin/warehouses）</p>
      </div>
    </div>
    <el-tabs v-model="activeTab">
      <el-tab-pane label="仓库档案" name="warehouses">
        <WarehouseList v-if="activeTab === 'warehouses'" />
      </el-tab-pane>
      <el-tab-pane label="覆盖区域" name="coverages">
        <CoveragePanel v-if="activeTab === 'coverages'" />
      </el-tab-pane>
      <el-tab-pane label="运费模板" name="freight">
        <FreightTemplatePanel v-if="activeTab === 'freight'" />
      </el-tab-pane>
      <el-tab-pane label="实时库存" name="stocks">
        <StockPanel v-if="activeTab === 'stocks'" />
      </el-tab-pane>
      <el-tab-pane label="库存流水" name="logs">
        <StockLogPanel v-if="activeTab === 'logs'" />
      </el-tab-pane>
      <el-tab-pane label="调拨单" name="transfers">
        <TransferPanel v-if="activeTab === 'transfers'" />
      </el-tab-pane>
    </el-tabs>
  </div>
</template>
