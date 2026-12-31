package com.beverage.platform.common.spi;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 售后退货/破损理赔完成事件（退货单进入 COMPLETED 时在完成事务内发布；供 Task 2.3 dist 佣金扣回接入）。
 *
 * @param orderId             订单ID
 * @param returnId            退货单ID
 * @param returnMainAmount    本次主品应退金额（goods_refund_amount，未扣赠品/运费）
 * @param orderMainPaidAmount 原订单主品实付净额（order.goods_amount，不含运费）
 * @param fullOrderReturn     本次完成后是否整单主品全部退清
 * @param completedAt         完成时间
 */
public record OrderReturnCompletedEvent(
        Long orderId,
        Long returnId,
        BigDecimal returnMainAmount,
        BigDecimal orderMainPaidAmount,
        boolean fullOrderReturn,
        LocalDateTime completedAt) {
}
