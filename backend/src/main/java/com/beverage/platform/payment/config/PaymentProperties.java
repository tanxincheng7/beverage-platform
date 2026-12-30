package com.beverage.platform.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 支付通用配置（pay.*）。pay.mock.enabled 仅允许 dev/test Profile 启用，prod 启用将启动失败（见 PaymentMockGuard）。
 */
@Component
@ConfigurationProperties(prefix = "pay")
public class PaymentProperties {

    private Mock mock = new Mock();

    public Mock getMock() {
        return mock;
    }

    public void setMock(Mock mock) {
        this.mock = mock;
    }

    public static class Mock {
        private boolean enabled;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }
}
