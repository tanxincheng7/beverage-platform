package com.beverage.platform.warehouse.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.FreightChargeType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.warehouse.dto.FreightTemplateSaveRequest;
import com.beverage.platform.warehouse.dto.FreightTemplateVo;
import com.beverage.platform.warehouse.dto.RegionRule;
import com.beverage.platform.warehouse.entity.FreightTemplate;
import com.beverage.platform.warehouse.error.WarehouseErrorCode;
import com.beverage.platform.warehouse.mapper.FreightTemplateMapper;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 运费模板后台 CRUD（写操作限 SUPER_ADMIN/ADMIN）。
 * 更新使用显式 LambdaUpdateWrapper.set：可空字段（free_threshold / region_rules）允许被清空为 NULL，避免 NOT_NULL 策略残留旧值。
 */
@Service
public class FreightTemplateService {

    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private final FreightTemplateMapper templateMapper;
    private final JsonMapper jsonMapper;

    public FreightTemplateService(FreightTemplateMapper templateMapper, JsonMapper jsonMapper) {
        this.templateMapper = templateMapper;
        this.jsonMapper = jsonMapper;
    }

    private record TemplateFields(String name, String chargeType, BigDecimal baseFee, BigDecimal freeThreshold,
                                  String regionRulesJson, int status) {
    }

    public List<FreightTemplateVo> list() {
        return templateMapper.selectList(new LambdaQueryWrapper<FreightTemplate>().orderByAsc(FreightTemplate::getId))
                .stream().map(this::toVo).toList();
    }

    @Transactional
    public FreightTemplateVo create(FreightTemplateSaveRequest req, Long operatorId) {
        TemplateFields fields = validateAndNormalize(req);
        FreightTemplate template = new FreightTemplate();
        template.setId(IdWorker.getId());
        template.setName(fields.name());
        template.setChargeType(fields.chargeType());
        template.setBaseFee(fields.baseFee());
        template.setFreeThreshold(fields.freeThreshold());
        template.setRegionRules(fields.regionRulesJson());
        template.setStatus(fields.status());
        template.setCreateBy(operatorId);
        template.setUpdateBy(operatorId);
        templateMapper.insert(template);
        return toVo(templateMapper.selectById(template.getId()));
    }

    @Transactional
    public FreightTemplateVo update(Long id, FreightTemplateSaveRequest req, Long operatorId) {
        FreightTemplate existing = id == null ? null : templateMapper.selectById(id);
        if (existing == null) {
            throw new BizException(WarehouseErrorCode.FREIGHT_TEMPLATE_NOT_FOUND);
        }
        TemplateFields fields = validateAndNormalize(req);
        int affected = templateMapper.update(null, new LambdaUpdateWrapper<FreightTemplate>()
                .eq(FreightTemplate::getId, id)
                .set(FreightTemplate::getName, fields.name())
                .set(FreightTemplate::getChargeType, fields.chargeType())
                .set(FreightTemplate::getBaseFee, fields.baseFee())
                .set(FreightTemplate::getFreeThreshold, fields.freeThreshold())
                .set(FreightTemplate::getRegionRules, fields.regionRulesJson())
                .set(FreightTemplate::getStatus, fields.status())
                .set(FreightTemplate::getUpdateBy, operatorId));
        if (affected != 1) {
            throw new BizException(WarehouseErrorCode.FREIGHT_TEMPLATE_NOT_FOUND);
        }
        return toVo(templateMapper.selectById(id));
    }

    @Transactional
    public int batchDelete(List<Long> ids) {
        List<Long> distinct = ids == null ? List.of() : ids.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            throw new BizException(WarehouseErrorCode.INVALID_PARAM, "ids 不能为空");
        }
        return templateMapper.deleteByIds(distinct);
    }

    private TemplateFields validateAndNormalize(FreightTemplateSaveRequest req) {
        FreightChargeType chargeType;
        try {
            chargeType = FreightChargeType.valueOf(req.chargeType().trim());
        } catch (RuntimeException e) {
            throw new BizException(WarehouseErrorCode.FREIGHT_TEMPLATE_INVALID, "chargeType 不合法");
        }
        BigDecimal baseFee = req.baseFee() == null ? ZERO : req.baseFee();
        if (baseFee.compareTo(BigDecimal.ZERO) < 0 || baseFee.scale() > 2) {
            throw new BizException(WarehouseErrorCode.FREIGHT_TEMPLATE_INVALID, "baseFee 不合法");
        }
        baseFee = baseFee.setScale(2, RoundingMode.HALF_UP);
        BigDecimal freeThreshold = req.freeThreshold();
        if (chargeType == FreightChargeType.BY_AMOUNT) {
            if (freeThreshold == null || freeThreshold.compareTo(BigDecimal.ZERO) <= 0 || freeThreshold.scale() > 2) {
                throw new BizException(WarehouseErrorCode.FREIGHT_TEMPLATE_INVALID, "freeThreshold 必须大于 0 且最多两位小数");
            }
            freeThreshold = freeThreshold.setScale(2, RoundingMode.HALF_UP);
        } else if (freeThreshold != null) {
            if (freeThreshold.compareTo(BigDecimal.ZERO) < 0 || freeThreshold.scale() > 2) {
                throw new BizException(WarehouseErrorCode.FREIGHT_TEMPLATE_INVALID, "freeThreshold 不合法");
            }
            freeThreshold = freeThreshold.setScale(2, RoundingMode.HALF_UP);
        }
        List<RegionRule> normalizedRules = null;
        if (req.regionRules() != null && !req.regionRules().isEmpty()) {
            normalizedRules = new ArrayList<>();
            for (RegionRule rule : req.regionRules()) {
                if (rule == null || rule.provinceCode() == null || rule.provinceCode().isBlank()
                        || rule.fee() == null || rule.fee().compareTo(BigDecimal.ZERO) < 0 || rule.fee().scale() > 2) {
                    throw new BizException(WarehouseErrorCode.FREIGHT_TEMPLATE_INVALID, "regionRules 不合法");
                }
                normalizedRules.add(new RegionRule(rule.provinceCode().trim(),
                        rule.cityCode() == null ? "" : rule.cityCode().trim(),
                        rule.fee().setScale(2, RoundingMode.HALF_UP)));
            }
        }
        Integer status = req.status() == null ? 1 : req.status();
        if (status != 0 && status != 1) {
            throw new BizException(WarehouseErrorCode.FREIGHT_TEMPLATE_INVALID, "status 仅支持 0/1");
        }
        String rulesJson = normalizedRules == null ? null : jsonMapper.writeValueAsString(normalizedRules);
        return new TemplateFields(req.name().trim(), chargeType.name(), baseFee, freeThreshold, rulesJson, status);
    }

    private FreightTemplateVo toVo(FreightTemplate t) {
        JsonNode rules = null;
        if (t.getRegionRules() != null && !t.getRegionRules().isBlank()) {
            rules = jsonMapper.readTree(t.getRegionRules());
        }
        return new FreightTemplateVo(t.getId(), t.getName(), t.getChargeType(), t.getBaseFee(), t.getFreeThreshold(),
                rules, t.getStatus(), t.getCreateTime(), t.getUpdateTime());
    }
}
