package com.beverage.platform.customer.facade;

import org.springframework.stereotype.Component;

import com.beverage.platform.common.spi.StoreOwnershipProvider;
import com.beverage.platform.customer.entity.Store;
import com.beverage.platform.customer.mapper.StoreMapper;

/**
 * {@link StoreOwnershipProvider} 实现：读取 biz_store.salesman_id。
 */
@Component
public class StoreOwnershipProviderImpl implements StoreOwnershipProvider {

    private final StoreMapper storeMapper;

    public StoreOwnershipProviderImpl(StoreMapper storeMapper) {
        this.storeMapper = storeMapper;
    }

    @Override
    public Long getSalesmanId(Long storeId) {
        Store store = storeId == null ? null : storeMapper.selectById(storeId);
        return store == null ? null : store.getSalesmanId();
    }
}
