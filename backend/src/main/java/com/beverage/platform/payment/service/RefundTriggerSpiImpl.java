package com.beverage.platform.payment.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.beverage.platform.common.enums.RefundBizType;
import com.beverage.platform.common.enums.RefundType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.OrderRefundRequest;
import com.beverage.platform.common.spi.OrderRefundTriggerSpi;
import com.beverage.platform.order.facade.OrderPaymentFacade;
import com.beverage.platform.order.facade.OrderPaymentSnapshot;
import com.beverage.platform.payment.entity.PaymentRecord;
import com.beverage.platform.payment.error.PaymentErrorCode;
import com.beverage.platform.payment.mapper.PaymentRecordMapper;
import com.beverage.platform.payment.support.PaymentAmounts;

/**
 * 真实 OrderRefundTriggerSpi 实现（Task 1.5 / M4 红队修复）：
 * 自助秒退时确定性解析该笔主成功支付单 id（禁止 LIMIT 1 盲选），落 biz_refund_record(PENDING)
 * （幂等键 order:instant-refund:{orderId}，强绑定 paymentId）→ 事务外调用渠道退款。
 */
@Service
public class RefundTriggerSpiImpl implements OrderRefundTriggerSpi {

    private static final Logger log = LoggerFactory.getLogger(RefundTriggerSpiImpl.class);

    private final RefundService refundService;
    private final PaymentRecordMapper paymentRecordMapper;
    private final OrderPaymentFacade orderPaymentFacade;

    public RefundTriggerSpiImpl(RefundService refundService, PaymentRecordMapper paymentRecordMapper,
                                OrderPaymentFacade orderPaymentFacade) {
        this.refundService = refundService;
        this.paymentRecordMapper = paymentRecordMapper;
        this.orderPaymentFacade = orderPaymentFacade;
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
        PaymentRecord target = resolvePaidPayment(request);
        String outRefundNo = request.refundBizNo() == null || request.refundBizNo().isBlank()
                ? request.orderNo() + ":cancel" : request.refundBizNo();
        RefundCreateCommand command = new RefundCreateCommand(
                target.getId(),
                request.orderId(),
                target.getChannel(),
                "order:instant-refund:" + request.orderId(),
                outRefundNo,
                amount,
                RefundBizType.ORDER_CANCEL.name(),
                RefundType.ORIGINAL.name(),
                request.reason());
        refundService.createRefundAndTrigger(command);
    }

    /**
     * 确定性解析退款支付单：同订单同渠道仅一笔成功/已退款支付单 → 直接命中；
     * 存在多笔时严禁盲选，按订单快照主支付渠道 + 实付金额匹配主成功单；仍不唯一则告警并拒绝（待人工处理）。
     */
    private PaymentRecord resolvePaidPayment(OrderRefundRequest request) {
        List<PaymentRecord> candidates = paymentRecordMapper.selectPaidListByOrderAndChannel(
                request.orderId(), request.payChannel());
        if (candidates.isEmpty()) {
            throw new BizException(PaymentErrorCode.RECORD_NOT_FOUND, "原支付单不存在或未支付成功");
        }
        if (candidates.size() == 1) {
            return candidates.get(0);
        }
        OrderPaymentSnapshot order = orderPaymentFacade.getOrderForPayment(request.orderId());
        BigDecimal orderPaid = PaymentAmounts.scale(order.paidAmount());
        List<PaymentRecord> primary = candidates.stream()
                .filter(p -> Objects.equals(p.getChannel(), order.payChannel()))
                .filter(p -> orderPaid == null ? p.getAmount() == null
                        : (p.getAmount() != null && PaymentAmounts.scale(p.getAmount()).compareTo(orderPaid) == 0))
                .toList();
        if (primary.size() == 1) {
            return primary.get(0);
        }
        log.error("ambiguous paid payments for instant refund orderId={} channel={} candidates={} primary={}",
                request.orderId(), request.payChannel(), candidates.size(), primary.size());
        throw new BizException(PaymentErrorCode.STATUS_INVALID, "存在多笔成功支付单，无法确定退款支付单，请人工处理");
    }
}
