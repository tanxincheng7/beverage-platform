import { get, post } from '@/utils/request'
import type { Id, PageResultVo } from '@/types/api'
import type {
  CreditAccountVo,
  CreditBillDetailVo,
  CreditBillVo,
  CreditLedgerVo,
  CreditRepaymentVo,
  PrepayLedgerVo,
  RepaymentAllocationItem
} from '@/types/credit'

const BASE = '/v1/admin/credit'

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

export function listCreditAccounts(status?: string): Promise<CreditAccountVo[]> {
  return get<CreditAccountVo[]>(`${BASE}/accounts`, compact({ status }))
}

export function getCreditAccount(storeId: Id): Promise<CreditAccountVo> {
  return get<CreditAccountVo>(`${BASE}/accounts/${pid(storeId)}`)
}

export function openCreditAccount(payload: { storeId: Id; totalCredit: string; remark?: string }): Promise<CreditAccountVo> {
  return post<CreditAccountVo>(`${BASE}/accounts`, payload)
}

export function adjustCreditLimit(
  storeId: Id,
  payload: { totalCredit: string; requestNo: string; remark?: string }
): Promise<CreditAccountVo> {
  return post<CreditAccountVo>(`${BASE}/accounts/${pid(storeId)}/adjust-limit`, payload)
}

export function freezeCreditAccount(storeId: Id, reason?: string): Promise<CreditAccountVo> {
  return post<CreditAccountVo>(`${BASE}/accounts/${pid(storeId)}/freeze`, { reason })
}

export function unfreezeCreditAccount(storeId: Id, reason?: string): Promise<CreditAccountVo> {
  return post<CreditAccountVo>(`${BASE}/accounts/${pid(storeId)}/unfreeze`, { reason })
}

export function listCreditBills(query: { storeId?: Id; status?: string } = {}): Promise<CreditBillVo[]> {
  return get<CreditBillVo[]>(`${BASE}/bills`, compact({ ...query }))
}

export function getCreditBill(id: Id): Promise<CreditBillDetailVo> {
  return get<CreditBillDetailVo>(`${BASE}/bills/${pid(id)}`)
}

export function listCreditRepayments(
  query: { storeId?: Id; status?: string; channel?: string } = {}
): Promise<CreditRepaymentVo[]> {
  return get<CreditRepaymentVo[]>(`${BASE}/repayments`, compact({ ...query }))
}

export function approveCreditRepayment(
  id: Id,
  payload: { remark?: string; allocations?: RepaymentAllocationItem[] }
): Promise<CreditRepaymentVo> {
  return post<CreditRepaymentVo>(`${BASE}/repayments/${pid(id)}/approve`, payload)
}

export function rejectCreditRepayment(id: Id, reason: string): Promise<CreditRepaymentVo> {
  return post<CreditRepaymentVo>(`${BASE}/repayments/${pid(id)}/reject`, { reason })
}

export interface LedgerQuery {
  storeId?: Id
  bizType?: string
  startTime?: string
  endTime?: string
  page?: number
  size?: number
}

/** GET /api/v1/admin/credit/ledgers 后台授信流水分页（只读） */
export function listAdminCreditLedgers(query: LedgerQuery = {}): Promise<PageResultVo<CreditLedgerVo>> {
  return get<PageResultVo<CreditLedgerVo>>(`${BASE}/ledgers`, compact({ ...query }))
}

/** GET /api/v1/admin/credit/prepay-ledgers 后台预存款流水分页（只读） */
export function listAdminPrepayLedgers(query: LedgerQuery = {}): Promise<PageResultVo<PrepayLedgerVo>> {
  return get<PageResultVo<PrepayLedgerVo>>(`${BASE}/prepay-ledgers`, compact({ ...query }))
}
