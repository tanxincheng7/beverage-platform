import { get, post } from '@/utils/request'
import type { Id } from '@/types/api'
import type { CoordinateSubmitVo, VisitVo } from '@/types/sfa'

const BASE = '/v1/admin/sfa'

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

export function listVisits(query: { status?: string; salesmanId?: Id; storeId?: Id } = {}): Promise<VisitVo[]> {
  return get<VisitVo[]>(`${BASE}/visits`, compact({ ...query }))
}

export function auditVisit(id: Id, status: 'APPROVED' | 'REJECTED', auditRemark?: string): Promise<VisitVo> {
  return post<VisitVo>(`${BASE}/visits/${pid(id)}/audit`, { status, auditRemark })
}

export function listStoreCoordinates(query: { status?: string; storeId?: Id } = {}): Promise<CoordinateSubmitVo[]> {
  return get<CoordinateSubmitVo[]>(`${BASE}/store-coordinates`, compact({ ...query }))
}

export function approveCoordinate(id: Id): Promise<CoordinateSubmitVo> {
  return post<CoordinateSubmitVo>(`${BASE}/store-coordinates/${pid(id)}/approve`)
}

export function rejectCoordinate(id: Id, auditRemark: string): Promise<CoordinateSubmitVo> {
  return post<CoordinateSubmitVo>(`${BASE}/store-coordinates/${pid(id)}/reject`, { auditRemark })
}
