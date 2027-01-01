package com.beverage.platform.common.spi;

/** 售后退货申请驳回/撤回钩子 */
public interface OrderReturnRejectedOrCancelledHook {

    void onReturnRejectedOrCancelled(OrderReturnRejectedOrCancelledEvent event);
}
