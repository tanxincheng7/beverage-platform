package com.beverage.platform.common.spi;

import java.time.LocalDateTime;

/**
 * 门店最近下单时间更新 SPI（由 customer 模块实现）：
 * 订单支付成功 / 赊销确认成功后调用，更新 biz_store.last_order_at（仅当新时间晚于原值），供 90 天公海判断使用。
 */
public interface StoreLastOrderUpdater {

    void updateLastOrderAt(Long storeId, LocalDateTime orderTime);
}
