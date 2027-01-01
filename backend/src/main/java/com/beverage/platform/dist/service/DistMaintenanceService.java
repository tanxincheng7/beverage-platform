package com.beverage.platform.dist.service;

import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.beverage.platform.common.enums.CommissionLedgerStatus;
import com.beverage.platform.dist.facade.DistMaintenanceFacade;
import com.beverage.platform.dist.mapper.DistCommissionLedgerMapper;

/**
 * 佣金解锁定时任务服务：游标 id > lastId 分批 LIMIT 100，逐笔独立短事务解锁，防止单条脏数据饿死后续流水。
 */
@Service
public class DistMaintenanceService implements DistMaintenanceFacade {

    private static final Logger log = LoggerFactory.getLogger(DistMaintenanceService.class);
    private static final int BATCH_SIZE = 100;
    private static final int MAX_ROUNDS = 1000;

    private final DistCommissionLedgerMapper ledgerMapper;
    private final CommissionUnlockTxService unlockTxService;

    public DistMaintenanceService(DistCommissionLedgerMapper ledgerMapper,
                                  CommissionUnlockTxService unlockTxService) {
        this.ledgerMapper = ledgerMapper;
        this.unlockTxService = unlockTxService;
    }

    @Override
    public int unlockAvailableCommissions() {
        int unlocked = 0;
        long lastId = 0L;
        for (int round = 0; round < MAX_ROUNDS; round++) {
            List<Long> ids = ledgerMapper.selectUnlockCandidateIds(lastId);
            if (ids.isEmpty()) {
                break;
            }
            lastId = ids.get(ids.size() - 1);
            for (Long id : ids) {
                try {
                    if (unlockTxService.unlockLedger(id, CommissionLedgerStatus.WAIT_AFTER_SALE.name())) {
                        unlocked++;
                    }
                } catch (RuntimeException e) {
                    log.warn("commission unlock failed ledgerId={} error={} at={}", id, e.getClass().getSimpleName(),
                            LocalDateTime.now());
                }
            }
            if (ids.size() < BATCH_SIZE) {
                break;
            }
        }
        return unlocked;
    }
}
