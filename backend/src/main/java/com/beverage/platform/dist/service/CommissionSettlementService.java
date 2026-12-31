package com.beverage.platform.dist.service;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.beverage.platform.common.enums.CommissionLedgerStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.CreditBillSettledEvent;
import com.beverage.platform.common.spi.CreditBillSettledHook;
import com.beverage.platform.dist.entity.DistCommissionLedger;
import com.beverage.platform.dist.mapper.DistCommissionLedgerMapper;

/**
 * 回款结清联动解锁（CreditBillSettledHook）：账单首次 SETTLED 时在信用核销事务内逐单处理
 * WAIT_REPAYMENT 的 EARN 流水：已过售后期且无在途退货 → AVAILABLE 并原子增加账户余额；
 * 否则 WAIT_REPAYMENT → WAIT_AFTER_SALE（留待售后期满后定时任务解锁）。PART_PAID 不触发本 hook。
 */
@Service
public class CommissionSettlementService implements CreditBillSettledHook {

    private final DistCommissionLedgerMapper ledgerMapper;
    private final CommissionUnlockTxService unlockTxService;

    public CommissionSettlementService(DistCommissionLedgerMapper ledgerMapper,
                                       CommissionUnlockTxService unlockTxService) {
        this.ledgerMapper = ledgerMapper;
        this.unlockTxService = unlockTxService;
    }

    @Override
    @Transactional
    public void onBillSettled(CreditBillSettledEvent event) {
        if (event == null || event.orderIds() == null || event.orderIds().isEmpty()) {
            return;
        }
        for (Long orderId : event.orderIds()) {
            List<DistCommissionLedger> rows = ledgerMapper.selectWaitRepaymentEarnByOrderForUpdate(orderId);
            if (rows.isEmpty()) {
                continue;
            }
            boolean ready = unlockTxService.isOrderReadyForUnlock(orderId);
            for (DistCommissionLedger row : rows) {
                if (ready) {
                    unlockTxService.unlockLedger(row.getId(), CommissionLedgerStatus.WAIT_REPAYMENT.name());
                } else {
                    int affected = ledgerMapper.casStatus(row.getId(), CommissionLedgerStatus.WAIT_REPAYMENT.name(),
                            CommissionLedgerStatus.WAIT_AFTER_SALE.name(), LocalDateTime.now());
                    if (affected != 1) {
                        throw new BizException(CommonErrorCode.CONFLICT, "佣金流水状态并发变更");
                    }
                }
            }
        }
    }
}
