package com.beverage.platform.dist.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.CommissionLedgerStatus;
import com.beverage.platform.common.enums.CommissionLedgerType;
import com.beverage.platform.common.enums.CommissionRuleType;
import com.beverage.platform.common.enums.OrderItemType;
import com.beverage.platform.common.enums.SettlementType;
import com.beverage.platform.common.enums.UserStatus;
import com.beverage.platform.common.spi.OrderShippedCommissionEvent;
import com.beverage.platform.common.spi.OrderShippedCommissionHook;
import com.beverage.platform.common.spi.OrderShippedCommissionItem;
import com.beverage.platform.dist.entity.DistCommissionLedger;
import com.beverage.platform.dist.entity.DistCommissionRule;
import com.beverage.platform.dist.entity.DistRelation;
import com.beverage.platform.dist.mapper.DistCommissionLedgerMapper;
import com.beverage.platform.dist.mapper.DistCommissionRuleMapper;
import com.beverage.platform.dist.mapper.DistRelationMapper;
import com.beverage.platform.dist.support.DistConfigReader;
import com.beverage.platform.dist.support.DistConstants;

import tools.jackson.databind.json.JsonMapper;

/**
 * 出库计提实现（OrderShippedCommissionHook）：
 * 仅沿 buyer 关系节点 parent_id 向上取 1 级（直推）与 2 级（间推），硬上限 2 级；
 * 自购（受益人为下单人或门店 OWNER）静默跳过不阻断；三种模式（按箱/按单/净额百分比不含运费，赠品不计）；
 * 落只增账本 EARN 并快照规则与 clawback_policy。
 */
@Service
public class CommissionAccrualService implements OrderShippedCommissionHook {

    private static final Logger log = LoggerFactory.getLogger(CommissionAccrualService.class);

    private final DistConfigReader configReader;
    private final DistRelationMapper relationMapper;
    private final DistCommissionRuleMapper ruleMapper;
    private final DistCommissionLedgerMapper ledgerMapper;
    private final JsonMapper jsonMapper;
    private final JdbcTemplate jdbcTemplate;

