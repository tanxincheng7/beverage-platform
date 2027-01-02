import { get, post } from '@/utils/request'
import { toPayloadId } from '@/types/api'
import type { Id } from '@/types/api'
import type {
  CreditAccountVo,
  CreditBillDetailVo,
  CreditBillVo,
  CreditLedgerVo,
  CreditRepaymentVo,
  OfflineRepaymentRequest,
  OnlineRepaymentRequest,
  OnlineRepaymentVo,
  PrepayAccountVo,
  PrepayLedgerVo
} from '@/types/credit'

/** 仅门店 OWNER 可访问；未开户返回 404 CREDIT_404_001，使用 silent=true 交由页面转换为“未开户”状态 */
export function getStoreCreditAccount(silent = true): Promise<CreditAccountVo> {
  return get<CreditAccountVo>('/api/v1/store/credit/account', undefined, silent)
}

export function listCreditBills(status?: string): Promise<CreditBillVo[]> {
  return get<CreditBillVo[]>('/api/v1/store/credit/bills', status ? { status } : undefined)
}

export function getCreditBillDetail(billId: Id): Promise<CreditBillDetailVo> {
  return get<CreditBillDetailVo>(`/api/v1/store/credit/bills/${encodeURIComponent(String(billId))}`)
}

export function listCreditLedger(): Promise<CreditLedgerVo[]> {
  return get<CreditLedgerVo[]>('/api/v1/store/credit/ledger')
}

export function getPrepayAccount(silent = true): Promise<PrepayAccountVo> {
  return get<PrepayAccountVo>('/api/v1/store/credit/prepay', undefined, silent)
}

export function listPrepayLedger(): Promise<PrepayLedgerVo[]> {
  return get<PrepayLedgerVo[]>('/api/v1/store/credit/prepay/ledger')
}

export function listCreditRepayments(status?: string): Promise<CreditRepaymentVo[]> {
  return get<CreditRepaymentVo[]>('/api/v1/store/credit/repayments', status ? { status } : undefined)
}

export function getCreditRepayment(repaymentId: Id): Promise<CreditRepaymentVo> {
  return get<CreditRepaymentVo>(`/api/v1/store/credit/repayments/${encodeURIComponent(String(repaymentId))}`)
}

export function createOnlineRepayment(payload: OnlineRepaymentRequest, silent = false): Promise<OnlineRepaymentVo> {
  return post<OnlineRepaymentVo>('/api/v1/store/credit/repayments/online', payload, silent)
}

export function createOfflineRepayment(payload: OfflineRepaymentRequest, silent = false): Promise<CreditRepaymentVo> {
  return post<CreditRepaymentVo>('/api/v1/store/credit/repayments/offline', payload, silent)
}

/** 可选辅助：提交还款时保持 requestNo 幂等，金额由后端核销以实际到账为准 */
export function buildRepaymentRequestNo(prefix = 'REPAY'): string {
  const stamp = Date.now().toString(36).toUpperCase()
  let random = ''
  for (let i = 0; i < 4; i += 1) {
    random += Math.floor(Math.random() * 10).toString()
  }
  return `${prefix}-${stamp}-${random}`
}

export { toPayloadId }
