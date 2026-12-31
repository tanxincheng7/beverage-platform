package com.beverage.platform.dist.service;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.CommissionClawbackPolicy;
import com.beverage.platform.common.enums.CommissionRuleType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.dist.dto.CommissionRuleRequest;
import com.beverage.platform.dist.dto.CommissionRuleVo;
import com.beverage.platform.dist.entity.DistCommissionRule;
import com.beverage.platform.dist.error.DistErrorCode;
import com.beverage.platform.dist.mapper.DistCommissionRuleMapper;
import com.beverage.platform.dist.support.DistConfigReader;
import com.beverage.platform.dist.support.DistConstants;

@Service
public class CommissionRuleService {

    private final DistCommissionRuleMapper ruleMapper;
    private final DistConfigReader configReader;

    public CommissionRuleService(DistCommissionRuleMapper ruleMapper, DistConfigReader configReader) {
        this.ruleMapper = ruleMapper;
        this.configReader = configReader;
    }

    @Transactional
    public CommissionRuleVo create(CommissionRuleRequest request, Long operatorId) {
        configReader.maxCommissionLevel();
        DistCommissionRule rule = new DistCommissionRule();
        rule.setId(IdWorker.getId());
        applyRule(rule, request);
        rule.setCreateBy(operatorId);
        rule.setUpdateBy(operatorId);
        rule.setDeleted(0);
        ruleMapper.insert(rule);
        return CommissionRuleVo.from(ruleMapper.selectById(rule.getId()));
    }

