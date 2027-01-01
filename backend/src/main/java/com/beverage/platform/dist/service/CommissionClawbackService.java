package com.beverage.platform.dist.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.CommissionClawbackPolicy;
import com.beverage.platform.common.enums.CommissionLedgerStatus;
import com.beverage.platform.common.enums.CommissionLedgerType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.OrderReturnCompletedEvent;
import com.beverage.platform.common.spi.OrderReturnCompletedHook;
import com.beverage.platform.dist.entity.DistCommissionLedger;
import com.beverage.platform.dist.mapper.DistCommissionLedgerMapper;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 售后退货佣金双策略追回（OrderReturnCompletedHook）：
 * 严格按原 EARN 快照 clawback_policy 计算；PROPORTIONAL 累计差分（整单全退取剩余全额零误差）/ FULL_ORDER 全额；
 * 未解锁：部分比例扣回只写负数 REVERSAL 并保留 EARN 状态，满额扣回置 INVALID；
 * 已解锁/已打款：AVAILABLE 原子锁回 LOCKED_CLAWBACK、WITHDRAWN 保持不动，统一插负数 REVERSAL 并扣减账户余额（允许为负挂账）。
 */
@Service
public class CommissionClawbackService implements OrderReturnCompletedHook {

    private final DistCommissionLedgerMapper ledgerMapper;
    private final CommissionAccountService accountService;
    private final JdbcTemplate jdbcTemplate;
    private final JsonMapper jsonMapper;

    public CommissionClawbackService(DistCommissionLedgerMapper ledgerMapper,
                                     CommissionAccountService accountService, JdbcTemplate jdbcTemplate,
                                     JsonMapper jsonMapper) {
        this.ledgerMapper = ledgerMapper;
        this.accountService = accountService;
        this.jdbcTemplate = jdbcTemplate;
        this.jsonMapper = jsonMapper;
    }

