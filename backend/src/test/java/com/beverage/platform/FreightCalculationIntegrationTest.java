package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.enums.DeliveryType;
import com.beverage.platform.warehouse.facade.FreightFacade;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 6：运费模板 CRUD 与计算引擎（FIXED / FREE / BY_AMOUNT 满额边界 / STORE_PICKUP 自提固定 0.00 / 区域覆盖）。
 */
class FreightCalculationIntegrationTest extends WarehouseIntegrationTestSupport {

    @Autowired
    private FreightFacade freightFacade;

    @Test
    void freightTemplatesCrudAndCalculationRules() throws Exception {
        createUser(9671, "13900009671", "仓储管理员", null, "ADMIN");
        String adminToken = loginAndGetToken("13900009671");

        long fixedId = createTemplate(adminToken,
                "{\"name\":\"固定运费\",\"chargeType\":\"FIXED\",\"baseFee\":12.5}");
        long freeId = createTemplate(adminToken,
                "{\"name\":\"免运费\",\"chargeType\":\"FREE\",\"baseFee\":0}");
        long byAmountId = createTemplate(adminToken,
                "{\"name\":\"满百包邮\",\"chargeType\":\"BY_AMOUNT\",\"baseFee\":8.00,\"freeThreshold\":100.00}");
        long regionId = createTemplate(adminToken,
                "{\"name\":\"区域加价\",\"chargeType\":\"FIXED\",\"baseFee\":10.00,\"regionRules\":["
                        + "{\"provinceCode\":\"330000\",\"cityCode\":\"\",\"fee\":\"8.00\"},"
                        + "{\"provinceCode\":\"330000\",\"cityCode\":\"330100\",\"fee\":\"15.00\"}]}");

        // FIXED：baseFee 12.5 归一 12.50 字符串
        assertEquals(0, freightFacade.calculateFreight(fixedId, new BigDecimal("200.00"), DeliveryType.OWN_DELIVERY)
                .compareTo(new BigDecimal("12.50")));
        assertEquals(2, freightFacade.calculateFreight(fixedId, new BigDecimal("0.00"), DeliveryType.THIRD_PARTY_LOGISTICS).scale());
        // STORE_PICKUP 自提固定 0.00（即使 FIXED/BY_AMOUNT）
        assertMoney("0.00", freightFacade.calculateFreight(fixedId, new BigDecimal("999.00"), DeliveryType.STORE_PICKUP));
        assertMoney("0.00", freightFacade.calculateFreight(byAmountId, new BigDecimal("50.00"), DeliveryType.STORE_PICKUP));

        // FREE
        assertMoney("0.00", freightFacade.calculateFreight(freeId, new BigDecimal("1.00"), DeliveryType.OWN_DELIVERY));

        // BY_AMOUNT：恰好满额 0.00；差 0.01 收基础运费 8.00；超过满额 0.00
        assertMoney("0.00", freightFacade.calculateFreight(byAmountId, new BigDecimal("100.00"), DeliveryType.OWN_DELIVERY));
        assertMoney("8.00", freightFacade.calculateFreight(byAmountId, new BigDecimal("99.99"), DeliveryType.OWN_DELIVERY));
        assertMoney("0.00", freightFacade.calculateFreight(byAmountId, new BigDecimal("100.01"), DeliveryType.OWN_DELIVERY));
        assertMoney("8.00", freightFacade.calculateFreight(byAmountId, new BigDecimal("0.00"), DeliveryType.THIRD_PARTY_LOGISTICS));

        // 区域覆盖：杭州市级精确 15.00 > 浙江省级通配 8.00 > 非浙江基础 10.00
        assertMoney("15.00", freightFacade.calculateFreight(regionId, "330000", "330100",
                new BigDecimal("50.00"), DeliveryType.OWN_DELIVERY));
        assertMoney("8.00", freightFacade.calculateFreight(regionId, "330000", "330200",
                new BigDecimal("50.00"), DeliveryType.OWN_DELIVERY));
        assertMoney("10.00", freightFacade.calculateFreight(regionId, "320000", "320100",
                new BigDecimal("50.00"), DeliveryType.OWN_DELIVERY));

        // 模板校验：BY_AMOUNT 缺 freeThreshold → 422 WAREHOUSE_422_003；非法 chargeType → 422
        HttpResponse<String> bad1 = postJson("/api/v1/admin/warehouses/freight-templates",
                "{\"name\":\"缺门槛\",\"chargeType\":\"BY_AMOUNT\",\"baseFee\":5.00}", adminToken);
        assertEquals(422, bad1.statusCode(), bad1.body());
        assertEquals("WAREHOUSE_422_003", parse(bad1.body()).path("code").asText());
        HttpResponse<String> bad2 = postJson("/api/v1/admin/warehouses/freight-templates",
                "{\"name\":\"非法类型\",\"chargeType\":\"UNKNOWN\",\"baseFee\":5.00}", adminToken);
        assertEquals(422, bad2.statusCode(), bad2.body());

        // 更新不存在的模板 → 404 WAREHOUSE_404_004
        HttpResponse<String> missing = putJson("/api/v1/admin/warehouses/freight-templates/999999",
                "{\"name\":\"不存在\",\"chargeType\":\"FIXED\",\"baseFee\":1.00}", adminToken);
        assertEquals(404, missing.statusCode(), missing.body());
        assertEquals("WAREHOUSE_404_004", parse(missing.body()).path("code").asText());

        // 停用模板计算 → 409 WAREHOUSE_409_008
        HttpResponse<String> disabled = putJson("/api/v1/admin/warehouses/freight-templates/" + byAmountId,
                "{\"name\":\"满百包邮\",\"chargeType\":\"BY_AMOUNT\",\"baseFee\":8.00,\"freeThreshold\":100.00,\"status\":0}",
                adminToken);
        assertEquals(200, disabled.statusCode(), disabled.body());
        var disabledEx = org.junit.jupiter.api.Assertions.assertThrows(com.beverage.platform.common.exception.BizException.class,
                () -> freightFacade.calculateFreight(byAmountId, new BigDecimal("50.00"), DeliveryType.OWN_DELIVERY));
        assertEquals("WAREHOUSE_409_008", disabledEx.getErrorCode().code());

        // 更新固定运费模板金额 → 计算生效
        HttpResponse<String> updated = putJson("/api/v1/admin/warehouses/freight-templates/" + fixedId,
                "{\"name\":\"固定运费\",\"chargeType\":\"FIXED\",\"baseFee\":15.00}", adminToken);
        assertEquals(200, updated.statusCode(), updated.body());
        assertMoney("15.00", freightFacade.calculateFreight(fixedId, new BigDecimal("10.00"), DeliveryType.OWN_DELIVERY));

        // 清空 regionRules（PUT 传 []）后按基础运费计费（不得残留旧区域规则）
        HttpResponse<String> clearRegion = putJson("/api/v1/admin/warehouses/freight-templates/" + regionId,
                "{\"name\":\"区域加价\",\"chargeType\":\"FIXED\",\"baseFee\":10.00,\"regionRules\":[]}", adminToken);
        assertEquals(200, clearRegion.statusCode(), clearRegion.body());
        assertMoney("10.00", freightFacade.calculateFreight(regionId, "330000", "330100",
                new BigDecimal("50.00"), DeliveryType.OWN_DELIVERY));
        // 清空 freeThreshold（非 BY_AMOUNT 模板）后 DB 置 NULL，响应为 null
        long fixedWithThresholdId = createTemplate(adminToken,
                "{\"name\":\"带门槛固定\",\"chargeType\":\"FIXED\",\"baseFee\":9.00,\"freeThreshold\":50.00}");
        HttpResponse<String> cleared = putJson("/api/v1/admin/warehouses/freight-templates/" + fixedWithThresholdId,
                "{\"name\":\"带门槛固定\",\"chargeType\":\"FIXED\",\"baseFee\":9.00}", adminToken);
        assertEquals(200, cleared.statusCode(), cleared.body());
        assertTrue(parse(cleared.body()).path("data").path("freeThreshold").isNull());
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_freight_template WHERE id = ? AND free_threshold IS NULL",
                Integer.class, fixedWithThresholdId));

        // 列表 + 批量删除后计算 404
        assertEquals(true, get("/api/v1/admin/warehouses/freight-templates", adminToken).body().contains("区域加价"));
        HttpResponse<String> deleted = postJson("/api/v1/admin/warehouses/freight-templates/batch-delete",
                "{\"ids\":[" + freeId + "]}", adminToken);
        assertEquals(200, deleted.statusCode(), deleted.body());
        assertEquals(1, parse(deleted.body()).path("data").path("deleted").asInt());
        var gone = org.junit.jupiter.api.Assertions.assertThrows(com.beverage.platform.common.exception.BizException.class,
                () -> freightFacade.calculateFreight(freeId, new BigDecimal("1.00"), DeliveryType.OWN_DELIVERY));
        assertEquals("WAREHOUSE_404_004", gone.getErrorCode().code());

        // 负数商品金额 → 422 WAREHOUSE_422_001
        var negative = org.junit.jupiter.api.Assertions.assertThrows(com.beverage.platform.common.exception.BizException.class,
                () -> freightFacade.calculateFreight(fixedId, new BigDecimal("-1.00"), DeliveryType.OWN_DELIVERY));
        assertEquals("WAREHOUSE_422_001", negative.getErrorCode().code());
    }

    private long createTemplate(String adminToken, String json) throws Exception {
        HttpResponse<String> resp = postJson("/api/v1/admin/warehouses/freight-templates", json, adminToken);
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode data = parse(resp.body()).path("data");
        return data.path("id").asLong();
    }

    private void assertMoney(String expected, BigDecimal actual) {
        assertEquals(2, actual.scale(), "运费必须保留 2 位小数: " + actual);
        assertEquals(0, actual.compareTo(new BigDecimal(expected)), "期望 " + expected + " 实际 " + actual);
    }
}
