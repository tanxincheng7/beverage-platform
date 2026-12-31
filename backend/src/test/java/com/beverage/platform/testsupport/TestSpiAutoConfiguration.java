package com.beverage.platform.testsupport;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * 仅测试 classpath 生效的 SPI 测试配置（不进入生产 jar）：
 * - CreditOrderSpi / CreditRepaymentSpi 自 Sprint 2 起由 credit 模块真实实现，不再注册测试替身；
 *   生产缺失时 fail-closed 由 OrderSpiAbsenceUnitTest / PaymentSpiAbsenceUnitTest 纯单元测试覆盖；
 * - 注册账单结清钩子记录器与售后退货完成钩子记录器，供集成测试断言钩子触发时机与参数。
 */
@AutoConfiguration
public class TestSpiAutoConfiguration {

    @Bean
    public TestCreditBillSettledHookRecorder testCreditBillSettledHookRecorder() {
        return new TestCreditBillSettledHookRecorder();
    }

    @Bean
    public TestOrderReturnCompletedHookRecorder testOrderReturnCompletedHookRecorder() {
        return new TestOrderReturnCompletedHookRecorder();
    }
}
