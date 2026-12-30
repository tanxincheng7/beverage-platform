package com.beverage.platform.customer.facade;

import org.springframework.stereotype.Component;

import com.beverage.platform.common.spi.StoreProfileInfo;
import com.beverage.platform.common.spi.StoreProfileProvider;
import com.beverage.platform.customer.entity.Store;
import com.beverage.platform.customer.mapper.StoreMapper;

/**
 * {@link StoreProfileProvider} 实现：读取 biz_store 的区域/等级/认证状态（只读，门店不存在返回 null）。
 */
@Component
public class StoreProfileProviderImpl implements StoreProfileProvider {

    private final StoreMapper storeMapper;

    public StoreProfileProviderImpl(StoreMapper storeMapper) {
        this.storeMapper = storeMapper;
    }

    @Override
    public StoreProfileInfo getStoreProfile(Long storeId) {
        if (storeId == null) {
            return null;
        }
        Store store = storeMapper.selectById(storeId);
        if (store == null) {
            return null;
        }
        return new StoreProfileInfo(store.getId(), store.getProvinceCode(), store.getCityCode(),
                store.getCustomerLevel(), store.getAuthStatus());
    }
}
