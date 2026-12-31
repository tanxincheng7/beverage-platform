package com.beverage.platform.order.facade;

import java.time.LocalDateTime;

/**
 * 订单定时维护对外 Facade（供 job 模块定时调度调用）。
 */
public interface OrderMaintenanceFacade {

    /** 超时关单：WAIT_PAY / WAIT_OWNER_CONFIRM 过期逐单短事务取消并释放库存（跳过对公 WAIT_VERIFY） */
    int cancelExpiredOrders(LocalDateTime now);

    /** 自动收货：SHIPPED 且 auto_receive_at <= now 逐单短事务置 RECEIVED */
    int autoReceiveExpiredOrders(LocalDateTime now);
}
