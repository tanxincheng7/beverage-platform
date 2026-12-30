package com.beverage.platform.customer.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.auth.facade.CurrentUserContextFacade;
import com.beverage.platform.common.enums.CustomerAuditBizType;
import com.beverage.platform.common.enums.CustomerLevel;
import com.beverage.platform.common.enums.RoleCode;
import com.beverage.platform.common.enums.StoreAuthStatus;
import com.beverage.platform.common.enums.StoreMemberRole;
import com.beverage.platform.common.enums.StoreMemberStatus;
import com.beverage.platform.common.enums.StoreStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.util.MaskUtils;
import com.beverage.platform.customer.assembler.StoreAssembler;
import com.beverage.platform.customer.dto.StoreApplyRequest;
import com.beverage.platform.customer.dto.StoreAuditRequest;
import com.beverage.platform.customer.dto.StoreDetailVo;
import com.beverage.platform.customer.dto.StoreSummaryVo;
import com.beverage.platform.customer.dto.StoreUpdateRequest;
import com.beverage.platform.customer.entity.Store;
import com.beverage.platform.customer.entity.StoreMember;
import com.beverage.platform.customer.error.StoreErrorCode;
import com.beverage.platform.customer.mapper.StoreMapper;
import com.beverage.platform.customer.mapper.StoreMemberMapper;

/**
 * 门店入驻、查询（含归属校验）、认证审核与我的门店列表。
 */
@Service
public class CustomerStoreService {

    private static final Logger log = LoggerFactory.getLogger(CustomerStoreService.class);
    private static final String COORDINATE_SYSTEM_GCJ02 = "gcj02";
    private final StoreMapper storeMapper;
    private final StoreMemberMapper storeMemberMapper;
    private final CurrentUserContextFacade currentUserContextFacade;
    private final CustomerAuditService customerAuditService;
    private final StoreAccessGuard storeAccessGuard;

    public CustomerStoreService(StoreMapper storeMapper,
                                StoreMemberMapper storeMemberMapper,
                                CurrentUserContextFacade currentUserContextFacade,
                                CustomerAuditService customerAuditService,
                                StoreAccessGuard storeAccessGuard) {
        this.storeMapper = storeMapper;
        this.storeMemberMapper = storeMemberMapper;
        this.currentUserContextFacade = currentUserContextFacade;
        this.customerAuditService = customerAuditService;
        this.storeAccessGuard = storeAccessGuard;
    }

    /**
     * 门店入驻：默认 auth_status = PENDING，提交人自动成为 OWNER 成员；坐标统一 gcj02，拒绝 float/double（使用 BigDecimal）。
     */
    @Transactional
    public StoreDetailVo applyStore(StoreApplyRequest request) {
        Long userId = currentUserContextFacade.currentUserId();
        if (request.coordinateSystem() != null && !COORDINATE_SYSTEM_GCJ02.equals(request.coordinateSystem())) {
            throw new BizException(StoreErrorCode.INVALID_COORDINATE);
        }
        validateCoordinate(request.lng(), request.lat());

        LocalDateTime now = LocalDateTime.now();
        long storeId = IdWorker.getId();
        Store store = new Store();
        store.setId(storeId);
        store.setStoreNo("ST" + storeId);
        store.setStoreName(request.storeName().trim());
        store.setOwnerUserId(userId);
        store.setContactName(trimToNull(request.contactName()));
        store.setContactPhone(request.contactPhone().trim());
        store.setProvinceCode(request.provinceCode().trim());
        store.setProvinceName(trimToNull(request.provinceName()));
        store.setCityCode(request.cityCode().trim());
        store.setCityName(trimToNull(request.cityName()));
        store.setDistrictCode(trimToNull(request.districtCode()));
        store.setDistrictName(trimToNull(request.districtName()));
        store.setAddress(request.address().trim());
        store.setLng(request.lng());
        store.setLat(request.lat());
        store.setCoordinateSystem(COORDINATE_SYSTEM_GCJ02);
        store.setAuthStatus(StoreAuthStatus.PENDING.name());
        store.setAuthSubmitTime(now);
        store.setLicenseUrl(trimToNull(request.licenseUrl()));
        store.setStorefrontUrl(trimToNull(request.storefrontUrl()));
        store.setCustomerLevel(CustomerLevel.STANDARD.name());
        store.setStatus(StoreStatus.ACTIVE.name());
        store.setCreateBy(userId);
        store.setUpdateBy(userId);
        storeMapper.insert(store);

        Long enabledMemberships = storeMemberMapper.selectCount(new LambdaQueryWrapper<StoreMember>()
                .eq(StoreMember::getUserId, userId)
                .eq(StoreMember::getStatus, StoreMemberStatus.ENABLED.name()));
        StoreMember owner = new StoreMember();
        owner.setId(IdWorker.getId());
        owner.setStoreId(storeId);
        owner.setUserId(userId);
        owner.setMemberRole(StoreMemberRole.OWNER.name());
        owner.setPermissions("");
        owner.setIsDefault(enabledMemberships != null && enabledMemberships > 0 ? 0 : 1);
        owner.setStatus(StoreMemberStatus.ENABLED.name());
        owner.setCreateBy(userId);
        storeMemberMapper.insert(owner);

        log.info("store applied storeId={} storeNo={} owner={} contactPhone={}",
                storeId, store.getStoreNo(), userId, MaskUtils.maskPhone(store.getContactPhone()));
        return StoreAssembler.toDetail(storeMapper.selectById(storeId));
    }

