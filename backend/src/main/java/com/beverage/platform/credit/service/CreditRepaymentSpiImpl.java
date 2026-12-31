package com.beverage.platform.credit.service;

import org.springframework.stereotype.Service;

import com.beverage.platform.common.spi.CreditRepaymentNotify;
import com.beverage.platform.common.spi.CreditRepaymentSpi;

/**
 * CreditRepaymentSpi 实现：payment 在 biz_type=CREDIT_REPAY 支付成功入账事务内路由调用，
 * 委托 CreditRepaymentTxService 在同一事务内完成核销（幂等）。
 */
@Service
public class CreditRepaymentSpiImpl implements CreditRepaymentSpi {

    private final CreditRepaymentTxService txService;

    public CreditRepaymentSpiImpl(CreditRepaymentTxService txService) {
        this.txService = txService;
    }

    @Override
    public void onRepaymentSuccess(CreditRepaymentNotify notify) {
        txService.onPaymentSuccess(notify);
    }
}
