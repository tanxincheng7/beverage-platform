package com.beverage.platform.payment.gateway;

import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.payment.error.PaymentErrorCode;

/**
 * 支付网关策略路由：dev/test 且启用 Mock 时优先 MockPayGateway；否则按渠道选择真实协议网关。
 */
@Component
public class PaymentGatewayRouter {

    private final List<PayGateway> gateways;
    private final ObjectProvider<MockPayGateway> mockGatewayProvider;

    public PaymentGatewayRouter(List<PayGateway> gateways, ObjectProvider<MockPayGateway> mockGatewayProvider) {
        this.gateways = gateways;
        this.mockGatewayProvider = mockGatewayProvider;
    }

    public PayGateway gatewayFor(PaymentChannel channel) {
        if (channel == null || channel == PaymentChannel.OFFLINE_TRANSFER) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "线下对公转账不经过支付网关");
        }
        MockPayGateway mock = mockGatewayProvider.getIfAvailable();
        if (mock != null) {
            return mock;
        }
        for (PayGateway gateway : gateways) {
            if (gateway instanceof MockPayGateway) {
                continue;
            }
            if (gateway.supports(channel)) {
                return gateway;
            }
        }
        throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "不支持的支付渠道");
    }
}
