package com.beverage.platform.customer.facade;

import org.springframework.stereotype.Component;

import com.beverage.platform.customer.entity.Store;
import com.beverage.platform.customer.mapper.StoreMapper;

@Component
public class StoreSnapshotFacadeImpl implements StoreSnapshotFacade {

    private final StoreMapper storeMapper;

    public StoreSnapshotFacadeImpl(StoreMapper storeMapper) {
        this.storeMapper = storeMapper;
    }

    @Override
    public StoreSnapshotInfo getStoreSnapshot(Long storeId) {
        Store store = storeId == null ? null : storeMapper.selectById(storeId);
        if (store == null) {
            return null;
        }
        return new StoreSnapshotInfo(store.getId(), store.getStoreNo(), store.getStoreName(), store.getContactName(),
                store.getContactPhone(), store.getProvinceCode(), store.getProvinceName(), store.getCityCode(),
                store.getCityName(), store.getDistrictCode(), store.getDistrictName(), store.getAddress(),
                store.getLng(), store.getLat(), store.getSalesmanId(), store.getCustomerLevel(),
                store.getAuthStatus(), store.getOwnerUserId());
    }
}
