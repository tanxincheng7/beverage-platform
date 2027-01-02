package com.beverage.platform.customer.facade;

import java.math.BigDecimal;

/**
 * 供 sfa 模块读取门店归属统计与原子锁定首次坐标的 Facade（customer 内部 mapper/entity 不对外暴露）。
 */
public interface StoreSfaFacade {

    /** 某业务员名下未删除门店数 */
    long countStoresBySalesman(Long salesmanId);

    /** 门店分页列表（salesmanId != null 时强制仅返回该业务员名下门店；keyword 模糊匹配门店名称/编号） */
    java.util.List<StoreSfaBrief> listStores(Long salesmanId, String keyword, int offset, int limit);

    /** 与 {@link #listStores} 同口径的门店总数 */
    long countStores(Long salesmanId, String keyword);

    /**
     * 仅当门店坐标为空时原子写入首次锁定坐标（gcj02）；已锁定或门店不存在返回 false，绝不覆盖已锁坐标。
     */
    boolean lockFirstCoordinate(Long storeId, BigDecimal lng, BigDecimal lat);

    /**
     * 锁定门店行（SELECT ... FOR UPDATE，参与调用方事务），供坐标审核统一锁序（门店行 → 坐标提报行）避免并发死锁。
     */
    boolean lockStoreRow(Long storeId);
}