    /**
     * 门店详情（防 IDOR）：管理员角色 / 本店启用成员 / 归属业务员可见，其余 403 STORE_403_001。
     */
    public StoreDetailVo getStoreDetail(Long storeId) {
        Store store = requireStoreExists(storeId);
        if (!canViewStore(store)) {
            throw new BizException(StoreErrorCode.ACCESS_DENIED);
        }
        return StoreAssembler.toDetail(store);
    }

    public boolean canViewStore(Store store) {
        Long userId = currentUserContextFacade.currentUserId();
        if (currentUserContextFacade.hasRole(userId, RoleCode.SUPER_ADMIN)
                || currentUserContextFacade.hasRole(userId, RoleCode.ADMIN)
                || currentUserContextFacade.hasRole(userId, RoleCode.SALES_MANAGER)) {
            return true;
        }
        StoreMember member = storeMemberMapper.selectOne(new LambdaQueryWrapper<StoreMember>()
                .eq(StoreMember::getStoreId, store.getId())
                .eq(StoreMember::getUserId, userId)
                .eq(StoreMember::getStatus, StoreMemberStatus.ENABLED.name())
                .last("LIMIT 1"));
        if (member != null) {
            return true;
        }
        return userId.equals(store.getSalesmanId());
    }

    /**
     * 更新门店资料（仅本店启用 OWNER；按路径 storeId 归属校验防 IDOR，请求体不接受 storeId / 所属人 / 认证状态字段）。
     */
    @Transactional
    public StoreDetailVo updateStore(Long storeId, StoreUpdateRequest request) {
        storeAccessGuard.requireOwnerOfStore(storeId);
        Long userId = currentUserContextFacade.currentUserId();
        boolean anyField = request.storeName() != null || request.contactName() != null
                || request.contactPhone() != null || request.address() != null
                || request.storefrontUrl() != null || request.licenseUrl() != null;
        if (!anyField) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "至少提供一个可更新字段");
        }
        requireStoreExists(storeId);
        LambdaUpdateWrapper<Store> update = new LambdaUpdateWrapper<Store>()
                .eq(Store::getId, storeId)
                .set(Store::getUpdateBy, userId);
        if (request.storeName() != null) {
            String value = request.storeName().trim();
            if (value.isEmpty()) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "门店名称不能为空");
            }
            update.set(Store::getStoreName, value);
        }
        if (request.contactName() != null) {
            update.set(Store::getContactName, trimToNull(request.contactName()));
        }
        if (request.contactPhone() != null) {
            String value = request.contactPhone().trim();
            if (value.isEmpty()) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "联系电话不能为空");
            }
            update.set(Store::getContactPhone, value);
        }
        if (request.address() != null) {
            String value = request.address().trim();
            if (value.isEmpty()) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "详细地址不能为空");
            }
            update.set(Store::getAddress, value);
        }
        if (request.storefrontUrl() != null) {
            update.set(Store::getStorefrontUrl, trimToNull(request.storefrontUrl()));
        }
        if (request.licenseUrl() != null) {
            update.set(Store::getLicenseUrl, trimToNull(request.licenseUrl()));
        }
        int affected = storeMapper.update(null, update);
        if (affected != 1) {
            throw new BizException(StoreErrorCode.STORE_NOT_FOUND);
        }
        log.info("store updated storeId={} operator={}", storeId, userId);
        return StoreAssembler.toDetail(storeMapper.selectById(storeId));
    }

    /** 老板账号查询自己关联的全部门店（含成员状态，用于切换与展示）。 */
    public List<StoreSummaryVo> listMyStores() {
        Long userId = currentUserContextFacade.currentUserId();
        List<StoreMember> members = storeMemberMapper.selectList(new LambdaQueryWrapper<StoreMember>()
                .eq(StoreMember::getUserId, userId)
                .orderByDesc(StoreMember::getIsDefault)
                .orderByAsc(StoreMember::getId));
        if (members.isEmpty()) {
            return List.of();
        }
        List<Long> storeIds = members.stream().map(StoreMember::getStoreId).distinct().toList();
        Map<Long, Store> storeMap = storeMapper.selectList(new LambdaQueryWrapper<Store>()
                        .in(Store::getId, storeIds))
                .stream().collect(Collectors.toMap(Store::getId, Function.identity()));
        return members.stream()
                .filter(m -> storeMap.containsKey(m.getStoreId()))
                .map(m -> {
                    Store s = storeMap.get(m.getStoreId());
                    return new StoreSummaryVo(m.getStoreId(), s.getStoreNo(), s.getStoreName(),
                            m.getMemberRole(), m.getStatus(), m.getIsDefault() != null && m.getIsDefault() == 1,
                            s.getAuthStatus(), s.getProvinceCode(), s.getCityCode(), s.getSalesmanId());
                })
                .toList();
    }

    /** 后台门店列表（鉴权由 Controller @SaCheckRole 保证）。 */
    public List<StoreDetailVo> adminListStores(String authStatus, String keyword, Long salesmanId) {
        LambdaQueryWrapper<Store> wrapper = new LambdaQueryWrapper<>();
        if (authStatus != null && !authStatus.isBlank()) {
            wrapper.eq(Store::getAuthStatus, authStatus.trim());
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(Store::getStoreName, kw).or().like(Store::getStoreNo, kw));
        }
        if (salesmanId != null) {
            wrapper.eq(Store::getSalesmanId, salesmanId);
        }
        wrapper.orderByDesc(Store::getId);
        return storeMapper.selectList(wrapper).stream().map(StoreAssembler::toDetail).toList();
    }

    public StoreDetailVo adminGetStoreDetail(Long storeId) {
        return StoreAssembler.toDetail(requireStoreExists(storeId));
    }

    /** 认证审核：仅 PENDING 可审核，条件 UPDATE 校验影响行数 == 1 并写审计。 */
    @Transactional
    public StoreDetailVo auditStore(Long storeId, StoreAuditRequest request, Long operatorId) {
        String decision = request.decision() == null ? "" : request.decision().trim();
        if (!StoreAuthStatus.APPROVED.name().equals(decision) && !StoreAuthStatus.REJECTED.name().equals(decision)) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "decision 仅支持 APPROVED / REJECTED");
        }
        Store store = requireStoreExists(storeId);
        if (!StoreAuthStatus.PENDING.name().equals(store.getAuthStatus())) {
            throw new BizException(StoreErrorCode.AUDIT_STATUS_INVALID);
        }
        String remark = trimToNull(request.remark());
        int affected = storeMapper.auditStore(storeId, decision, LocalDateTime.now(), operatorId, remark);
        if (affected != 1) {
            throw new BizException(StoreErrorCode.AUDIT_STATUS_INVALID);
        }
        customerAuditService.record(CustomerAuditBizType.STORE_AUDIT, storeId, store.getOwnerUserId(), operatorId,
                Map.of("decision", decision, "remark", remark == null ? "" : remark));
        log.info("store audited storeId={} decision={} operator={}", storeId, decision, operatorId);
        return StoreAssembler.toDetail(storeMapper.selectById(storeId));
    }

    public Store requireStoreExists(Long storeId) {
        Store store = storeId == null ? null : storeMapper.selectById(storeId);
        if (store == null) {
            throw new BizException(StoreErrorCode.STORE_NOT_FOUND);
        }
        return store;
    }

    private void validateCoordinate(BigDecimal lng, BigDecimal lat) {
        if (lng == null || lat == null) {
            throw new BizException(StoreErrorCode.INVALID_COORDINATE);
        }
        if (lng.compareTo(BigDecimal.valueOf(-180)) < 0 || lng.compareTo(BigDecimal.valueOf(180)) > 0
                || lat.compareTo(BigDecimal.valueOf(-90)) < 0 || lat.compareTo(BigDecimal.valueOf(90)) > 0) {
            throw new BizException(StoreErrorCode.INVALID_COORDINATE);
        }
        if (lng.scale() > 6 || lat.scale() > 6) {
            throw new BizException(StoreErrorCode.INVALID_COORDINATE);
        }
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
