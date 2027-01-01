import type { Id } from './api'

export interface PageResultVo<T> {
  records: T[]
  total: number
  page: number
  size: number
}

export interface WarehouseBatchDeleteVo {
  deleted: number
}

export interface WarehouseVo {
  id: Id
  warehouseNo: string
  name: string
  type: string | null
  provinceCode: string | null
  cityCode: string | null
  address: string | null
  contactName: string | null
  contactPhone: string | null
  isDefault: boolean
  sort: number | null
  status: string
  createTime: string | null
  updateTime: string | null
}

export interface WarehouseSavePayload {
  warehouseNo: string
  name: string
  type?: string
  provinceCode?: string
  cityCode?: string
  address?: string
  contactName?: string
  contactPhone?: string
  isDefault?: boolean
  sort?: number
  status?: string
}

export interface CoverageVo {
  id: Id
  warehouseId: Id
  provinceCode: string
  cityCode: string | null
  priority: number | null
  status: number
  createTime: string | null
}

export interface CoverageCreatePayload {
  provinceCode: string
  cityCode?: string
  priority?: number
}

export interface RegionRule {
  provinceCode: string
  cityCode?: string
  fee?: string
}

export interface FreightTemplateVo {
  id: Id
  name: string
  chargeType: string
  baseFee: string | null
  freeThreshold: string | null
  regionRules: RegionRule[] | null
  status: number
  createTime: string | null
  updateTime: string | null
}

export interface FreightTemplateSavePayload {
  name: string
  chargeType: string
  baseFee?: string | null
  freeThreshold?: string | null
  regionRules?: RegionRule[] | null
  status?: number
}

export interface WarehouseStockVo {
  id: Id
  warehouseId: Id
  warehouseName: string
  skuId: Id
  physicalQty: number
  lockedQty: number
  availableQty: number
  scrapQty: number
  version: number | null
  updateTime: string | null
}

export interface StockLogVo {
  id: Id
  warehouseId: Id
  skuId: Id
  logType: string
  changeQty: number
  beforeQty: number
  afterQty: number
  bizType: string | null
  bizNo: string | null
  operatorId: Id | null
  remark: string | null
  idempotentKey: string | null
  createTime: string | null
}

export interface StockPurchaseInPayload {
  warehouseId: Id
  skuId: Id
  qty: number
  bizNo: string
  remark?: string
}

export interface StockAdjustPayload {
  warehouseId: Id
  skuId: Id
  deltaQty: number
  bizNo: string
  remark?: string
}

export interface StockSnapshot {
  warehouseId: Id
  skuId: Id
  physicalQty: number
  lockedQty: number
  availableQty: number
  scrapQty: number
  [key: string]: unknown
}

export interface TransferItem {
  skuId: Id
  qty: number
}

export interface StockTransferVo {
  id: Id
  transferNo: string
  fromWarehouseId: Id
  toWarehouseId: Id
  items: TransferItem[]
  totalQty: number | null
  status: string
  operatorId: Id | null
  shippedTime: string | null
  receivedTime: string | null
  remark: string | null
  createTime: string | null
  updateTime: string | null
}

export interface TransferCreatePayload {
  fromWarehouseId: Id
  toWarehouseId: Id
  items: TransferItem[]
  remark?: string
}
