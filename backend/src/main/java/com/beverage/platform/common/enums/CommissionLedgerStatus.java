package com.beverage.platform.common.enums;

/**
 * 佣金流水状态（biz_dist_commission_ledger.status）：
 * WAIT_REPAYMENT 赊销待回款结清 / WAIT_AFTER_SALE 待过售后期（含账单已结清但未过售后期）
 * / AVAILABLE 已解锁可提现（已计入 biz_commission_account.available_balance）
 * / LOCKED_CLAWBACK 退货原子锁回待冲销 / WITHDRAWN 已打款覆盖的兼容终态（退货时保持不变并另插负数 REVERSAL）
 * / INVALID 未解锁作废 / REVERSAL 冲销流水终态 / PAID 提现 PAYOUT 支出流水终态
 */
public enum CommissionLedgerStatus {
    WAIT_REPAYMENT,
    WAIT_AFTER_SALE,
    AVAILABLE,
    LOCKED_CLAWBACK,
    WITHDRAWN,
    INVALID,
    REVERSAL,
    PAID;
}
