package com.beverage.platform.dist.facade;

/**
 * 分销佣金维护任务对外 Facade（供 job 模块定时调度调用）。
 */
public interface DistMaintenanceFacade {

    /**
     * 解锁售后期满且无在途退货、账单已结清（WAIT_AFTER_SALE）的佣金流水：
     * 游标分批 LIMIT 100，单笔独立短事务，单笔异常不阻塞后续批次。
     */
    int unlockAvailableCommissions();
}
