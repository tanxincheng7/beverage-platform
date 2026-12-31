package com.beverage.platform.payment.gateway;

import com.beverage.platform.common.enums.PaymentChannel;

/**
 * 统一支付网关策略接口：createPay / queryOrder / closeOrder / refund / queryRefund。
 * 实现类：WechatPayV3Gateway（WECHAT_JSAPI/WECHAT_APP）、AlipayAppGateway（ALIPAY_APP）、MockPayGateway（仅 dev/test）。
 */
public interface PayGateway {

    boolean supports(PaymentChannel channel);

    PayCreateResult createPay(PayCreateCommand command);

    PayOrderQueryResult queryOrder(String outTradeNo);

    void closeOrder(String outTradeNo);

    PayRefundResult refund(PayRefundCommand command);

    /** 退款查单：微信只需 outRefundNo；支付宝退款查询同时需要原 outTradeNo */
    PayRefundQueryResult queryRefund(String outRefundNo, String outTradeNo);
}
