package com.beverage.platform.auth.facade;

import org.springframework.stereotype.Component;

import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.spi.StoreContextProvider;

/**
 * {@link StoreContextProvider} 实现：委托 auth 模块 StoreAuthFacade，保持单一鉴权来源。
 */
@Component
public class StoreContextProviderImpl implements StoreContextProvider {

    private final StoreAuthFacade storeAuthFacade;

    public StoreContextProviderImpl(StoreAuthFacade storeAuthFacade) {
        this.storeAuthFacade = storeAuthFacade;
    }

    @Override
    public StoreContext currentStoreContext() {
        return storeAuthFacade.currentStoreContext();
    }
}
