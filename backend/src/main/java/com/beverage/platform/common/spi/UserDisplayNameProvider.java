package com.beverage.platform.common.spi;

/** 用户显示名只读 SPI（由 auth 模块实现，供 SFA 水印等场景读取昵称，禁止跨模块直接查表）。 */
public interface UserDisplayNameProvider {

    /** 返回用户昵称；用户不存在或昵称为空返回 null */
    String getDisplayName(Long userId);
}
