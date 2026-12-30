package com.beverage.platform.common.spi;

/**
 * 门店档案只读查询 SPI（common 侧接口，由 customer 模块实现）：
 * 供 product 等业务模块获取门店省/市/客户等级/认证状态，避免跨模块直接依赖 customer 内部 mapper/entity。
 */
public interface StoreProfileProvider {

    /** 按 storeId 查询门店档案视图；门店不存在（或已删除）返回 null */
    StoreProfileInfo getStoreProfile(Long storeId);
}
