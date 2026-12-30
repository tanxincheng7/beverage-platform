package com.beverage.platform.common.spi;

import com.beverage.platform.common.context.StoreContext;

/**
 * 门店上下文提供者 SPI（common 侧接口，由 auth 模块实现）：
 * 供 product 等业务模块读取“当前登录用户 + 当前门店 + 角色 + 认证状态”，避免业务模块直接依赖 auth 内部实现。
 */
public interface StoreContextProvider {

    /** 当前登录用户的当前门店上下文；无可用启用成员关系时抛 AUTH_403_003 */
    StoreContext currentStoreContext();
}
