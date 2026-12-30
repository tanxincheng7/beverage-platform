package com.beverage.platform.common.enums;

/**
 * 佣金流水类型（biz_dist_commission_ledger.entry_type）：
 * EARN 正数佣金收入 / REVERSAL 负数冲销（退货追回） / PAYOUT 负数提现打款支出（不拆分、不改写原有正数 EARN 行） / ADJUST 人工调整
 */
public enum CommissionLedgerType {
    EARN,
    REVERSAL,
    PAYOUT,
    ADJUST;
}
