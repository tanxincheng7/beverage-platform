import { get } from '@/utils/request'
import type { CreditAccountVo } from '@/types/credit'

/** 仅门店 OWNER 可访问；未开户返回 404 CREDIT_404_001，使用 silent=true 交由页面转换为“未开户”状态 */
export function getStoreCreditAccount(silent = true): Promise<CreditAccountVo> {
  return get<CreditAccountVo>('/api/v1/store/credit/account', undefined, silent)
}
