package com.beverage.platform.payment.service;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.CreditRepaymentNotify;
import com.beverage.platform.common.spi.CreditRepaymentProcessResult;
import com.beverage.platform.common.spi.CreditRepaymentSpi;

/**
 * biz_type = CREDIT_REPAY 支付回调路由：无 credit 实现时 fail-closed 抛 COMMON_400_003。
 */
@Component
public class CreditRepaymentRouter {

    private final ObjectProvider<CreditRepaymentSpi> spiProvider;

    public CreditRepaymentRouter(ObjectProvider<CreditRepaymentSpi> spiProvider) {
        this.spiProvider = spiProvider;
    }

    public CreditRepaymentProcessResult route(CreditRepaymentNotify notify) {
        CreditRepaymentSpi spi = spiProvider.getIfAvailable();
        if (spi == null) {
            throw new BizException(CommonErrorCode.UNSUPPORTED_OPERATION, "赊销还款回调路由未实现");
        }
        return spi.onRepaymentSuccess(notify);
    }
}
