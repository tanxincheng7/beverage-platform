package com.beverage.platform;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 饮料 B2B 订货 + SFA + 二级分销 + 赊销系统 —— 模块化单体入口。
 */
@SpringBootApplication
public class BeveragePlatformApplication {

    public static void main(String[] args) {
        // 生产级时区防线：应用与数据库/JDBC/Jackson 统一 Asia/Shanghai，避免 UTC 服务器下 LocalDateTime 与 MySQL NOW() 漂移
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
        SpringApplication.run(BeveragePlatformApplication.class, args);
    }
}
