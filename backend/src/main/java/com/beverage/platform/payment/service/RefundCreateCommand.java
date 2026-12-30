package com.beverage.platform.payment.service;

import java.math.BigDecimal;

/**
 * 退款创建命令：自助秒退由 RefundTriggerSpiImpl 构造；后续 Sprint 2 退货退款复用。
 * idempotentKey 必须为服务端确定性键（禁止时间戳/随机数），outRefundNo 全局唯一（V4 唯一索引）。
 */
public record RefundCreateCommand(
        Long orderId,
        String payChannel,
        String idempotentKey,
        String outRefundNo,
        BigDecimal amount,
        String bizType,
        String refundType,
        String reason) {
}
