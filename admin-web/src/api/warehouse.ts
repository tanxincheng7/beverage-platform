import { del, get, post, put } from '@/utils/request'
import type { Id } from '@/types/api'
import type {
  CoverageCreatePayload,
  CoverageVo,
  FreightTemplateSavePayload,
  FreightTemplateVo,
  PageResultVo,
  StockAdjustPayload,
  StockLogVo,
  StockPurchaseInPayload,
  StockSnapshot,
  StockTransferVo,
  TransferCreatePayload,
  WarehouseBatchDeleteVo,
  WarehouseSavePayload,
  WarehouseStockVo,
  WarehouseVo
} from '@/types/warehouse'

const BASE = '/v1/admin/warehouses'

function pid(id: Id): string {
  return encodeURIComponent(String(id))
}

function compact(query: Record<string, unknown>): Record<string, unknown> {
  const result: Record<string, unknown> = {}
  Object.entries(query).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== '') {
      result[key] = value
    }
  })
  return result
}

export function listWarehouses(query: { status?: string; keyword?: string } = {}): Promise<WarehouseVo[]> {
  return get<WarehouseVo[]>(BASE, compact({ ...query }))
}

export function createWarehouse(payload: WarehouseSavePayload): Promise<WarehouseVo> {
  return post<WarehouseVo>(BASE, payload)
}

export function updateWarehouse(id: Id, payload: WarehouseSavePayload): Promise<WarehouseVo> {
  return put<WarehouseVo>(`${BASE}/${pid(id)}`, payload)
}

export function batchDeleteWarehouses(ids: Id[]): Promise<WarehouseBatchDeleteVo> {
  return post<WarehouseBatchDeleteVo>(`${BASE}/batch-delete`, { ids })
}

export function listCoverages(warehouseId: Id): Promise<CoverageVo[]> {
  return get<CoverageVo[]>(`${BASE}/${pid(warehouseId)}/coverages`)
}

export function createCoverage(warehouseId: Id, payload: CoverageCreatePayload): Promise<CoverageVo> {
  return post<CoverageVo>(`${BASE}/${pid(warehouseId)}/coverages`, payload)
}

export function deleteCoverage(coverageId: Id): Promise<void> {
  return del<void>(`${BASE}/coverages/${pid(coverageId)}`)
}

export function listFreightTemplates(): Promise<FreightTemplateVo[]> {
  return get<FreightTemplateVo[]>(`${BASE}/freight-templates`)
}

export function createFreightTemplate(payload: FreightTemplateSavePayload): Promise<FreightTemplateVo> {
  return post<FreightTemplateVo>(`${BASE}/freight-templates`, payload)
}

export function updateFreightTemplate(id: Id, payload: FreightTemplateSavePayload): Promise<FreightTemplateVo> {
  return put<FreightTemplateVo>(`${BASE}/freight-templates/${pid(id)}`, payload)
}

export function batchDeleteFreightTemplates(ids: Id[]): Promise<WarehouseBatchDeleteVo> {
  return post<WarehouseBatchDeleteVo>(`${BASE}/freight-templates/batch-delete`, { ids })
}

export function purchaseInStock(payload: StockPurchaseInPayload): Promise<StockSnapshot> {
  return post<StockSnapshot>(`${BASE}/stocks/purchase-in`, payload)
}

export function adjustStock(payload: StockAdjustPayload): Promise<StockSnapshot> {
  return post<StockSnapshot>(`${BASE}/stocks/adjust`, payload)
}

export function pageStocks(query: {
  warehouseId?: Id
  skuId?: Id
  lowStockThreshold?: number
  page?: number
  size?: number
}): Promise<PageResultVo<WarehouseStockVo>> {
  return get<PageResultVo<WarehouseStockVo>>(`${BASE}/stocks`, compact({ ...query }))
}

export function pageStockLogs(query: {
  warehouseId?: Id
  skuId?: Id
  logType?: string
  bizNo?: string
  page?: number
  size?: number
}): Promise<PageResultVo<StockLogVo>> {
  return get<PageResultVo<StockLogVo>>(`${BASE}/stock-logs`, compact({ ...query }))
}

export function createTransfer(payload: TransferCreatePayload): Promise<StockTransferVo> {
  return post<StockTransferVo>(`${BASE}/transfers`, payload)
}

export function getTransfer(id: Id): Promise<StockTransferVo> {
  return get<StockTransferVo>(`${BASE}/transfers/${pid(id)}`)
}

export function pageTransfers(query: {
  status?: string
  fromWarehouseId?: Id
  toWarehouseId?: Id
  page?: number
  size?: number
}): Promise<PageResultVo<StockTransferVo>> {
  return get<PageResultVo<StockTransferVo>>(`${BASE}/transfers`, compact({ ...query }))
}

export function shipTransfer(id: Id): Promise<StockTransferVo> {
  return post<StockTransferVo>(`${BASE}/transfers/${pid(id)}/ship`)
}

export function receiveTransfer(id: Id): Promise<StockTransferVo> {
  return post<StockTransferVo>(`${BASE}/transfers/${pid(id)}/receive`)
}

export function cancelTransfer(id: Id): Promise<StockTransferVo> {
  return post<StockTransferVo>(`${BASE}/transfers/${pid(id)}/cancel`)
}
