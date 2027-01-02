package com.beverage.platform.sfa.service;

import java.util.List;

import org.springframework.stereotype.Service;

import com.beverage.platform.common.api.PageResultVo;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.StoreOwnershipProvider;
import com.beverage.platform.customer.facade.StoreSfaBrief;
import com.beverage.platform.customer.facade.StoreSfaFacade;
import com.beverage.platform.product.dto.QuoteResultVo;
import com.beverage.platform.product.dto.StoreSkuVo;
import com.beverage.platform.product.facade.PurchaseItem;
import com.beverage.platform.product.facade.SfaProductCatalogFacade;
import com.beverage.platform.sfa.dto.SfaStoreVo;
import com.beverage.platform.sfa.error.SfaErrorCode;

/**
 * 业务员名下门店列表与代下单选品/报价：列表按角色强制归属过滤；选品/报价强校验门店归属业务员（防 IDOR）。
 */
@Service
public class SfaStoreService {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;

    private final StoreSfaFacade storeSfaFacade;
    private final StoreOwnershipProvider storeOwnershipProvider;
    private final SfaProductCatalogFacade productCatalogFacade;

    public SfaStoreService(StoreSfaFacade storeSfaFacade, StoreOwnershipProvider storeOwnershipProvider,
                           SfaProductCatalogFacade productCatalogFacade) {
        this.storeSfaFacade = storeSfaFacade;
        this.storeOwnershipProvider = storeOwnershipProvider;
        this.productCatalogFacade = productCatalogFacade;
    }

    /**
     * 门店分页列表：salesmanIdFilter 为 null 表示管理角色可看全部；SALESMAN 由 Controller 强制传当前用户ID，
     * 从服务端权限层面保证只能看到 salesman_id == 自己的门店。
     */
    public PageResultVo<SfaStoreVo> listStores(Long salesmanIdFilter, String keyword, Integer pageRaw, Integer sizeRaw) {
        int page = pageRaw == null ? 1 : pageRaw;
        int size = sizeRaw == null ? DEFAULT_PAGE_SIZE : sizeRaw;
        if (page < 1 || page > 1_000_000) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "page 必须在 1~1000000 之间");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "size 必须在 1~100 之间");
        }
        long total = storeSfaFacade.countStores(salesmanIdFilter, keyword);
        long offsetLong = (long) (page - 1) * size;
        if (offsetLong > Integer.MAX_VALUE) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "page 超出范围");
        }
        int offset = (int) offsetLong;
        List<SfaStoreVo> records = storeSfaFacade.listStores(salesmanIdFilter, keyword, offset, size).stream()
                .map(SfaStoreVo::from)
                .toList();
        return new PageResultVo<>(records, total, page, size);
    }

    public List<StoreSkuVo> listProducts(Long currentUserId, boolean managerView, Long storeId,
                                         Long categoryId, String keyword) {
        requireStoreAccess(currentUserId, managerView, storeId);
        return productCatalogFacade.listProducts(storeId, categoryId, keyword);
    }

    public QuoteResultVo quote(Long currentUserId, boolean managerView, Long storeId, List<PurchaseItem> items) {
        requireStoreAccess(currentUserId, managerView, storeId);
        if (items == null || items.isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "items 不能为空");
        }
        return productCatalogFacade.quote(storeId, items);
    }

    /**
     * 管理角色（SALES_MANAGER / SUPER_ADMIN）与列表口径一致可访问任意门店；
     * 普通 SALESMAN 必须为门店归属业务员，否则 403 SFA_403_001。
     */
    private void requireStoreAccess(Long currentUserId, boolean managerView, Long storeId) {
        if (storeId == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "storeId 不能为空");
        }
        if (managerView) {
            return;
        }
        Long ownerSalesmanId = storeOwnershipProvider.getSalesmanId(storeId);
        if (ownerSalesmanId == null || !ownerSalesmanId.equals(currentUserId)) {
            throw new BizException(SfaErrorCode.NOT_STORE_SALESMAN);
        }
    }
}
