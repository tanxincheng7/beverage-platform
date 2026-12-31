package com.beverage.platform.common.spi;

/**
 * 售后退货完成钩子（供 Task 2.3 dist 佣金双策略扣回接入）。
 * 退货单首次进入 COMPLETED 时在完成事务内按 orderedStream 同步调用全部实现；
 * 无实现时为空列表不报错；实现抛出的异常向上传播（不吞异常），由事务整体回滚。
 */
public interface OrderReturnCompletedHook {

    void onReturnCompleted(OrderReturnCompletedEvent event);
}