    @Transactional
    public CommissionRuleVo update(Long id, CommissionRuleRequest request, Long operatorId) {
        configReader.maxCommissionLevel();
        DistCommissionRule rule = id == null ? null : ruleMapper.selectById(id);
        if (rule == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "佣金规则不存在");
        }
        applyRule(rule, request);
        rule.setUpdateBy(operatorId);
        // 显式 SET 全部可编辑字段（含 null），确保切换规则类型/作用域/策略时旧值被清空
        LambdaUpdateWrapper<DistCommissionRule> wrapper = new LambdaUpdateWrapper<DistCommissionRule>()
                .eq(DistCommissionRule::getId, id)
                .set(DistCommissionRule::getName, rule.getName())
                .set(DistCommissionRule::getScope, rule.getScope())
                .set(DistCommissionRule::getSkuId, rule.getSkuId())
                .set(DistCommissionRule::getLevel, rule.getLevel())
                .set(DistCommissionRule::getRuleType, rule.getRuleType())
                .set(DistCommissionRule::getAmount, rule.getAmount())
                .set(DistCommissionRule::getRate, rule.getRate())
                .set(DistCommissionRule::getClawbackPolicy, rule.getClawbackPolicy())
                .set(DistCommissionRule::getEffectiveStart, rule.getEffectiveStart())
                .set(DistCommissionRule::getEffectiveEnd, rule.getEffectiveEnd())
                .set(DistCommissionRule::getPriority, rule.getPriority())
                .set(DistCommissionRule::getStatus, rule.getStatus())
                .set(DistCommissionRule::getRemark, rule.getRemark())
                .set(DistCommissionRule::getUpdateBy, operatorId);
        ruleMapper.update(null, wrapper);
        return CommissionRuleVo.from(ruleMapper.selectById(id));
    }

    @Transactional
    public boolean delete(Long id) {
        DistCommissionRule rule = id == null ? null : ruleMapper.selectById(id);
        if (rule == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "佣金规则不存在");
        }
        return ruleMapper.deleteById(id) == 1;
    }

    public List<CommissionRuleVo> list(Integer level, Long skuId, String status) {
        LambdaQueryWrapper<DistCommissionRule> wrapper = new LambdaQueryWrapper<DistCommissionRule>()
                .orderByAsc(DistCommissionRule::getLevel)
                .orderByDesc(DistCommissionRule::getPriority)
                .orderByAsc(DistCommissionRule::getId);
        if (level != null) {
            wrapper.eq(DistCommissionRule::getLevel, level);
        }
        if (skuId != null) {
            wrapper.eq(DistCommissionRule::getSkuId, skuId);
        }
        if (status != null && !status.isBlank()) {
            wrapper.eq(DistCommissionRule::getStatus, status.trim());
        }
        return ruleMapper.selectList(wrapper).stream().map(CommissionRuleVo::from).toList();
    }

    private void applyRule(DistCommissionRule rule, CommissionRuleRequest request) {
        if (request == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "规则参数不能为空");
        }
        if (request.level() == null || request.level() < 1) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "level 必须为 1 或 2");
        }
        if (request.level() > DistConfigReader.HARD_MAX_COMMISSION_LEVEL) {
            throw new BizException(DistErrorCode.LEVEL_EXCEEDS_HARD_CAP);
        }
        String scope = request.scope().trim();
        if (!DistConstants.SCOPE_GLOBAL.equals(scope) && !DistConstants.SCOPE_SKU.equals(scope)) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "scope 仅支持 GLOBAL/SKU");
        }
        if (DistConstants.SCOPE_GLOBAL.equals(scope) && request.skuId() != null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "GLOBAL 规则不得指定 skuId");
        }
        if (DistConstants.SCOPE_SKU.equals(scope) && request.skuId() == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "SKU 规则必须指定 skuId");
        }
        CommissionRuleType ruleType;
        try {
            ruleType = CommissionRuleType.valueOf(request.ruleType().trim());
        } catch (RuntimeException e) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "ruleType 不合法");
        }
        BigDecimal amount = null;
        BigDecimal rate = null;
        if (ruleType == CommissionRuleType.PERCENT_OF_NET_AMOUNT) {
            if (request.rate() == null || request.rate().compareTo(BigDecimal.ZERO) <= 0
                    || request.rate().compareTo(BigDecimal.ONE) > 0) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "rate 必须满足 0 < rate <= 1（如 0.0500 表示 5%）");
            }
            rate = request.rate();
        } else {
            if (request.amount() == null || request.amount().compareTo(BigDecimal.ZERO) < 0) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "amount 必须 >= 0");
            }
            amount = request.amount().setScale(2, java.math.RoundingMode.HALF_UP);
        }
        String policy = null;
        if (request.clawbackPolicy() != null && !request.clawbackPolicy().isBlank()) {
            try {
                policy = CommissionClawbackPolicy.valueOf(request.clawbackPolicy().trim()).name();
            } catch (RuntimeException e) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "clawbackPolicy 仅支持 PROPORTIONAL/FULL_ORDER");
            }
        }
        String status = DistConstants.RULE_STATUS_ENABLED;
        if (request.status() != null && !request.status().isBlank()) {
            String rawStatus = request.status().trim();
            if (!DistConstants.RULE_STATUS_ENABLED.equals(rawStatus)
                    && !DistConstants.RULE_STATUS_DISABLED.equals(rawStatus)) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "status 仅支持 ENABLED/DISABLED");
            }
            status = rawStatus;
        }
        if (request.effectiveStart() != null && request.effectiveEnd() != null
                && request.effectiveStart().isAfter(request.effectiveEnd())) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "effectiveStart 不得晚于 effectiveEnd");
        }
        rule.setName(request.name().trim());
        rule.setScope(scope);
        rule.setSkuId(request.skuId());
        rule.setLevel(request.level());
        rule.setRuleType(ruleType.name());
        rule.setAmount(amount);
        rule.setRate(rate);
        rule.setClawbackPolicy(policy);
        rule.setEffectiveStart(request.effectiveStart());
        rule.setEffectiveEnd(request.effectiveEnd());
        rule.setPriority(request.priority() == null ? 0 : request.priority());
        rule.setStatus(status);
        rule.setRemark(request.remark() == null ? null : request.remark().trim());
    }
}
