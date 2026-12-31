package com.beverage.platform.common.spi;

import java.util.List;

/**
 * 赊销账单结清事件（账单首次进入 SETTLED 时，在核销事务内同步发布）。
 * PART_PAID 不发布；判断账单放在事件中而不是只传 billId，避免监听方跨模块查表。
 */
public record CreditBillSettledEvent(
        Long billId,
        Long accountId,
        Long storeId,
        String billMonth,
        List<Long> orderIds) {
}