    @Override
    @Transactional
    public void onReturnCompleted(OrderReturnCompletedEvent event) {
        if (event == null || event.orderId() == null || event.returnId() == null) {
            return;
        }
        BigDecimal returnMain = scale(event.returnMainAmount());
        BigDecimal otherCompleted = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(goods_refund_amount), 0) FROM biz_return_order "
                        + "WHERE order_id = ? AND status = 'COMPLETED' AND deleted = 0 AND id <> ?",
                BigDecimal.class, event.orderId(), event.returnId());
        BigDecimal cumulativeReturnMain = scale(otherCompleted).add(returnMain);
        BigDecimal orderMainPaid = scale(event.orderMainPaidAmount());
        List<DistCommissionLedger> earnLedgers = ledgerMapper.selectEarnByOrderForUpdate(event.orderId());
        for (DistCommissionLedger earn : earnLedgers) {
            if (!CommissionLedgerType.EARN.name().equals(earn.getEntryType())) {
                continue;
            }
            String status = earn.getStatus();
            if (CommissionLedgerStatus.INVALID.name().equals(status)
                    || CommissionLedgerStatus.REVERSAL.name().equals(status)
                    || CommissionLedgerStatus.PAID.name().equals(status)) {
                continue;
            }
            String idempotentKey = "commission:reversal:" + event.returnId() + ":" + earn.getId();
            if (ledgerMapper.selectByIdempotentKey(idempotentKey) != null) {
                continue;
            }
            BigDecimal alreadyClawed = scale(ledgerMapper.sumReversalByLedgerId(earn.getId()));
            BigDecimal remaining = scale(earn.getCommissionAmount()).subtract(alreadyClawed);
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            CommissionClawbackPolicy policy;
            try {
                policy = earn.getClawbackPolicy() == null ? CommissionClawbackPolicy.PROPORTIONAL
                        : CommissionClawbackPolicy.valueOf(earn.getClawbackPolicy());
            } catch (RuntimeException e) {
                policy = CommissionClawbackPolicy.PROPORTIONAL;
            }
            // 新流水按实际计佣基数追回：分母=commissionBaseGoodsAmount（实际出库主品净额），
            // 分子=累计完结退货净额 - 出库前已完结未出库退货净额；旧流水缺快照字段时回退原订单口径
            CommissionBaseSnapshot baseSnapshot = readCommissionBase(earn.getRuleSnapshot());
            BigDecimal clawBase = orderMainPaid;
            BigDecimal clawReturnMain = cumulativeReturnMain;
            if (baseSnapshot != null) {
                clawBase = baseSnapshot.baseGoodsAmount();
                clawReturnMain = scale(cumulativeReturnMain.subtract(baseSnapshot.preShipReturnedMain()));
                if (clawReturnMain.compareTo(BigDecimal.ZERO) < 0) {
                    clawReturnMain = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
                }
            }
            BigDecimal claw;
            if (policy == CommissionClawbackPolicy.FULL_ORDER) {
                claw = remaining;
            } else if (event.fullOrderReturn()) {
                claw = remaining;
            } else if (clawBase.compareTo(BigDecimal.ZERO) <= 0) {
                claw = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            } else if (baseSnapshot != null && clawReturnMain.compareTo(clawBase) >= 0) {
                // 实际计佣基数已全部退完：直接扣回剩余全部，封顶防超扣/防 1 分舍入漂移
                claw = remaining;
            } else {
                BigDecimal target = scale(earn.getCommissionAmount()).multiply(clawReturnMain)
                        .divide(clawBase, 2, RoundingMode.HALF_UP);
                if (target.compareTo(scale(earn.getCommissionAmount())) > 0) {
                    target = scale(earn.getCommissionAmount());
                }
                claw = target.subtract(alreadyClawed);
                if (claw.compareTo(BigDecimal.ZERO) < 0) {
                    claw = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
                }
                if (claw.compareTo(remaining) > 0) {
                    claw = remaining;
                }
            }
            claw = scale(claw);
            if (claw.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            DistCommissionLedger reversal = new DistCommissionLedger();
            reversal.setId(IdWorker.getId());
            reversal.setUserId(earn.getUserId());
            reversal.setOrderId(earn.getOrderId());
            reversal.setOrderNo(earn.getOrderNo());
            reversal.setStoreId(earn.getStoreId());
            reversal.setBuyerUserId(earn.getBuyerUserId());
            reversal.setLevel(earn.getLevel());
            reversal.setEntryType(CommissionLedgerType.REVERSAL.name());
            reversal.setRuleId(earn.getRuleId());
            reversal.setRuleType(earn.getRuleType());
            reversal.setBaseAmount(returnMain);
            reversal.setCommissionAmount(claw.negate());
            reversal.setClawbackPolicy(policy.name());
            reversal.setStatus(CommissionLedgerStatus.REVERSAL.name());
            reversal.setAfterSaleExpireAt(earn.getAfterSaleExpireAt());
            reversal.setRelatedLedgerId(earn.getId());
            reversal.setReturnId(event.returnId());
            reversal.setRemark("售后退货冲销");
            reversal.setIdempotentKey(idempotentKey);
            try {
                ledgerMapper.insert(reversal);
            } catch (DuplicateKeyException e) {
                continue;
            }
            LocalDateTime now = event.completedAt() == null ? LocalDateTime.now() : event.completedAt();
            if (CommissionLedgerStatus.WAIT_REPAYMENT.name().equals(status)
                    || CommissionLedgerStatus.WAIT_AFTER_SALE.name().equals(status)) {
                BigDecimal newRemaining = remaining.subtract(claw);
                if (newRemaining.compareTo(BigDecimal.ZERO) <= 0) {
                    int affected = ledgerMapper.casStatus(earn.getId(), status,
                            CommissionLedgerStatus.INVALID.name(), now);
                    if (affected != 1) {
                        throw new BizException(CommonErrorCode.CONFLICT, "佣金流水状态并发变更");
                    }
                }
                // 部分比例扣回：保持 WAIT_* 原状态，解锁时仅按剩余净额入账
                continue;
            }
            if (CommissionLedgerStatus.AVAILABLE.name().equals(status)) {
                int affected = ledgerMapper.casStatus(earn.getId(), CommissionLedgerStatus.AVAILABLE.name(),
                        CommissionLedgerStatus.LOCKED_CLAWBACK.name(), now);
                if (affected != 1) {
                    throw new BizException(CommonErrorCode.CONFLICT, "佣金流水状态并发变更");
                }
            } else if (!CommissionLedgerStatus.LOCKED_CLAWBACK.name().equals(status)
                    && !CommissionLedgerStatus.WITHDRAWN.name().equals(status)) {
                throw new BizException(CommonErrorCode.CONFLICT, "佣金流水状态不允许追回: " + status);
            }
            // AVAILABLE / LOCKED_CLAWBACK / WITHDRAWN（状态保持不覆盖）：原子扣减账户余额，允许负余额挂账
            accountService.debitAvailable(earn.getUserId(), claw);
        }
        convergeLockedClawback(event);
    }

    /**
     * 终态收敛：本退货已完结且订单无其他在途退货时，对仍处 LOCKED_CLAWBACK 的 EARN 收敛：
     * 冲销后仍有剩余净额（含本次冲销为 0.00 未生成 REVERSAL 的情形）-> 恢复 AVAILABLE 可继续提现；
     * 已全额冲销（净额 <= 0）-> 保持 LOCKED_CLAWBACK 终态不变（不落 INVALID），打款风控不再将其计为未完结。
     * 避免 0 元退款 / 比例冲销舍入为 0.00 时 LOCKED_CLAWBACK 永久滞留，导致该用户后续提现恒被 409 DIST_409_005 拦截。
     */
    private void convergeLockedClawback(OrderReturnCompletedEvent event) {
        Integer otherInFlight = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM biz_return_order
                 WHERE order_id = ? AND id <> ? AND deleted = 0
                   AND status IN ('PENDING', 'APPROVED', 'GOODS_RECEIVED')
                """, Integer.class, event.orderId(), event.returnId());
        if (otherInFlight != null && otherInFlight > 0) {
            return;
        }
        LocalDateTime now = event.completedAt() == null ? LocalDateTime.now() : event.completedAt();
        for (DistCommissionLedger earn : ledgerMapper.selectEarnByOrderForUpdate(event.orderId())) {
            if (!CommissionLedgerType.EARN.name().equals(earn.getEntryType())
                    || !CommissionLedgerStatus.LOCKED_CLAWBACK.name().equals(earn.getStatus())) {
                continue;
            }
            BigDecimal clawed = scale(ledgerMapper.sumReversalByLedgerId(earn.getId()));
            BigDecimal net = scale(earn.getCommissionAmount()).subtract(clawed);
            if (net.compareTo(BigDecimal.ZERO) > 0) {
                int affected = ledgerMapper.casStatus(earn.getId(), CommissionLedgerStatus.LOCKED_CLAWBACK.name(),
                        CommissionLedgerStatus.AVAILABLE.name(), now);
                if (affected != 1) {
                    throw new BizException(CommonErrorCode.CONFLICT, "佣金流水状态并发变更");
                }
            }
            // net <= 0（全额冲销）：保持 LOCKED_CLAWBACK 终态不再参与任何提现/锁回；打款风控按“无在途退货”放行其他佣金
        }
    }

    private record CommissionBaseSnapshot(BigDecimal baseGoodsAmount, BigDecimal preShipReturnedMain) {
    }

    private CommissionBaseSnapshot readCommissionBase(String ruleSnapshot) {
        if (ruleSnapshot == null || ruleSnapshot.isBlank()) {
            return null;
        }
        try {
            JsonNode root = jsonMapper.readTree(ruleSnapshot);
            if (root == null || !root.isObject()) {
                return null;
            }
            BigDecimal base = decimalNode(root.get("commissionBaseGoodsAmount"));
            if (base == null) {
                return null;
            }
            return new CommissionBaseSnapshot(scale(base), scale(decimalNode(root.get("preShipReturnedMain"))));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static BigDecimal decimalNode(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isNumber()) {
            return node.decimalValue();
        }
        String text = node.asText();
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(text.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static BigDecimal scale(BigDecimal value) {
        return value == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : value.setScale(2, RoundingMode.HALF_UP);
    }
}
