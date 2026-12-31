package com.beverage.platform.testsupport;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.beverage.platform.common.spi.CreditBillSettledEvent;
import com.beverage.platform.common.spi.CreditBillSettledHook;

/**
 * 测试用 CreditBillSettledHook 记录器（注册在共享测试上下文中）：
 * 用于断言账单 SETTLED 触发钩子、PART_PAID 不触发、并发重复审批不重复触发。
 */
public class TestCreditBillSettledHookRecorder implements CreditBillSettledHook {

    private static final List<CreditBillSettledEvent> EVENTS = new CopyOnWriteArrayList<>();

    @Override
    public void onBillSettled(CreditBillSettledEvent event) {
        EVENTS.add(event);
    }

    public static void reset() {
        EVENTS.clear();
    }

    public static List<CreditBillSettledEvent> events() {
        return List.copyOf(EVENTS);
    }
}
