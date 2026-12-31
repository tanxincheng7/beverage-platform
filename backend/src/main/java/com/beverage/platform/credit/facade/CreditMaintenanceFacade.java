package com.beverage.platform.credit.facade;

/**
 * 赊销维护任务对外 Facade（供 job 模块定时调度调用；逾期判定统一使用数据库 CURDATE()）。
 */
public interface CreditMaintenanceFacade {

    /** 每日逾期扫描：标记逾期账单、锁定逾期账户（保留 manual_frozen）并写 biz_notify_log；返回新锁定账户数 */
    int scanOverdueAccounts();

    /** 每日到期催收提醒：T-3 / T-0 / OVERDUE 同时通知门店老板与归属业务员，唯一键幂等；返回新增通知条数 */
    int sendRepaymentReminders();
}
