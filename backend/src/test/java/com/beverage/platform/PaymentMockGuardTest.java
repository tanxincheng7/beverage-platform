package com.beverage.platform;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import com.beverage.platform.payment.config.PaymentMockGuard;
import com.beverage.platform.payment.config.PaymentProperties;
import com.beverage.platform.payment.gateway.MockPayGateway;

/**
 * 验收场景 3（Mock 隔离）：prod Profile 下启用 MockPayGateway 必须启动失败拒绝启动；
 * dev Profile 且 pay.mock.enabled=true 时才注册 MockPayGateway。
 */
class PaymentMockGuardTest {

    @Configuration
    @EnableConfigurationProperties(PaymentProperties.class)
    static class GuardTestConfig {
    }

    private ApplicationContextRunner runner(String profile, boolean mockEnabled, boolean withMockGateway) {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(GuardTestConfig.class, PaymentMockGuard.class)
                .withInitializer(context -> context.getEnvironment().setActiveProfiles(profile))
                .withPropertyValues("pay.mock.enabled=" + mockEnabled);
        if (withMockGateway) {
            runner = runner.withUserConfiguration(MockPayGateway.class);
        }
        return runner;
    }

    @Test
    void prodProfileWithMockEnabledRefusesToStart() {
        runner("prod", true, true).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(IllegalStateException.class);
            assertThat(context.getStartupFailure().getMessage()).contains("prod profile prohibits pay.mock.enabled=true");
        });
    }

    @Test
    void prodProfileWithMockDisabledStartsWithoutMockGateway() {
        runner("prod", false, true).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(MockPayGateway.class);
        });
    }

    @Test
    void devProfileWithMockEnabledRegistersMockPayGateway() {
        runner("dev", true, true).run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(MockPayGateway.class);
        });
    }

    @Test
    void testProfileWithoutMockPropertyDoesNotRegisterMockGateway() {
        new ApplicationContextRunner()
                .withUserConfiguration(MockPayGateway.class)
                .withInitializer(context -> context.getEnvironment().setActiveProfiles("test"))
                .withPropertyValues("pay.mock.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(MockPayGateway.class));
    }
}
