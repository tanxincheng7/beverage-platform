import { get, post } from '@/utils/request'
import type { CommissionAccountVo, CommissionLedgerVo, TeamVo, WithdrawCreateRequest, WithdrawVo } from '@/types/dist'

export function getMyCommissionAccount(silent = false): Promise<CommissionAccountVo> {
  return get<CommissionAccountVo>('/api/v1/dist/me/commission-account', undefined, silent)
}

export function getMyTeam(): Promise<TeamVo> {
  return get<TeamVo>('/api/v1/dist/me/team')
}

export function listMyCommissionLedger(
  params: { status?: string; entryType?: string } = {},
  silent = false
): Promise<CommissionLedgerVo[]> {
  return get<CommissionLedgerVo[]>('/api/v1/dist/me/commission-ledger', { ...params }, silent)
}

export function listMyWithdraws(): Promise<WithdrawVo[]> {
  return get<WithdrawVo[]>('/api/v1/dist/me/withdraws')
}

export function createWithdraw(payload: WithdrawCreateRequest, silent = false): Promise<WithdrawVo> {
  return post<WithdrawVo>('/api/v1/dist/me/withdraws', payload, silent)
}
