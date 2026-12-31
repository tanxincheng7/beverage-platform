package com.beverage.platform.common.spi;

/**
 * 门店归属业务员只读查询 SPI（由 customer 模块实现），供业务员代下单/校验归属使用。
 */
public interface StoreOwnershipProvider {

    /** 返回门店当前归属业务员ID（公海/无归属返回 null；门店不存在返回 null） */
    Long getSalesmanId(Long storeId);
}
