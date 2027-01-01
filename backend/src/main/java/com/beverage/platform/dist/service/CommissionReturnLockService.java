package com.beverage.platform.dist.service;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.beverage.platform.common.enums.CommissionLedgerStatus;
import com.beverage.platform.common.enums.CommissionLedgerType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.OrderReturnApprovedEvent;
import com.beverage.platform.common.spi.OrderReturnApprovedHook;
import com.beverage.platform.common.spi.OrderReturnRejectedOrCancelledEvent;
import com.beverage.platform.common.spi.OrderReturnRejectedOrCancelledHook;
import com.beverage.platform.dist.entity.DistCommissionLedger;
import com.beverage.platform.dist.mapper.DistCommissionLedgerMapper;

/**
 * 退货审核通过即原子锁回已 AVAILABLE 佣金（AVAILABLE -> LOCKED_CLAWBACK，处于审核事务内）；
 * 若退货申请被驳回/撤回且该订单无其他在途退货，则把尚未产生冲销流水的 LOCKED_CLAWBACK 恢复 AVAILABLE。
 * 最终负数 REVERSAL 与账户扣减仍由 OrderReturnCompletedHook（CommissionClawbackService）幂等完成。
 */
@Service
public class CommissionReturnLockService implements OrderReturnApprovedHook, OrderReturnRejectedOrCancelledHook {

    private final DistCommissionLedgerMapper ledgerMapper;
    private final JdbcTemplate jdbcTemplate;

    public CommissionReturnLockService(DistCommissionLedgerMapper ledgerMapper, JdbcTemplate jdbcTemplate) {
        this.ledgerMapper = ledgerMapper;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void onReturnApproved(OrderReturnApprovedEvent event) {
        if (event == null || event.orderId() == null || event.returnId() == null) {
            return;
        }
        LocalDateTime now = event.approvedAt() == null ? LocalDateTime.now() : event.approvedAt();
        List<DistCommissionLedger> earnLedgers = ledgerMapper.selectEarnByOrderForUpdate(event.orderId());
        for (DistCommissionLedger earn : earnLedgers) {
            if (!CommissionLedgerType.EARN.name().equals(earn.getEntryType())) {
                continue;
            }
            if (CommissionLedgerStatus.AVAILABLE.name().equals(earn.getStatus())) {
                int affected = ledgerMapper.casStatus(earn.getId(), CommissionLedgerStatus.AVAILABLE.name(),
                        CommissionLedgerStatus.LOCKED_CLAWBACK.name(), now);
                if (affected != 1) {
                    throw new BizException(CommonErrorCode.CONFLICT, "佣金流水状态并发变更");
                }
            }
        }
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void onReturnRejectedOrCancelled(OrderReturnRejectedOrCancelledEvent event) {
        if (event == null || event.orderId() == null || event.returnId() == null) {
            return;
        }
        Integer otherInFlight = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM biz_return_order
                 WHERE order_id = ? AND id <> ? AND deleted = 0
                   AND status IN ('PENDING', 'APPROVED', 'GOODS_RECEIVED')
                """, Integer.class, event.orderId(), event.returnId());
        if (otherInFlight != null && otherInFlight > 0) {
            return;
        }
        LocalDateTime now = event.occurredAt() == null ? LocalDateTime.now() : event.occurredAt();
        List<DistCommissionLedger> earnLedgers = ledgerMapper.selectEarnByOrderForUpdate(event.orderId());
        for (DistCommissionLedger earn : earnLedgers) {
            if (!CommissionLedgerType.EARN.name().equals(earn.getEntryType())) {
                continue;
            }
            if (!CommissionLedgerStatus.LOCKED_CLAWBACK.name().equals(earn.getStatus())) {
                continue;
            }
            // 已有部分冲销（无其他在途退货时）剩余净额恢复 AVAILABLE；仅当既有冲销已覆盖全部佣金时保持终态
            java.math.BigDecimal clawed = ledgerMapper.sumReversalByLedgerId(earn.getId());
            java.math.BigDecimal net = earn.getCommissionAmount().setScale(2, java.math.RoundingMode.HALF_UP)
                    .subtract(clawed == null ? java.math.BigDecimal.ZERO.setScale(2, java.math.RoundingMode.HALF_UP)
                            : clawed.setScale(2, java.math.RoundingMode.HALF_UP));
            if (net.compareTo(java.math.BigDecimal.ZERO) <= 0) {
                continue;
            }
            int affected = ledgerMapper.casStatus(earn.getId(), CommissionLedgerStatus.LOCKED_CLAWBACK.name(),
                    CommissionLedgerStatus.AVAILABLE.name(), now);
            if (affected != 1) {
                throw new BizException(CommonErrorCode.CONFLICT, "佣金流水状态并发变更");
            }
        }
    }
}
