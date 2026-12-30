package com.beverage.platform.payment.gateway;

import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import com.beverage.platform.common.enums.PaymentChannel;

/**
 * 本地 Mock 网关：仅限 dev/test Profile 且 pay.mock.enabled=true 启用，不发起任何网络请求。
 * prod Profile 启用 mock 时由 PaymentMockGuard 在启动阶段直接失败。
 */
@Component
@Profile({"dev", "test"})
@ConditionalOnProperty(prefix = "pay.mock", name = "enabled", havingValue = "true")
public class MockPayGateway implements PayGateway {

    @Override
    public boolean supports(PaymentChannel channel) {
        return channel != null && channel != PaymentChannel.OFFLINE_TRANSFER;
    }

    @Override
    public PayCreateResult createPay(PayCreateCommand command) {
        return new PayCreateResult("mock_prepay_" + command.outTradeNo(), Map.of("mock", "true"));
    }

    @Override
    public PayOrderQueryResult queryOrder(String outTradeNo) {
        return new PayOrderQueryResult(GatewayTradeState.NOTPAY, null, null, null);
    }

    @Override
    public void closeOrder(String outTradeNo) {
        // mock no-op
    }

    @Override
    public PayRefundResult refund(PayRefundCommand command) {
        return new PayRefundResult("mock_refund_" + command.outRefundNo(), command.outRefundNo(),
                GatewayRefundState.PROCESSING, command.refundAmount(), null);
    }

    @Override
    public PayRefundQueryResult queryRefund(String outRefundNo, String outTradeNo) {
        return new PayRefundQueryResult("mock_refund_" + outRefundNo, outRefundNo,
                GatewayRefundState.PROCESSING, null, null);
    }
}
