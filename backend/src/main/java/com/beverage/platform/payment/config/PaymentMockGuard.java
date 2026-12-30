package com.beverage.platform.payment.config;

import java.util.Arrays;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Mock 网关隔离红线：只要 prod Profile 激活且 pay.mock.enabled=true，应用启动直接失败拒绝启动。
 */
@Component
public class PaymentMockGuard implements InitializingBean {

    private final Environment environment;
    private final PaymentProperties paymentProperties;

    public PaymentMockGuard(Environment environment, PaymentProperties paymentProperties) {
        this.environment = environment;
        this.paymentProperties = paymentProperties;
    }

    @Override
    public void afterPropertiesSet() {
        boolean prod = Arrays.asList(environment.getActiveProfiles()).contains("prod");
        if (prod && paymentProperties.getMock().isEnabled()) {
            throw new IllegalStateException(
                    "prod profile prohibits pay.mock.enabled=true: MockPayGateway is restricted to dev/test");
        }
    }
}
