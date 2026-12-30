package com.beverage.platform.payment.service;

import java.math.BigDecimal;

import org.springframework.stereotype.Service;

import com.beverage.platform.common.enums.RefundBizType;
import com.beverage.platform.common.enums.RefundType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.OrderRefundRequest;
import com.beverage.platform.common.spi.OrderRefundTriggerSpi;

/**
 * 真实 OrderRefundTriggerSpi 实现（Task 1.5）：线上支付订单自助秒退后，
 * 落 biz_refund_record(PENDING)（幂等键 order:instant-refund:{orderId}）→ 事务外调用渠道退款。
 */
@Service
public class RefundTriggerSpiImpl implements OrderRefundTriggerSpi {

    private final RefundService refundService;

    public RefundTriggerSpiImpl(RefundService refundService) {
        this.refundService = refundService;
    }

    @Override
    public void triggerRefund(OrderRefundRequest request) {
        if (request == null || request.orderId() == null || request.payChannel() == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "退款请求不完整");
        }
        BigDecimal amount = request.amount();
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "退款金额不合法");
        }
        String outRefundNo = request.refundBizNo() == null || request.refundBizNo().isBlank()
                ? request.orderNo() + ":cancel" : request.refundBizNo();
        RefundCreateCommand command = new RefundCreateCommand(
                request.orderId(),
                request.payChannel(),
                "order:instant-refund:" + request.orderId(),
                outRefundNo,
                amount,
                RefundBizType.ORDER_CANCEL.name(),
                RefundType.ORIGINAL.name(),
                request.reason());
        refundService.createRefundAndTrigger(command);
    }
}
