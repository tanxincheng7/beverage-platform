package com.beverage.platform.payment.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.enums.PaymentStatus;
import com.beverage.platform.common.spi.OrderPaymentCancellationHook;
import com.beverage.platform.payment.entity.PaymentRecord;
import com.beverage.platform.payment.gateway.PayGateway;
import com.beverage.platform.payment.gateway.PaymentGatewayRouter;
import com.beverage.platform.payment.mapper.PaymentRecordMapper;

/**
 * 订单取消后置钩子实现（非事务）：对订单下仍处于 PAYING 的线上支付单尽力调用渠道 closeOrder。
 * 不在此处改本地状态：渠道关单成功后由补偿服务 queryOrder 对账置 CLOSED；若客户在关单前已用 prepay 支付，
 * 迟到成功回调由 PaymentNotifyTxService 识别为 LATE_PAID 并自动原路退款。
 */
@Component
public class OrderPaymentCancellationHookImpl implements OrderPaymentCancellationHook {

    private static final Logger log = LoggerFactory.getLogger(OrderPaymentCancellationHookImpl.class);

    private final PaymentRecordMapper paymentRecordMapper;
    private final PaymentGatewayRouter gatewayRouter;

    public OrderPaymentCancellationHookImpl(PaymentRecordMapper paymentRecordMapper,
                                            PaymentGatewayRouter gatewayRouter) {
        this.paymentRecordMapper = paymentRecordMapper;
        this.gatewayRouter = gatewayRouter;
    }

    @Override
    public void onOrderCancelled(Long orderId) {
        if (orderId == null) {
            return;
        }
        List<PaymentRecord> paying = paymentRecordMapper.selectList(new LambdaQueryWrapper<PaymentRecord>()
                .eq(PaymentRecord::getOrderId, orderId)
                .eq(PaymentRecord::getStatus, PaymentStatus.PAYING.name())
                .in(PaymentRecord::getChannel, PaymentChannel.WECHAT_JSAPI.name(),
                        PaymentChannel.WECHAT_APP.name(), PaymentChannel.ALIPAY_APP.name()));
        for (PaymentRecord record : paying) {
            try {
                PayGateway gateway = gatewayRouter.gatewayFor(PaymentChannel.valueOf(record.getChannel()));
                gateway.closeOrder(record.getOutTradeNo());
            } catch (RuntimeException e) {
                // 关单失败不阻断取消；迟到支付回调将自动原路退款
                log.warn("closeOrder on cancel failed paymentNo={} error={}",
                        record.getPaymentNo(), RefundService.errorSummary(e));
            }
        }
    }
}
