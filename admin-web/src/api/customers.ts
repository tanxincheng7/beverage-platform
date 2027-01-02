import { get, post } from '@/utils/request'
import type { Id } from '@/types/api'
import type {
  AssignSalesmanPayload,
  HandoverPayload,
  HandoverResultVo,
  SalesmanOptionVo,
  StoreAuditPayload,
  StoreDetailVo,
  StoreListQuery
} from '@/types/customer'

function compactParams(query: Record<string, unknown>): Record<string, unknown> {
  const result: Record<string, unknown> = {}
  Object.entries(query).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== '') {
      result[key] = value
    }
  })
  return result
}

function pathId(id: Id): string {
  return encodeURIComponent(String(id))
}

/** GET /api/v1/admin/customers/stores?authStatus=&keyword=&salesmanId=（后端返回 StoreDetailVo[]，id DESC） */
export function listAdminStores(query: StoreListQuery = {}): Promise<StoreDetailVo[]> {
  return get<StoreDetailVo[]>('/v1/admin/customers/stores', compactParams({ ...query }))
}

/** GET /api/v1/admin/customers/stores/{storeId} */
export function getAdminStore(storeId: Id): Promise<StoreDetailVo> {
  return get<StoreDetailVo>(`/v1/admin/customers/stores/${pathId(storeId)}`)
}

/** POST /api/v1/admin/customers/stores/{storeId}/audit（仅 PENDING 可审核） */
export function auditStore(storeId: Id, payload: StoreAuditPayload): Promise<StoreDetailVo> {
  return post<StoreDetailVo>(`/v1/admin/customers/stores/${pathId(storeId)}/audit`, payload)
}

/** POST /api/v1/admin/customers/stores/{storeId}/assign-salesman（跨区 409 STORE_409_002） */
export function assignSalesman(storeId: Id, payload: AssignSalesmanPayload): Promise<StoreDetailVo> {
  return post<StoreDetailVo>(`/v1/admin/customers/stores/${pathId(storeId)}/assign-salesman`, payload)
}

/** POST /api/v1/admin/customers/handover（SUPER_ADMIN / SALES_MANAGER） */
export function handoverStores(payload: HandoverPayload): Promise<HandoverResultVo> {
  return post<HandoverResultVo>('/v1/admin/customers/handover', payload)
}

/** GET /api/v1/admin/customers/salesmen 启用业务员下拉选项（手机号脱敏） */
export function listSalesmen(): Promise<SalesmanOptionVo[]> {
  return get<SalesmanOptionVo[]>('/v1/admin/customers/salesmen')
}
