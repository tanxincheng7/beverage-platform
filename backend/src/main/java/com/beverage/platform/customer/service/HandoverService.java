package com.beverage.platform.customer.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.auth.facade.CurrentUserContextFacade;
import com.beverage.platform.common.enums.HandoverBizType;
import com.beverage.platform.common.enums.HandoverMode;
import com.beverage.platform.common.enums.RoleCode;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.spi.HandoverContext;
import com.beverage.platform.common.spi.HandoverDomainHook;
import com.beverage.platform.customer.dto.HandoverRequest;
import com.beverage.platform.customer.dto.HandoverResultVo;
import com.beverage.platform.customer.entity.HandoverLog;
import com.beverage.platform.customer.entity.Store;
import com.beverage.platform.customer.error.StoreErrorCode;
import com.beverage.platform.customer.mapper.HandoverLogMapper;
import com.beverage.platform.customer.mapper.StoreMapper;

import tools.jackson.databind.json.JsonMapper;

/**
 * 离职一键交接（门店与待办域）：单事务迁移门店归属 + 写 biz_handover_log + 调用 HandoverDomainHook 扩展点。
 * 交接允许豁免跨区域校验，但必须在审计快照中记录 regionBypass=true。
 */
@Service
public class HandoverService {

    private static final Logger log = LoggerFactory.getLogger(HandoverService.class);

    private final StoreMapper storeMapper;
    private final HandoverLogMapper handoverLogMapper;
    private final CurrentUserContextFacade currentUserContextFacade;
    private final List<HandoverDomainHook> hooks;
    private final JsonMapper jsonMapper;

    public HandoverService(StoreMapper storeMapper,
                           HandoverLogMapper handoverLogMapper,
                           CurrentUserContextFacade currentUserContextFacade,
                           List<HandoverDomainHook> hooks,
                           JsonMapper jsonMapper) {
        this.storeMapper = storeMapper;
        this.handoverLogMapper = handoverLogMapper;
        this.currentUserContextFacade = currentUserContextFacade;
        this.hooks = hooks;
        this.jsonMapper = jsonMapper;
    }

    @Transactional
    public HandoverResultVo handover(HandoverRequest request, Long operatorId) {
        Long fromUserId = request.fromSalesmanId();
        Long toUserId = request.toSalesmanId();
        if (fromUserId == null || toUserId == null || fromUserId.equals(toUserId)) {
            throw new BizException(StoreErrorCode.HANDOVER_VALIDATION_FAILED, "交接双方业务员不能为空或相同");
        }
        if (!currentUserContextFacade.isEnabledUser(toUserId)
                || !currentUserContextFacade.hasRole(toUserId, RoleCode.SALESMAN)) {
            throw new BizException(StoreErrorCode.TARGET_USER_NOT_FOUND);
        }

        List<Store> targets = selectTargetStores(request, fromUserId);
        if (targets.isEmpty()) {
            throw new BizException(StoreErrorCode.HANDOVER_VALIDATION_FAILED, "无可交接门店");
        }
        boolean hasStoreIds = request.storeIds() != null && !request.storeIds().isEmpty();
        HandoverMode effectiveMode;
        if (request.mode() == HandoverMode.PARTIAL_STORE_TRANSFER) {
            if (!hasStoreIds) {
                throw new BizException(StoreErrorCode.HANDOVER_VALIDATION_FAILED, "部分门店划转必须指定 storeIds");
            }
            effectiveMode = HandoverMode.PARTIAL_STORE_TRANSFER;
        } else if (request.mode() == HandoverMode.RESIGNATION) {
            long totalFromStores = storeMapper.selectCount(new LambdaQueryWrapper<Store>()
                    .eq(Store::getSalesmanId, fromUserId));
            if (targets.size() < totalFromStores) {
                throw new BizException(StoreErrorCode.HANDOVER_VALIDATION_FAILED,
                        "离职交接仍留有未划转门店，请使用 PARTIAL_STORE_TRANSFER 或划转全部门店");
            }
            effectiveMode = HandoverMode.RESIGNATION;
        } else {
            // 未显式声明模式：传入非空 storeIds 一律按部分门店划转处理，未传则视为整人离职全量交接
            effectiveMode = hasStoreIds ? HandoverMode.PARTIAL_STORE_TRANSFER : HandoverMode.RESIGNATION;
        }

        LocalDateTime now = LocalDateTime.now();
        long handoverLogId = IdWorker.getId();
        List<Long> storeIds = targets.stream().map(Store::getId).toList();
        List<Map<String, Object>> storeSnapshots = new ArrayList<>();
        for (Store store : targets) {
            Map<String, Object> snap = new LinkedHashMap<>();
            snap.put("storeId", store.getId());
            snap.put("storeNo", store.getStoreNo());
            snap.put("beforeSalesmanId", store.getSalesmanId());
            snap.put("beforeBindTime", store.getBindTime() == null ? null : store.getBindTime().toString());
            storeSnapshots.add(snap);
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("regionBypass", true);
        snapshot.put("handoverMode", effectiveMode.name());
        snapshot.put("stores", storeSnapshots);

        HandoverLog handoverLog = new HandoverLog();
        handoverLog.setId(handoverLogId);
        handoverLog.setBizType(HandoverBizType.STORE.name());
        handoverLog.setFromUserId(fromUserId);
        handoverLog.setToUserId(toUserId);
        handoverLog.setOperatorId(operatorId);
        handoverLog.setTransferCount(storeIds.size());
        handoverLog.setBizIds(jsonMapper.writeValueAsString(storeIds));
        handoverLog.setSnapshot(jsonMapper.writeValueAsString(snapshot));
        handoverLog.setRemark(request.remark());
        handoverLogMapper.insert(handoverLog);

        for (Long storeId : storeIds) {
            int affected = storeMapper.handoverStore(storeId, fromUserId, toUserId, now, operatorId);
            if (affected != 1) {
                throw new BizException(StoreErrorCode.HANDOVER_VALIDATION_FAILED, "门店归属已变更，交接整体回滚");
            }
        }

        HandoverContext context = new HandoverContext(handoverLogId, fromUserId, toUserId, operatorId, storeIds, true,
                effectiveMode);
        for (HandoverDomainHook hook : hooks) {
            log.info("handover hook invoke domain={} handoverLogId={}", hook.domain(), handoverLogId);
            hook.onStoreHandover(context);
        }
        log.info("store handover done handoverLogId={} from={} to={} count={} operator={}",
                handoverLogId, fromUserId, toUserId, storeIds.size(), operatorId);
        return new HandoverResultVo(handoverLogId, storeIds.size());
    }

    private List<Store> selectTargetStores(HandoverRequest request, Long fromUserId) {
        List<Long> requestedIds = request.storeIds() == null ? List.of() : request.storeIds().stream()
                .filter(Objects::nonNull).distinct().toList();
        if (requestedIds.isEmpty()) {
            return storeMapper.selectList(new LambdaQueryWrapper<Store>()
                    .eq(Store::getSalesmanId, fromUserId)
                    .orderByAsc(Store::getId));
        }
        List<Store> stores = storeMapper.selectList(new LambdaQueryWrapper<Store>()
                .in(Store::getId, requestedIds));
        if (stores.size() != requestedIds.size()) {
            throw new BizException(StoreErrorCode.HANDOVER_VALIDATION_FAILED, "存在不存在或已删除的门店");
        }
        for (Store store : stores) {
            if (!fromUserId.equals(store.getSalesmanId())) {
                throw new BizException(StoreErrorCode.HANDOVER_VALIDATION_FAILED, "门店当前不归属离职业务员");
            }
        }
        return stores;
    }
}