    public CommissionAccrualService(DistConfigReader configReader, DistRelationMapper relationMapper,
                                    DistCommissionRuleMapper ruleMapper, DistCommissionLedgerMapper ledgerMapper,
                                    JsonMapper jsonMapper, JdbcTemplate jdbcTemplate) {
        this.configReader = configReader;
        this.relationMapper = relationMapper;
        this.ruleMapper = ruleMapper;
        this.ledgerMapper = ledgerMapper;
        this.jsonMapper = jsonMapper;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional
    public void onOrderShipped(OrderShippedCommissionEvent event) {
        if (event == null || event.orderId() == null || event.buyerUserId() == null) {
            return;
        }
        int maxLevel = configReader.maxCommissionLevel();
        DistRelation currentNode = relationMapper.selectByUserId(event.buyerUserId());
        if (currentNode == null) {
            return;
        }
        LocalDateTime effectiveAt = event.shippedAt() == null ? LocalDateTime.now() : event.shippedAt();
        LocalDateTime afterSaleExpireAt = event.afterSaleExpireAt() != null
                ? event.afterSaleExpireAt() : effectiveAt.plusDays(15);
        String initialStatus = SettlementType.CREDIT.name().equals(event.settlementType())
                ? CommissionLedgerStatus.WAIT_REPAYMENT.name()
                : CommissionLedgerStatus.WAIT_AFTER_SALE.name();
        for (int level = 1; level <= maxLevel; level++) {
            if (currentNode.getParentId() == null) {
                break;
            }
            DistRelation parent = relationMapper.selectByRelationId(currentNode.getParentId());
            if (parent == null) {
                break;
            }
            try {
                accrueForBeneficiary(event, parent, level, effectiveAt, afterSaleExpireAt, initialStatus);
            } finally {
                currentNode = parent;
            }
        }
    }

    private void accrueForBeneficiary(OrderShippedCommissionEvent event, DistRelation beneficiaryNode, int level,
                                      LocalDateTime effectiveAt, LocalDateTime afterSaleExpireAt,
                                      String initialStatus) {
        Long beneficiaryUserId = beneficiaryNode.getUserId();
        if (!DistConstants.NODE_STATUS_ACTIVE.equals(beneficiaryNode.getStatus())) {
            log.info("commission skipped: beneficiary relation disabled orderId={} level={} beneficiaryUserId={}",
                    event.orderId(), level, beneficiaryUserId);
            return;
        }
        String beneficiaryUserStatus = jdbcTemplate.query(
                "SELECT status FROM sys_user WHERE id = ?",
                rs -> rs.next() ? rs.getString(1) : null, beneficiaryUserId);
        if (UserStatus.DELETED.name().equals(beneficiaryUserStatus)
                || UserStatus.DISABLED.name().equals(beneficiaryUserStatus)) {
            log.info("commission skipped: beneficiary user {} orderId={} level={} beneficiaryUserId={}",
                    beneficiaryUserStatus, event.orderId(), level, beneficiaryUserId);
            return;
        }
        if (Objects.equals(beneficiaryUserId, event.buyerUserId())
                || Objects.equals(beneficiaryUserId, event.storeOwnerUserId())) {
            log.info("self-purchase commission skipped orderId={} level={} beneficiaryUserId={}",
                    event.orderId(), level, beneficiaryUserId);
            return;
        }
        List<DistCommissionRule> rules = ruleMapper.selectList(new LambdaQueryWrapper<DistCommissionRule>()
                .eq(DistCommissionRule::getLevel, level)
                .eq(DistCommissionRule::getStatus, DistConstants.RULE_STATUS_ENABLED)
                .and(w -> w.isNull(DistCommissionRule::getEffectiveStart)
                        .or().le(DistCommissionRule::getEffectiveStart, effectiveAt))
                .and(w -> w.isNull(DistCommissionRule::getEffectiveEnd)
                        .or().ge(DistCommissionRule::getEffectiveEnd, effectiveAt))
                .orderByDesc(DistCommissionRule::getPriority)
                .orderByAsc(DistCommissionRule::getId));
        if (rules.isEmpty()) {
            return;
        }
        Map<Long, RuleAccumulator> accumulators = new LinkedHashMap<>();
        if (event.items() != null) {
            for (OrderShippedCommissionItem item : event.items()) {
                if (item == null || !OrderItemType.NORMAL.name().equals(item.itemType())
                        || item.skuId() == null || item.qty() == null || item.qty() <= 0) {
                    continue;
                }
                DistCommissionRule chosen = chooseRule(rules, item.skuId());
                if (chosen == null) {
                    continue;
                }
                RuleAccumulator acc = accumulators.computeIfAbsent(chosen.getId(), k -> new RuleAccumulator(chosen));
                acc.boxes += item.qty();
                acc.netAmount = acc.netAmount.add(scale(item.lineAmount()));
            }
        }
        if (accumulators.isEmpty()) {
            return;
        }
        BigDecimal totalCommission = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalBase = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        List<Map<String, Object>> components = new ArrayList<>();
        DistCommissionRule primary = null;
        for (RuleAccumulator acc : accumulators.values()) {
            if (primary == null) {
                primary = acc.rule;
            }
            BigDecimal base;
            BigDecimal commission;
            CommissionRuleType type = CommissionRuleType.valueOf(acc.rule.getRuleType());
            if (type == CommissionRuleType.FIXED_PER_BOX) {
                base = BigDecimal.valueOf(acc.boxes).setScale(2, RoundingMode.HALF_UP);
                commission = scale(acc.rule.getAmount()).multiply(BigDecimal.valueOf(acc.boxes))
                        .setScale(2, RoundingMode.HALF_UP);
            } else if (type == CommissionRuleType.FIXED_PER_ORDER) {
                base = BigDecimal.ONE.setScale(2, RoundingMode.HALF_UP);
                commission = scale(acc.rule.getAmount());
            } else {
                base = acc.netAmount.setScale(2, RoundingMode.HALF_UP);
                commission = acc.netAmount.multiply(acc.rule.getRate() == null ? BigDecimal.ZERO : acc.rule.getRate())
                        .setScale(2, RoundingMode.HALF_UP);
            }
            totalBase = totalBase.add(base);
            totalCommission = totalCommission.add(commission);
            Map<String, Object> comp = new LinkedHashMap<>();
            comp.put("ruleId", acc.rule.getId());
            comp.put("ruleType", acc.rule.getRuleType());
            comp.put("scope", acc.rule.getScope());
            comp.put("skuId", acc.rule.getSkuId());
            comp.put("amount", acc.rule.getAmount());
            comp.put("rate", acc.rule.getRate());
            comp.put("baseAmount", base);
            comp.put("commissionAmount", commission);
            components.add(comp);
        }
        totalBase = totalBase.setScale(2, RoundingMode.HALF_UP);
        totalCommission = totalCommission.setScale(2, RoundingMode.HALF_UP);
        if (primary == null || totalCommission.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        String idempotentKey = "commission:earn:" + event.orderId() + ":" + level + ":" + beneficiaryUserId;
        if (ledgerMapper.selectByIdempotentKey(idempotentKey) != null) {
            return;
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("ruleId", primary.getId());
        snapshot.put("name", primary.getName());
        snapshot.put("scope", primary.getScope());
        snapshot.put("skuId", primary.getSkuId());
        snapshot.put("level", primary.getLevel());
        snapshot.put("ruleType", primary.getRuleType());
        snapshot.put("amount", primary.getAmount());
        snapshot.put("rate", primary.getRate());
        snapshot.put("clawbackPolicy", primary.getClawbackPolicy());
        snapshot.put("priority", primary.getPriority());
        snapshot.put("components", components);
        // 实际计佣商品基数与出库前已完结未出库退货净额：供退货按比例追回时分母/分子对齐，防额超额扣回
        snapshot.put("commissionBaseGoodsAmount", scale(event.goodsAmount()));
        snapshot.put("preShipReturnedMain", scale(event.preShipReturnedMain()));
        String clawbackPolicy = primary.getClawbackPolicy() != null && !primary.getClawbackPolicy().isBlank()
                ? primary.getClawbackPolicy() : configReader.clawbackPolicy().name();
        DistCommissionLedger ledger = new DistCommissionLedger();
        ledger.setId(IdWorker.getId());
        ledger.setUserId(beneficiaryUserId);
        ledger.setOrderId(event.orderId());
        ledger.setOrderNo(event.orderNo());
        ledger.setStoreId(event.storeId());
        ledger.setBuyerUserId(event.buyerUserId());
        ledger.setLevel(level);
        ledger.setEntryType(CommissionLedgerType.EARN.name());
        ledger.setRuleId(primary.getId());
        ledger.setRuleType(primary.getRuleType());
        ledger.setRuleSnapshot(jsonMapper.writeValueAsString(snapshot));
        ledger.setBaseAmount(totalBase);
        ledger.setCommissionAmount(totalCommission);
        ledger.setClawbackPolicy(clawbackPolicy);
        ledger.setStatus(initialStatus);
        ledger.setAfterSaleExpireAt(afterSaleExpireAt);
        ledger.setRemark("出库推广奖励/业务提成");
        ledger.setIdempotentKey(idempotentKey);
        try {
            ledgerMapper.insert(ledger);
        } catch (DuplicateKeyException ignored) {
            // 幂等键冲突：同一订单同一层级同一受益人仅计提一次
        }
    }

    private static DistCommissionRule chooseRule(List<DistCommissionRule> rules, Long skuId) {
        for (DistCommissionRule rule : rules) {
            if (DistConstants.SCOPE_SKU.equals(rule.getScope()) && skuId.equals(rule.getSkuId())) {
                return rule;
            }
        }
        for (DistCommissionRule rule : rules) {
            if (DistConstants.SCOPE_GLOBAL.equals(rule.getScope()) && rule.getSkuId() == null) {
                return rule;
            }
        }
        return null;
    }

    private static BigDecimal scale(BigDecimal value) {
        return value == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : value.setScale(2, RoundingMode.HALF_UP);
    }

    private static final class RuleAccumulator {
        private final DistCommissionRule rule;
        private int boxes;
        private BigDecimal netAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        private RuleAccumulator(DistCommissionRule rule) {
            this.rule = rule;
        }
    }
}
