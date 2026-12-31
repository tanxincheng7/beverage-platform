package com.beverage.platform.sfa.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.CoordinateSource;
import com.beverage.platform.common.enums.VisitStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.ObjectStorageSpi;
import com.beverage.platform.common.spi.UserDisplayNameProvider;
import com.beverage.platform.customer.facade.StoreSfaFacade;
import com.beverage.platform.customer.facade.StoreSnapshotFacade;
import com.beverage.platform.customer.facade.StoreSnapshotInfo;
import com.beverage.platform.sfa.dto.VisitAuditRequest;
import com.beverage.platform.sfa.dto.VisitDashboardVo;
import com.beverage.platform.sfa.dto.VisitVo;
import com.beverage.platform.sfa.entity.StoreCoordinateSubmit;
import com.beverage.platform.sfa.entity.VisitLog;
import com.beverage.platform.sfa.error.SfaErrorCode;
import com.beverage.platform.sfa.mapper.VisitLogMapper;
import com.beverage.platform.sfa.support.GeoDistanceUtils;
import com.beverage.platform.sfa.support.SfaConfigReader;
import com.beverage.platform.sfa.support.SfaConstants;
import com.beverage.platform.sfa.support.WatermarkService;

/**
 * 拜访打卡（0 元方案）：归属校验、MIME/魔数校验、gcj02 距离与降级策略、后端服务器时间水印、
 * 同日同店幂等；图片/水印合成与对象存储调用均在数据库事务之外执行（符合 AGENTS §3.5），
 * 坐标提报与拜访落库合并到独立短事务。
 */
