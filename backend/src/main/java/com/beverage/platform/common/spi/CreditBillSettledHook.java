package com.beverage.platform.common.spi;

/**
 * 赊销账单结清钩子 SPI（common 侧接口，由后续 dist 佣金解锁等模块实现）。
 * 账单首次进入 SETTLED（全部欠款结清）时在还款核销/退货冲抵同一事务内同步调用；
 * PART_PAID 不触发。无实现时调用方跳过，不报错。
 */
public interface CreditBillSettledHook {

    void onBillSettled(CreditBillSettledEvent event);
}
