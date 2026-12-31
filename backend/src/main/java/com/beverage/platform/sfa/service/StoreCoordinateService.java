package com.beverage.platform.sfa.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.customer.facade.StoreSfaFacade;
import com.beverage.platform.customer.facade.StoreSnapshotFacade;
import com.beverage.platform.customer.facade.StoreSnapshotInfo;
import com.beverage.platform.sfa.dto.CoordinateSubmitVo;
import com.beverage.platform.sfa.entity.StoreCoordinateSubmit;
import com.beverage.platform.sfa.error.SfaErrorCode;
import com.beverage.platform.sfa.mapper.StoreCoordinateSubmitMapper;
import com.beverage.platform.sfa.support.GeoDistanceUtils;
import com.beverage.platform.sfa.support.SfaConstants;

/**
 * 门店首次坐标提报与后台审核锁定：归属业务员提报 PENDING；审核通过时条件 UPDATE 仅当门店坐标为空才写入，
 * 已锁定坐标严禁被覆盖。
 */
@Service
public class StoreCoordinateService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final StoreCoordinateSubmitMapper submitMapper;
    private final StoreSnapshotFacade storeSnapshotFacade;
    private final StoreSfaFacade storeSfaFacade;

    public StoreCoordinateService(StoreCoordinateSubmitMapper submitMapper, StoreSnapshotFacade storeSnapshotFacade,
                                  StoreSfaFacade storeSfaFacade) {
        this.submitMapper = submitMapper;
        this.storeSnapshotFacade = storeSnapshotFacade;
        this.storeSfaFacade = storeSfaFacade;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CoordinateSubmitVo submit(Long salesmanId, Long storeId, BigDecimal lng, BigDecimal lat) {
        GeoDistanceUtils.validateGcj02(lng, lat);
        if (storeId == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "storeId 不能为空");
        }
        StoreSnapshotInfo store = storeSnapshotFacade.getStoreSnapshot(storeId);
        if (store == null || !salesmanId.equals(store.salesmanId())) {
            throw new BizException(SfaErrorCode.NOT_STORE_SALESMAN);
        }
        if (store.lng() != null && store.lat() != null) {
            throw new BizException(CommonErrorCode.CONFLICT, "门店坐标已锁定，禁止覆盖");
        }
        BigDecimal normalizedLng = lng.setScale(6, RoundingMode.HALF_UP);
        BigDecimal normalizedLat = lat.setScale(6, RoundingMode.HALF_UP);
        String key = idempotentKey(storeId, salesmanId, normalizedLng, normalizedLat);
        StoreCoordinateSubmit existing = submitMapper.selectByIdempotentKey(key);
        if (existing != null) {
            return CoordinateSubmitVo.from(existing);
        }
        StoreCoordinateSubmit s = buildPendingSubmission(salesmanId, storeId, normalizedLng, normalizedLat);
        try {
            submitMapper.insert(s);
        } catch (DuplicateKeyException e) {
            StoreCoordinateSubmit dup = submitMapper.selectByIdempotentKey(key);
            if (dup != null) {
                return CoordinateSubmitVo.from(dup);
            }
            throw new BizException(CommonErrorCode.CONFLICT, "坐标提报重复提交");
        }
        return CoordinateSubmitVo.from(submitMapper.selectById(s.getId()));
    }

    /** 构造待审核坐标提报实体（坐标须已归一化并完成归属/范围校验；由事务方决定何时落库） */
    public StoreCoordinateSubmit buildPendingSubmission(Long salesmanId, Long storeId, BigDecimal normalizedLng,
                                                        BigDecimal normalizedLat) {
        StoreCoordinateSubmit s = new StoreCoordinateSubmit();
        s.setId(IdWorker.getId());
        s.setStoreId(storeId);
        s.setSalesmanId(salesmanId);
        s.setLng(normalizedLng.setScale(6, RoundingMode.HALF_UP));
        s.setLat(normalizedLat.setScale(6, RoundingMode.HALF_UP));
        s.setCoordinateSystem(SfaConstants.COORDINATE_SYSTEM_GCJ02);
        s.setStatus(SfaConstants.SUBMIT_STATUS_PENDING);
        s.setIdempotentKey(idempotentKey(storeId, salesmanId, s.getLng(), s.getLat()));
        return s;
    }

    private static String idempotentKey(Long storeId, Long salesmanId, BigDecimal lng, BigDecimal lat) {
        return "store-coord:" + storeId + ":" + salesmanId + ":" + lng.toPlainString() + ":" + lat.toPlainString();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CoordinateSubmitVo approve(Long operatorId, Long submitId) {
        StoreCoordinateSubmit initial = submitId == null ? null : submitMapper.selectById(submitId);
        if (initial == null) {
            throw new BizException(SfaErrorCode.NOT_FOUND, "坐标提报不存在");
        }
        // 统一锁序：先锁门店行，再锁提报行（并发审批同门店不同提报时串行化，避免循环等待）
        storeSfaFacade.lockStoreRow(initial.getStoreId());
        StoreCoordinateSubmit s = submitMapper.selectByIdForUpdate(submitId);
        if (s == null) {
            throw new BizException(SfaErrorCode.NOT_FOUND, "坐标提报不存在");
        }
        if (!SfaConstants.SUBMIT_STATUS_PENDING.equals(s.getStatus())) {
            throw new BizException(CommonErrorCode.CONFLICT, "仅待审核坐标提报可审批");
        }
        boolean locked = storeSfaFacade.lockFirstCoordinate(s.getStoreId(), s.getLng(), s.getLat());
        if (!locked) {
            throw new BizException(CommonErrorCode.CONFLICT, "门店坐标已锁定或门店不存在，禁止覆盖");
        }
        LocalDateTime now = LocalDateTime.now(ZONE);
        int affected = submitMapper.casAudit(s.getId(), SfaConstants.SUBMIT_STATUS_PENDING,
                SfaConstants.SUBMIT_STATUS_APPROVED, operatorId, now, "审核通过");
        if (affected != 1) {
            throw new BizException(CommonErrorCode.CONFLICT);
        }
        submitMapper.rejectOtherPending(s.getStoreId(), s.getId(), operatorId, now, "门店坐标已锁定");
        return CoordinateSubmitVo.from(submitMapper.selectById(s.getId()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CoordinateSubmitVo reject(Long operatorId, Long submitId, String auditRemark) {
        String remark = auditRemark == null ? "" : auditRemark.trim();
        if (remark.isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "驳回原因必填");
        }
        StoreCoordinateSubmit initial = submitId == null ? null : submitMapper.selectById(submitId);
        if (initial == null) {
            throw new BizException(SfaErrorCode.NOT_FOUND, "坐标提报不存在");
        }
        storeSfaFacade.lockStoreRow(initial.getStoreId());
        StoreCoordinateSubmit s = submitMapper.selectByIdForUpdate(submitId);
        if (s == null) {
            throw new BizException(SfaErrorCode.NOT_FOUND, "坐标提报不存在");
        }
        if (!SfaConstants.SUBMIT_STATUS_PENDING.equals(s.getStatus())) {
            throw new BizException(CommonErrorCode.CONFLICT, "仅待审核坐标提报可审批");
        }
        int affected = submitMapper.casAudit(s.getId(), SfaConstants.SUBMIT_STATUS_PENDING,
                SfaConstants.SUBMIT_STATUS_REJECTED, operatorId, LocalDateTime.now(ZONE), remark);
        if (affected != 1) {
            throw new BizException(CommonErrorCode.CONFLICT);
        }
        return CoordinateSubmitVo.from(submitMapper.selectById(s.getId()));
    }

    public List<CoordinateSubmitVo> list(String status, Long storeId) {
        String normalizedStatus = status == null || status.isBlank() ? null : status.trim();
        return submitMapper.list(normalizedStatus, storeId).stream().map(CoordinateSubmitVo::from).toList();
    }
}
