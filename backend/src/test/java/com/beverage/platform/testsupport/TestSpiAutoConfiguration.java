package com.beverage.platform.testsupport;

import org.mockito.Mockito;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;

import com.beverage.platform.common.spi.CreditOrderSpi;
import com.beverage.platform.common.spi.OrderRefundTriggerSpi;

/**
 * 仅测试 classpath 生效的 SPI 测试替身自动配置（不进入生产 jar）：
 * 向所有集成测试共享的单一 Spring 上下文注册可编排的 CreditOrderSpi / OrderRefundTriggerSpi 测试替身，
 * 避免 @MockitoBean 产生额外上下文导致 Sa-Token 静态 DAO 与上下文生命周期冲突。
 * 真实生产环境不存在这两个 Bean（ObjectProvider 返回 null），“CreditOrderSpi 缺失时赊销确认必须失败”
 * 由 OrderSpiAbsenceUnitTest 以纯单元测试覆盖。
 */
@AutoConfiguration
public class TestSpiAutoConfiguration {

    @Bean
    public CreditOrderSpi creditOrderSpi() {
        return Mockito.mock(CreditOrderSpi.class);
    }

    @Bean
    public OrderRefundTriggerSpi orderRefundTriggerSpi() {
        return Mockito.mock(OrderRefundTriggerSpi.class);
    }
}
