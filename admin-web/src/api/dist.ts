import { del, get, post, put } from '@/utils/request'
import type { Id } from '@/types/api'
import type {
  CommissionRulePayload,
  CommissionRuleVo,
  DistConfigVo,
  RelationCreatePayload,
  RelationVo,
  WithdrawPayPayload,
  WithdrawVo
} from '@/types/dist'

const BASE = '/v1/admin/dist'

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

export function getDistConfig(): Promise<DistConfigVo> {
  return get<DistConfigVo>(`${BASE}/config`)
}

export function updateDistConfig(payload: { maxCommissionLevel?: number; commissionClawbackPolicy?: string }): Promise<DistConfigVo> {
  return put<DistConfigVo>(`${BASE}/config`, payload)
}

export function listRelations(): Promise<RelationVo[]> {
  return get<RelationVo[]>(`${BASE}/relations`)
}

export function createRelation(payload: RelationCreatePayload): Promise<RelationVo> {
  return post<RelationVo>(`${BASE}/relations`, payload)
}

export function reparentRelation(id: Id, newParentId: Id | null): Promise<RelationVo> {
  return post<RelationVo>(`${BASE}/relations/${pid(id)}/reparent`, { newParentId })
}

export function listCommissionRules(query: { level?: number; skuId?: Id; status?: string } = {}): Promise<CommissionRuleVo[]> {
  return get<CommissionRuleVo[]>(`${BASE}/commission-rules`, compact({ ...query }))
}

export function createCommissionRule(payload: CommissionRulePayload): Promise<CommissionRuleVo> {
  return post<CommissionRuleVo>(`${BASE}/commission-rules`, payload)
}

export function updateCommissionRule(id: Id, payload: CommissionRulePayload): Promise<CommissionRuleVo> {
  return put<CommissionRuleVo>(`${BASE}/commission-rules/${pid(id)}`, payload)
}

export function deleteCommissionRule(id: Id): Promise<boolean> {
  return del<boolean>(`${BASE}/commission-rules/${pid(id)}`)
}

export function listWithdraws(query: { status?: string; userId?: Id } = {}): Promise<WithdrawVo[]> {
  return get<WithdrawVo[]>(`${BASE}/withdraws`, compact({ ...query }))
}

export function rejectWithdraw(id: Id, reason: string): Promise<WithdrawVo> {
  return post<WithdrawVo>(`${BASE}/withdraws/${pid(id)}/reject`, { reason })
}

export function payWithdraw(id: Id, payload: WithdrawPayPayload): Promise<WithdrawVo> {
  return post<WithdrawVo>(`${BASE}/withdraws/${pid(id)}/pay`, payload)
}
