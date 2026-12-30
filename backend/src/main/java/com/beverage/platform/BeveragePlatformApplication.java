package com.beverage.platform;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 饮料 B2B 订货 + SFA + 二级分销 + 赊销系统 —— 模块化单体入口。
 */
@SpringBootApplication
public class BeveragePlatformApplication {

    public static void main(String[] args) {
        SpringApplication.run(BeveragePlatformApplication.class, args);
    }
}
