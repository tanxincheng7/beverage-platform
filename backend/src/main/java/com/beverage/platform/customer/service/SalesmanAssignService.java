package com.beverage.platform.customer.service;

import java.time.LocalDateTime;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.beverage.platform.auth.facade.CurrentUserContextFacade;
import com.beverage.platform.common.enums.CustomerAuditBizType;
import com.beverage.platform.common.enums.RoleCode;
import com.beverage.platform.common.exception.AuthErrorCode;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.customer.assembler.StoreAssembler;
import com.beverage.platform.customer.dto.StoreDetailVo;
import com.beverage.platform.customer.entity.Store;
import com.beverage.platform.customer.error.StoreErrorCode;
import com.beverage.platform.customer.mapper.StoreMapper;
import com.beverage.platform.customer.policy.RegionCoveragePolicy;

/**
 * 业务员归属绑定：认领公海门店 / 后台分配归属，均强制校验 sales_region_code 覆盖门店省/市（禁止跨区，STORE_409_002）。
 */
@Service
public class SalesmanAssignService {

    private static final Logger log = LoggerFactory.getLogger(SalesmanAssignService.class);

    private final StoreMapper storeMapper;
    private final CustomerStoreService customerStoreService;
    private final CurrentUserContextFacade currentUserContextFacade;
    private final CustomerAuditService customerAuditService;

    public SalesmanAssignService(StoreMapper storeMapper,
                                 CustomerStoreService customerStoreService,
                                 CurrentUserContextFacade currentUserContextFacade,
                                 CustomerAuditService customerAuditService) {
        this.storeMapper = storeMapper;
        this.customerStoreService = customerStoreService;
        this.currentUserContextFacade = currentUserContextFacade;
        this.customerAuditService = customerAuditService;
    }

    /** 业务员认领公海门店 */
    @Transactional
    public StoreDetailVo claimStore(Long storeId) {
        Long userId = currentUserContextFacade.currentUserId();
        if (!currentUserContextFacade.hasRole(userId, RoleCode.SALESMAN)) {
            throw new BizException(AuthErrorCode.NO_PERMISSION, "仅业务员可认领门店");
        }
        Store store = customerStoreService.requireStoreExists(storeId);
        if (store.getSalesmanId() != null) {
            throw new BizException(StoreErrorCode.STORE_ALREADY_OWNED);
        }
        validateRegionCoverage(userId, store);
        int affected = storeMapper.claimStore(storeId, userId, LocalDateTime.now(), userId);
        if (affected != 1) {
            throw new BizException(StoreErrorCode.STORE_ALREADY_OWNED);
        }
        customerAuditService.record(CustomerAuditBizType.ASSIGN_SALESMAN, storeId, userId, userId,
                Map.of("claimType", "CLAIM", "salesmanId", userId));
        log.info("store claimed storeId={} salesmanId={}", storeId, userId);
        return StoreAssembler.toDetail(storeMapper.selectById(storeId));
    }

    /** 后台分配归属（仅 SUPER_ADMIN / ADMIN / SALES_MANAGER，Controller 注解鉴权） */
    @Transactional
    public StoreDetailVo assignByAdmin(Long storeId, Long salesmanId, Long operatorId) {
        if (salesmanId == null) {
            throw new BizException(StoreErrorCode.TARGET_USER_NOT_FOUND);
        }
        if (!currentUserContextFacade.isEnabledUser(salesmanId)
                || !currentUserContextFacade.hasRole(salesmanId, RoleCode.SALESMAN)) {
            throw new BizException(StoreErrorCode.TARGET_USER_NOT_FOUND);
        }
        Store store = customerStoreService.requireStoreExists(storeId);
        if (store.getSalesmanId() != null) {
            throw new BizException(StoreErrorCode.STORE_ALREADY_OWNED);
        }
        validateRegionCoverage(salesmanId, store);
        int affected = storeMapper.claimStore(storeId, salesmanId, LocalDateTime.now(), operatorId);
        if (affected != 1) {
            throw new BizException(StoreErrorCode.STORE_ALREADY_OWNED);
        }
        customerAuditService.record(CustomerAuditBizType.ASSIGN_SALESMAN, storeId, salesmanId, operatorId,
                Map.of("claimType", "ASSIGN", "salesmanId", salesmanId));
        log.info("store assigned by admin storeId={} salesmanId={} operator={}", storeId, salesmanId, operatorId);
        return StoreAssembler.toDetail(storeMapper.selectById(storeId));
    }

    private void validateRegionCoverage(Long salesmanId, Store store) {
        String regionCode = currentUserContextFacade.getSalesRegionCode(salesmanId);
        if (!RegionCoveragePolicy.covers(regionCode, store.getProvinceCode(), store.getCityCode())) {
            throw new BizException(StoreErrorCode.CROSS_REGION_BINDING_FORBIDDEN);
        }
    }
}
