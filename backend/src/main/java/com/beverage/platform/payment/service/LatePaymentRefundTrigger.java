package com.beverage.platform.payment.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.beverage.platform.payment.entity.PaymentRecord;

/**
 * 迟到支付/重复扣款自动原路退款（订单已取消/已由其他方式支付/还款单已结清后渠道仍扣款成功）：
 * 首次落 outbox（幂等键 refund:late-pay:{paymentId}，out_refund_no = paymentNo + ":late"）；
 * 已存在 FAILED 退款单时由 RefundService 统一“先查单确认旧尝试未成功 → 派生 :late:{seq} 新尝试”，超限转 ERROR ALERT。
 */
@Component
public class LatePaymentRefundTrigger {

    private static final Logger log = LoggerFactory.getLogger(LatePaymentRefundTrigger.class);

    private final RefundService refundService;

    public LatePaymentRefundTrigger(RefundService refundService) {
        this.refundService = refundService;
    }

    public void trigger(PaymentRecord payment) {
        if (payment == null || payment.getOrderId() == null) {
            return;
        }
        try {
            refundService.triggerLatePaymentRefund(payment);
        } catch (RuntimeException e) {
            log.error("late payment auto refund failed paymentNo={} error={}",
                    payment.getPaymentNo(), RefundService.errorSummary(e));
        }
    }
}
