package com.beverage.platform.payment.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.beverage.platform.common.enums.PaymentBizType;
import com.beverage.platform.common.enums.RefundBizType;
import com.beverage.platform.common.enums.RefundType;
import com.beverage.platform.payment.entity.PaymentRecord;
import com.beverage.platform.payment.support.PaymentAmounts;

/**
 * 迟到支付自动原路退款（订单已取消/已由其他方式支付后渠道仍扣款成功）：
 * 幂等键 refund:late-pay:{paymentId}，out_refund_no = paymentNo + ":late"；失败仅记录告警，退款单保持 PENDING 由补偿重试。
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
            String bizType = PaymentBizType.CREDIT_REPAY.name().equals(payment.getBizType())
                    ? RefundBizType.CREDIT_REPAY.name() : RefundBizType.ORDER_CANCEL.name();
            refundService.createRefundAndTrigger(new RefundCreateCommand(
                    payment.getId(),
                    payment.getOrderId(),
                    payment.getChannel(),
                    "refund:late-pay:" + payment.getId(),
                    payment.getPaymentNo() + ":late",
                    PaymentAmounts.scale(payment.getAmount()),
                    bizType,
                    RefundType.ORIGINAL.name(),
                    "LATE_PAY_AUTO_REFUND"));
        } catch (RuntimeException e) {
            log.error("late payment auto refund failed paymentNo={} error={}",
                    payment.getPaymentNo(), RefundService.errorSummary(e));
        }
    }
}
