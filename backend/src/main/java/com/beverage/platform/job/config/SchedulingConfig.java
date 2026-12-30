package com.beverage.platform.job.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 定时调度开关：app.jobs.enabled（生产/dev 默认 true；测试 application-test.yml 置 false，避免干扰非定时测试）。
 * 专门的 Job 集成测试可直接调用 PlatformMaintenanceScheduler 方法验证。
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "app.jobs", name = "enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
