package com.beverage.platform.customer.facade;

import java.time.LocalDateTime;

/**
 * 客户公海回收对外 Facade（供 job 模块定时调度调用）。
 */
public interface CustomerMaintenanceFacade {

    /** 回收超期未复购门店回公海，返回实际回收门店数 */
    int reclaimExpiredStores(LocalDateTime now);
}
