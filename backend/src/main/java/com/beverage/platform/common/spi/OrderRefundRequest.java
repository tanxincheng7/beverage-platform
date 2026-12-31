package com.beverage.platform.common.spi;

import java.math.BigDecimal;

/**
 * 线上支付订单原路退款请求（自助秒退与售后退货/破损理赔共用）。
 * 兼容旧 6 参构造（自助秒退场景 paymentId/returnId/bizType/idempotentKey 为 null，由 payment 内部确定性解析）。
 *
 * @param paymentId     明确绑定的原支付单ID（售后场景必传；自助秒退可空由 payment 解析）
 * @param returnId      售后退货单ID（自助秒退为 null）
 * @param bizType       退款业务类型（RefundBizType：ORDER_CANCEL/RETURN_GOODS/DAMAGE_REFUND；可空默认 ORDER_CANCEL）
 * @param idempotentKey 退款幂等键（售后为 refund:{returnId}:ORIGINAL；可空默认 order:instant-refund:{orderId}）
 */
public record OrderRefundRequest(
        Long orderId,
        String orderNo,
        String refundBizNo,
        BigDecimal amount,
        String payChannel,
        String reason,
        Long paymentId,
        Long returnId,
        String bizType,
        String idempotentKey) {

    public OrderRefundRequest(Long orderId, String orderNo, String refundBizNo, BigDecimal amount,
                              String payChannel, String reason) {
        this(orderId, orderNo, refundBizNo, amount, payChannel, reason, null, null, null, null);
    }
}
