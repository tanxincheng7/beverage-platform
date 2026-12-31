package com.beverage.platform.common.spi;

/**
 * 订单出库发货佣金计提 SPI（Task 2.3 起由 dist 模块实现）。
 * order 在 PICKING → SHIPPED 同一事务内置订单 SHIPPED 后调用；无实现时跳过。
 */
public interface OrderShippedCommissionHook {

    void onOrderShipped(OrderShippedCommissionEvent event);
}
