package com.beverage.platform.testsupport;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import com.beverage.platform.common.spi.OrderReturnCompletedEvent;
import com.beverage.platform.common.spi.OrderReturnCompletedHook;

/** 测试用 OrderReturnCompletedHook 记录器：断言退货完成事件参数与触发次数；可模拟钩子抛异常验证不吞异常。 */
public class TestOrderReturnCompletedHookRecorder implements OrderReturnCompletedHook {

    private static final List<OrderReturnCompletedEvent> EVENTS = new CopyOnWriteArrayList<>();
    private static final AtomicBoolean FAIL_NEXT = new AtomicBoolean(false);

    @Override
    public void onReturnCompleted(OrderReturnCompletedEvent event) {
        if (FAIL_NEXT.compareAndSet(true, false)) {
            throw new IllegalStateException("simulated return completed hook failure");
        }
        EVENTS.add(event);
    }

    public static void failNext() {
        FAIL_NEXT.set(true);
    }

    public static void reset() {
        EVENTS.clear();
        FAIL_NEXT.set(false);
    }

    public static List<OrderReturnCompletedEvent> events() {
        return List.copyOf(EVENTS);
    }
}
