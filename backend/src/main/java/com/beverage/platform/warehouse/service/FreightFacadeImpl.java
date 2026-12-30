package com.beverage.platform.warehouse.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

import org.springframework.stereotype.Service;

import com.beverage.platform.common.enums.DeliveryType;
import com.beverage.platform.common.enums.FreightChargeType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.warehouse.entity.FreightTemplate;
import com.beverage.platform.warehouse.error.WarehouseErrorCode;
import com.beverage.platform.warehouse.facade.FreightFacade;
import com.beverage.platform.warehouse.mapper.FreightTemplateMapper;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 运费计算引擎（docs/api/warehouse.md §1.3）：
 * STORE_PICKUP 固定 0.00；否则按模板 FIXED / FREE / BY_AMOUNT（满额包邮，恰好满额也包邮）计算；
 * 支持 region_rules 省/市覆盖基础运费（市级精确优先于省级通配）；金额一律 BigDecimal HALF_UP 2 位。
 */
@Service
public class FreightFacadeImpl implements FreightFacade {

    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private final FreightTemplateMapper templateMapper;
    private final JsonMapper jsonMapper;

    public FreightFacadeImpl(FreightTemplateMapper templateMapper, JsonMapper jsonMapper) {
        this.templateMapper = templateMapper;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public BigDecimal calculateFreight(Long templateId, BigDecimal goodsNetAmount, DeliveryType deliveryType) {
        return calculateFreight(templateId, null, null, goodsNetAmount, deliveryType);
    }

    @Override
    public BigDecimal calculateFreight(Long templateId, String provinceCode, String cityCode,
                                       BigDecimal goodsNetAmount, DeliveryType deliveryType) {
        if (goodsNetAmount == null || goodsNetAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw new BizException(WarehouseErrorCode.INVALID_PARAM, "goodsNetAmount 不能为空或负数");
        }
        if (deliveryType == null) {
            throw new BizException(WarehouseErrorCode.INVALID_PARAM, "deliveryType 不能为空");
        }
        // 门店到仓自提固定 0.00（先于模板校验）
        if (deliveryType == DeliveryType.STORE_PICKUP) {
            return ZERO;
        }
        FreightTemplate template = templateId == null ? null : templateMapper.selectById(templateId);
        if (template == null) {
            throw new BizException(WarehouseErrorCode.FREIGHT_TEMPLATE_NOT_FOUND);
        }
        if (template.getStatus() == null || template.getStatus() != 1) {
            throw new BizException(WarehouseErrorCode.FREIGHT_TEMPLATE_DISABLED);
        }
        FreightChargeType chargeType;
        try {
            chargeType = FreightChargeType.valueOf(template.getChargeType().trim());
        } catch (RuntimeException e) {
            throw new BizException(WarehouseErrorCode.FREIGHT_TEMPLATE_INVALID);
        }
        BigDecimal baseFee = template.getBaseFee() == null ? ZERO : template.getBaseFee().setScale(2, RoundingMode.HALF_UP);
        BigDecimal regionFee = resolveRegionFee(template.getRegionRules(), provinceCode, cityCode);
        if (regionFee != null) {
            baseFee = regionFee;
        }
        switch (chargeType) {
            case FREE:
                return ZERO;
            case FIXED:
                return baseFee.setScale(2, RoundingMode.HALF_UP);
            case BY_AMOUNT:
                BigDecimal threshold = template.getFreeThreshold();
                if (threshold == null || threshold.compareTo(BigDecimal.ZERO) <= 0) {
                    throw new BizException(WarehouseErrorCode.FREIGHT_TEMPLATE_INVALID, "freeThreshold 未配置");
                }
                if (goodsNetAmount.compareTo(threshold) >= 0) {
                    return ZERO;
                }
                return baseFee.setScale(2, RoundingMode.HALF_UP);
            default:
                throw new BizException(WarehouseErrorCode.FREIGHT_TEMPLATE_INVALID);
        }
    }

    private BigDecimal resolveRegionFee(String rulesJson, String provinceCode, String cityCode) {
        if (rulesJson == null || rulesJson.isBlank() || provinceCode == null || provinceCode.isBlank()) {
            return null;
        }
        JsonNode root;
        try {
            root = jsonMapper.readTree(rulesJson);
        } catch (RuntimeException e) {
            return null;
        }
        if (root == null || !root.isArray()) {
            return null;
        }
        String province = provinceCode.trim();
        String city = cityCode == null ? "" : cityCode.trim();
        BigDecimal provinceFee = null;
        for (JsonNode node : root) {
            String ruleProvince = node.hasNonNull("provinceCode") ? node.get("provinceCode").asText().trim() : "";
            String ruleCity = node.hasNonNull("cityCode") ? node.get("cityCode").asText().trim() : "";
            if (!ruleProvince.equals(province)) {
                continue;
            }
            if (!node.hasNonNull("fee")) {
                continue;
            }
            BigDecimal fee;
            try {
                fee = new BigDecimal(node.get("fee").asText().trim()).setScale(2, RoundingMode.HALF_UP);
            } catch (RuntimeException e) {
                continue;
            }
            if (!ruleCity.isEmpty()) {
                if (ruleCity.equals(city)) {
                    return fee;
                }
            } else if (provinceFee == null) {
                provinceFee = fee;
            }
        }
        return provinceFee;
    }
}
