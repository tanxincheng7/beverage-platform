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
 * 真实 OrderRefundTriggerSpi 实现：
 * - 自助秒退（旧 6 参 OrderRefundRequest）：确定性解析主成功支付单 id（禁止 LIMIT 1 盲选），幂等键
 *   order:instant-refund:{orderId}，biz_type=ORDER_CANCEL；
 * - 售后退货/破损理赔（paymentId/returnId/bizType/idempotentKey 显式传入）：强绑定指定 paymentId，
 *   幂等键 refund:{returnId}:ORIGINAL，落 biz_refund_record.return_id 与 biz_type，供退款成功回调完成退货单。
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
    public Long resolvePaidPaymentId(Long orderId, String payChannel) {
        return resolvePaidPayment(orderId, payChannel).getId();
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
        boolean afterSale = request.returnId() != null || request.idempotentKey() != null
                || !RefundBizType.ORDER_CANCEL.name().equals(defaultBizType(request));
        PaymentRecord target;
        if (afterSale) {
            if (request.paymentId() == null) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "售后退款必须明确 paymentId");
            }
            target = paymentRecordMapper.selectById(request.paymentId());
            if (target == null) {
                throw new BizException(PaymentErrorCode.RECORD_NOT_FOUND, "原支付单不存在");
            }
        } else {
            target = resolvePaidPayment(request.orderId(), request.payChannel());
        }
        String outRefundNo = request.refundBizNo() == null || request.refundBizNo().isBlank()
                ? request.orderNo() + ":cancel" : request.refundBizNo();
        String idempotentKey = request.idempotentKey() == null || request.idempotentKey().isBlank()
                ? "order:instant-refund:" + request.orderId() : request.idempotentKey();
        String bizType = request.bizType() == null || request.bizType().isBlank()
                ? RefundBizType.ORDER_CANCEL.name() : request.bizType();
        RefundCreateCommand command = new RefundCreateCommand(
                target.getId(),
                request.orderId(),
                target.getChannel(),
                idempotentKey,
                outRefundNo,
                amount,
                bizType,
                RefundType.ORIGINAL.name(),
                request.reason(),
                request.returnId());
        if (afterSale) {
            refundService.triggerAfterSaleRefund(command);
        } else {
            refundService.createRefundAndTrigger(command);
        }
    }

    private static String defaultBizType(OrderRefundRequest request) {
        return request.bizType() == null || request.bizType().isBlank()
                ? RefundBizType.ORDER_CANCEL.name() : request.bizType();
    }

    /**
     * 确定性解析退款支付单：同订单同渠道仅一笔成功/已退款支付单 → 直接命中；
     * 存在多笔时严禁盲选，按订单快照主支付渠道 + 实付金额匹配主成功单；仍不唯一则告警并拒绝（待人工处理）。
     */
    private PaymentRecord resolvePaidPayment(Long orderId, String payChannel) {
        List<PaymentRecord> candidates = paymentRecordMapper.selectPaidListByOrderAndChannel(orderId, payChannel);
        if (candidates.isEmpty()) {
            throw new BizException(PaymentErrorCode.RECORD_NOT_FOUND, "原支付单不存在或未支付成功");
        }
        if (candidates.size() == 1) {
            return candidates.get(0);
        }
        OrderPaymentSnapshot order = orderPaymentFacade.getOrderForPayment(orderId);
        BigDecimal orderPaid = PaymentAmounts.scale(order.paidAmount());
        List<PaymentRecord> primary = candidates.stream()
                .filter(p -> Objects.equals(p.getChannel(), order.payChannel()))
                .filter(p -> orderPaid == null ? p.getAmount() == null
                        : (p.getAmount() != null && PaymentAmounts.scale(p.getAmount()).compareTo(orderPaid) == 0))
                .toList();
        if (primary.size() == 1) {
            return primary.get(0);
        }
        log.error("ambiguous paid payments for refund orderId={} channel={} candidates={} primary={}",
                orderId, payChannel, candidates.size(), primary.size());
        throw new BizException(PaymentErrorCode.STATUS_INVALID, "存在多笔成功支付单，无法确定退款支付单，请人工处理");
    }
}
