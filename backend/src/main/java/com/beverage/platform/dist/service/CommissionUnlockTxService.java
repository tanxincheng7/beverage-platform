package com.beverage.platform.dist.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.beverage.platform.common.enums.CommissionLedgerStatus;
import com.beverage.platform.common.enums.CommissionLedgerType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.dist.entity.DistCommissionLedger;
import com.beverage.platform.dist.mapper.DistCommissionLedgerMapper;

/**
 * 单笔佣金解锁短事务（供信用账单结清 hook 与定时任务共用）：
 * 售后期满（order.after_sale_expire_at < NOW()）且无在途退货（PENDING/APPROVED/GOODS_RECEIVED）才解锁；
 * 仅把剩余净额（EARN 金额 - 已累计负数 REVERSAL）计入账户 available_balance。
 */
@Service
public class CommissionUnlockTxService {

    private final DistCommissionLedgerMapper ledgerMapper;
    private final CommissionAccountService accountService;
    private final JdbcTemplate jdbcTemplate;

    public CommissionUnlockTxService(DistCommissionLedgerMapper ledgerMapper,
                                     CommissionAccountService accountService, JdbcTemplate jdbcTemplate) {
        this.ledgerMapper = ledgerMapper;
        this.accountService = accountService;
        this.jdbcTemplate = jdbcTemplate;
    }

    public boolean isOrderReadyForUnlock(Long orderId) {
        if (orderId == null) {
            return false;
        }
        Integer expired = jdbcTemplate.queryForObject(
                "SELECT CASE WHEN after_sale_expire_at IS NOT NULL AND after_sale_expire_at < NOW() "
                        + "THEN 1 ELSE 0 END FROM biz_order WHERE id = ?", Integer.class, orderId);
        if (expired == null || expired != 1) {
            return false;
        }
        Integer inFlight = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_return_order WHERE order_id = ? AND deleted = 0 "
                        + "AND status IN ('PENDING', 'APPROVED', 'GOODS_RECEIVED')", Integer.class, orderId);
        return inFlight == null || inFlight == 0;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean unlockLedger(Long ledgerId, String expectedStatus) {
        DistCommissionLedger ledger = ledgerId == null ? null : ledgerMapper.selectByIdForUpdate(ledgerId);
        if (ledger == null || !CommissionLedgerType.EARN.name().equals(ledger.getEntryType())
                || !expectedStatus.equals(ledger.getStatus())) {
            return false;
        }
        if (!isOrderReadyForUnlock(ledger.getOrderId())) {
            return false;
        }
        BigDecimal reversal = ledgerMapper.sumReversalByLedgerId(ledger.getId());
        BigDecimal remaining = scale(ledger.getCommissionAmount()).subtract(scale(reversal));
        if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
            int invalidated = ledgerMapper.casStatus(ledger.getId(), expectedStatus,
                    CommissionLedgerStatus.INVALID.name(), LocalDateTime.now());
            if (invalidated != 1) {
                throw new BizException(CommonErrorCode.CONFLICT, "佣金流水状态并发变更");
            }
            return false;
        }
        int affected = ledgerMapper.casStatus(ledger.getId(), expectedStatus,
                CommissionLedgerStatus.AVAILABLE.name(), LocalDateTime.now());
        if (affected != 1) {
            return false;
        }
        accountService.creditAvailable(ledger.getUserId(), remaining);
        return true;
    }

    private static BigDecimal scale(BigDecimal value) {
        return value == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : value.setScale(2, RoundingMode.HALF_UP);
    }
}
