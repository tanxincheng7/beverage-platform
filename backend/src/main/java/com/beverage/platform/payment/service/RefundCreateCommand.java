package com.beverage.platform.payment.service;

import java.math.BigDecimal;

/**
 * 退款创建命令：自助秒退由 RefundTriggerSpiImpl 解析并绑定 paymentId 后构造；售后退货退款复用。
 * paymentId 必填：退款强绑定到具体支付单（按 payment_id 独立核验累计退款上限）；
 * idempotentKey 必须为服务端确定性键（禁止时间戳/随机数），outRefundNo 全局唯一（V4 唯一索引）；
 * returnId 非空表示售后售后退款（biz_refund_record.return_id），退款成功时触发 ReturnRefundCompletedHook。
 */
public record RefundCreateCommand(
        Long paymentId,
        Long orderId,
        String payChannel,
        String idempotentKey,
        String outRefundNo,
        BigDecimal amount,
        String bizType,
        String refundType,
        String reason,
        Long returnId) {

    public RefundCreateCommand(Long paymentId, Long orderId, String payChannel, String idempotentKey,
                               String outRefundNo, BigDecimal amount, String bizType, String refundType,
                               String reason) {
        this(paymentId, orderId, payChannel, idempotentKey, outRefundNo, amount, bizType, refundType, reason, null);
    }
}
