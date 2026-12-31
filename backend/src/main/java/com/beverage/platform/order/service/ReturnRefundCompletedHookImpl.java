package com.beverage.platform.order.service;

import org.springframework.stereotype.Service;

import com.beverage.platform.common.spi.ReturnRefundCompletedEvent;
import com.beverage.platform.common.spi.ReturnRefundCompletedHook;

/**
 * 线上售后退款完成回调实现：payment 退款成功同一事务内调用，幂等完成退货单 COMPLETED 并触发佣金钩子。
 */
@Service
public class ReturnRefundCompletedHookImpl implements ReturnRefundCompletedHook {

    private final ReturnTxService returnTxService;

    public ReturnRefundCompletedHookImpl(ReturnTxService returnTxService) {
        this.returnTxService = returnTxService;
    }

    @Override
    public void onReturnRefundCompleted(ReturnRefundCompletedEvent event) {
        returnTxService.completeOnlineRefund(event);
    }
}