@Service
public class VisitService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final VisitLogMapper visitLogMapper;
    private final VisitTxService visitTxService;
    private final StoreCoordinateService coordinateService;
    private final StoreSnapshotFacade storeSnapshotFacade;
    private final StoreSfaFacade storeSfaFacade;
    private final SfaConfigReader configReader;
    private final WatermarkService watermarkService;
    private final ObjectStorageSpi objectStorage;
    private final UserDisplayNameProvider userDisplayNameProvider;

    public VisitService(VisitLogMapper visitLogMapper, VisitTxService visitTxService,
                        StoreCoordinateService coordinateService, StoreSnapshotFacade storeSnapshotFacade,
                        StoreSfaFacade storeSfaFacade, SfaConfigReader configReader,
                        WatermarkService watermarkService, ObjectStorageSpi objectStorage,
                        UserDisplayNameProvider userDisplayNameProvider) {
        this.visitLogMapper = visitLogMapper;
        this.visitTxService = visitTxService;
        this.coordinateService = coordinateService;
        this.storeSnapshotFacade = storeSnapshotFacade;
        this.storeSfaFacade = storeSfaFacade;
        this.configReader = configReader;
        this.watermarkService = watermarkService;
        this.objectStorage = objectStorage;
        this.userDisplayNameProvider = userDisplayNameProvider;
    }

    public VisitVo checkIn(Long salesmanId, Long storeId, BigDecimal lng, BigDecimal lat,
                           String coordinateSource, String clientType, String abnormalReason,
                           BigDecimal storeLng, BigDecimal storeLat, String photoContentType, byte[] photoBytes) {
        if (storeId == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "storeId 不能为空");
        }
        StoreSnapshotInfo store = storeSnapshotFacade.getStoreSnapshot(storeId);
        if (store == null || !salesmanId.equals(store.salesmanId())) {
            throw new BizException(SfaErrorCode.NOT_STORE_SALESMAN);
        }
        GeoDistanceUtils.validateGcj02(lng, lat);
        CoordinateSource source;
        try {
            source = coordinateSource == null || coordinateSource.isBlank()
                    ? CoordinateSource.GPS : CoordinateSource.valueOf(coordinateSource.trim().toUpperCase());
        } catch (RuntimeException e) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "coordinateSource 仅支持 GPS/MANUAL");
        }
        String client = clientType == null || clientType.isBlank()
                ? SfaConstants.CLIENT_APP : clientType.trim().toUpperCase();
        if (!SfaConstants.CLIENT_APP.equals(client) && !SfaConstants.CLIENT_MP_WEIXIN.equals(client)) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "clientType 仅支持 APP/MP_WEIXIN");
        }
        String reason = trimToNull(abnormalReason);
        if (reason != null && reason.length() > 450) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "异常说明不能超过 450 字");
        }
        String mode = configReader.mpLocationMode();
        if (source == CoordinateSource.MANUAL) {
            if (SfaConstants.LOCATION_MODE_GPS.equals(mode)) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "当前定位模式仅允许原生 GPS 打卡");
            }
            if (SfaConstants.LOCATION_MODE_APP_ONLY.equals(mode)) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "APP_ONLY 模式禁止小程序/手动选点降级打卡");
            }
            if (reason == null) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "降级手动选点打卡必须填写说明");
            }
        }
        if (photoBytes == null || photoBytes.length == 0) {
            throw new BizException(SfaErrorCode.PHOTO_MISSING);
        }
        String extension = watermarkService.detectImageExtension(photoBytes, photoContentType);

        LocalDateTime punchTime = LocalDateTime.now(ZONE);
        String punchDate = punchTime.toLocalDate().toString();
        String idempotentKey = "visit:" + salesmanId + ":" + storeId + ":" + punchDate;
        VisitLog existing = visitLogMapper.selectByIdempotentKey(idempotentKey);
        if (existing != null) {
            return VisitVo.from(existing);
        }

        BigDecimal effectiveStoreLng;
        BigDecimal effectiveStoreLat;
        boolean storePending = false;
        if (store.lng() != null && store.lat() != null) {
            effectiveStoreLng = store.lng();
            effectiveStoreLat = store.lat();
        } else {
            GeoDistanceUtils.validateGcj02(storeLng, storeLat);
            effectiveStoreLng = storeLng.setScale(6, RoundingMode.HALF_UP);
            effectiveStoreLat = storeLat.setScale(6, RoundingMode.HALF_UP);
            storePending = true;
        }

        int distanceM = GeoDistanceUtils.distanceMeters(lng, lat, effectiveStoreLng, effectiveStoreLat);
        int thresholdM = configReader.thresholdMeters();
        boolean overDistance = distanceM > thresholdM;
        if (overDistance && reason == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "打卡超出允许距离阈值，请填写异常说明");
        }
        String status;
        if (source == CoordinateSource.MANUAL || overDistance || storePending) {
            status = VisitStatus.PENDING_REVIEW.name();
        } else {
            status = VisitStatus.NORMAL.name();
        }
        StoreCoordinateSubmit pendingCoordinate = null;
        if (storePending) {
            reason = reason == null ? SfaConstants.COORDINATE_PENDING_REMARK
                    : reason + "；" + SfaConstants.COORDINATE_PENDING_REMARK;
            if (reason.length() > 500) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "异常说明过长");
            }
            pendingCoordinate = coordinateService.buildPendingSubmission(salesmanId, storeId,
                    effectiveStoreLng, effectiveStoreLat);
        }

        String storeName = store.storeName() == null ? "门店#" + storeId : store.storeName();
        String salesmanName = resolveSalesmanName(salesmanId);
        String timeText = punchTime.format(TIME_FMT);
        String lngText = lng.toPlainString();
        String latText = lat.toPlainString();
        String cjkText = storeName + " | " + salesmanName + " | " + timeText + " | " + lngText + "," + latText
                + " | 距门店" + distanceM + "米";
        String asciiText = "Store#" + storeId + " | Salesman#" + salesmanId + " | " + timeText + " | " + lngText
                + "," + latText + " | " + distanceM + "m";
        byte[] watermarkedBytes = watermarkService.renderWatermark(photoBytes, extension, cjkText, asciiText);

        String unique = UUID.randomUUID().toString().replace("-", "");
        String originalKey = "sfa/visits/" + salesmanId + "/" + storeId + "/" + punchDate + "/" + unique
                + "/original." + extension;
        String watermarkedKey = "sfa/visits/" + salesmanId + "/" + storeId + "/" + punchDate + "/" + unique
                + "/watermarked.jpg";
        String originalContentType = "png".equals(extension) ? "image/png" : "image/jpeg";
        objectStorage.putObject(originalKey, photoBytes, originalContentType);
        objectStorage.putObject(watermarkedKey, watermarkedBytes, "image/jpeg");

        VisitLog log = new VisitLog();
        log.setId(IdWorker.getId());
        log.setSalesmanId(salesmanId);
        log.setStoreId(storeId);
        log.setPunchTime(punchTime);
        log.setLng(lng);
        log.setLat(lat);
        log.setCoordinateSystem(SfaConstants.COORDINATE_SYSTEM_GCJ02);
        log.setCoordinateSource(source.name());
        log.setStoreLng(effectiveStoreLng);
        log.setStoreLat(effectiveStoreLat);
        log.setDistanceM(distanceM);
        log.setThresholdM(thresholdM);
        log.setStatus(status);
        log.setAbnormalRemark(reason);
        log.setPhotoUrl(watermarkedKey);
        log.setOriginalPhotoUrl(originalKey);
        log.setWatermarkedAt(punchTime);
        log.setDegradedFlag(source == CoordinateSource.MANUAL ? 1 : 0);
        log.setIdempotentKey(idempotentKey);
        return VisitVo.from(visitTxService.createIfAbsent(log, pendingCoordinate));
    }

    public List<VisitVo> listMine(Long salesmanId, String status) {
        LambdaQueryWrapper<VisitLog> wrapper = new LambdaQueryWrapper<VisitLog>()
                .eq(VisitLog::getSalesmanId, salesmanId);
        if (status != null && !status.isBlank()) {
            wrapper.eq(VisitLog::getStatus, status.trim());
        }
        wrapper.orderByDesc(VisitLog::getPunchTime).orderByDesc(VisitLog::getId).last("LIMIT 200");
        return visitLogMapper.selectList(wrapper).stream().map(VisitVo::from).toList();
    }

    public VisitDashboardVo dashboard(Long salesmanId) {
        LocalDate today = LocalDate.now(ZONE);
        LocalDateTime monthStart = today.withDayOfMonth(1).atStartOfDay();
        LocalDateTime monthEnd = monthStart.plusMonths(1);
        long storeCount = storeSfaFacade.countStoresBySalesman(salesmanId);
        int monthVisits = visitLogMapper.countBySalesmanInRange(salesmanId, monthStart, monthEnd);
        int pending = visitLogMapper.countPendingReview(salesmanId);
        return new VisitDashboardVo(storeCount, monthVisits, pending);
    }

    public List<VisitVo> listAdmin(String status, Long salesmanId, Long storeId) {
        LambdaQueryWrapper<VisitLog> wrapper = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) {
            wrapper.eq(VisitLog::getStatus, status.trim());
        }
        if (salesmanId != null) {
            wrapper.eq(VisitLog::getSalesmanId, salesmanId);
        }
        if (storeId != null) {
            wrapper.eq(VisitLog::getStoreId, storeId);
        }
        wrapper.orderByDesc(VisitLog::getPunchTime).orderByDesc(VisitLog::getId).last("LIMIT 500");
        return visitLogMapper.selectList(wrapper).stream().map(VisitVo::from).toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public VisitVo audit(Long operatorId, Long visitId, VisitAuditRequest request) {
        String target = request == null || request.status() == null ? "" : request.status().trim().toUpperCase();
        if (!VisitStatus.APPROVED.name().equals(target) && !VisitStatus.REJECTED.name().equals(target)) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "审批状态仅支持 APPROVED/REJECTED");
        }
        VisitLog visit = visitId == null ? null : visitLogMapper.selectVisitById(visitId);
        if (visit == null) {
            throw new BizException(SfaErrorCode.NOT_FOUND);
        }
        if (target.equals(visit.getStatus())) {
            return VisitVo.from(visit);
        }
        if (!VisitStatus.PENDING_REVIEW.name().equals(visit.getStatus())) {
            throw new BizException(CommonErrorCode.CONFLICT, "仅待审核拜访记录可审批");
        }
        String remark = trimToNull(request.auditRemark());
        LocalDateTime now = LocalDateTime.now(ZONE);
        int affected = visitLogMapper.casAudit(visitId, VisitStatus.PENDING_REVIEW.name(), target, operatorId, now, remark);
        if (affected != 1) {
            throw new BizException(CommonErrorCode.CONFLICT, "拜访记录状态已变更");
        }
        return VisitVo.from(visitLogMapper.selectVisitById(visitId));
    }

    private String resolveSalesmanName(Long salesmanId) {
        String displayName = userDisplayNameProvider.getDisplayName(salesmanId);
        return displayName == null ? "业务员#" + salesmanId : displayName;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
