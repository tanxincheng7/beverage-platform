package com.beverage.platform.customer.facade;

import java.time.LocalDateTime;

import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.beverage.platform.common.spi.StoreLastOrderUpdater;
import com.beverage.platform.customer.entity.Store;
import com.beverage.platform.customer.mapper.StoreMapper;

/**
 * {@link StoreLastOrderUpdater} 实现：更新 biz_store.last_order_at（仅当新时间更晚或原值为 NULL）。
 */
@Component
public class StoreLastOrderUpdaterImpl implements StoreLastOrderUpdater {

    private final StoreMapper storeMapper;

    public StoreLastOrderUpdaterImpl(StoreMapper storeMapper) {
        this.storeMapper = storeMapper;
    }

    @Override
    public void updateLastOrderAt(Long storeId, LocalDateTime orderTime) {
        if (storeId == null || orderTime == null) {
            return;
        }
        storeMapper.update(null, new LambdaUpdateWrapper<Store>()
                .eq(Store::getId, storeId)
                .and(w -> w.isNull(Store::getLastOrderAt).or().lt(Store::getLastOrderAt, orderTime))
                .set(Store::getLastOrderAt, orderTime));
    }
}
