package com.beverage.platform.common.spi;

/** 售后退货审核通过钩子（佣金域在审核通过事务内原子锁回已 AVAILABLE 流水为 LOCKED_CLAWBACK） */
public interface OrderReturnApprovedHook {

    void onReturnApproved(OrderReturnApprovedEvent event);
}
