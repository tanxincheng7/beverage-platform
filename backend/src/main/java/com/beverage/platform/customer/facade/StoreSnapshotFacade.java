package com.beverage.platform.customer.facade;

/**
 * 门店快照只读 Facade（order 模块下单时写入订单快照；customer 内部 mapper/entity 不对外暴露）。
 */
public interface StoreSnapshotFacade {

    /** 门店不存在（或已删除）返回 null */
    StoreSnapshotInfo getStoreSnapshot(Long storeId);
}
