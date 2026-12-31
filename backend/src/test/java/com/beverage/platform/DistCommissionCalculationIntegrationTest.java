package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.spi.OrderShippedCommissionEvent;
import com.beverage.platform.common.spi.OrderShippedCommissionItem;
import com.beverage.platform.dist.service.CommissionAccrualService;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 2/3：三种计佣模式（按箱/按单/净额百分比，赠品不计、运费不计）、GLOBAL+SKU 覆盖、
 * 自购静默跳过不阻断、现金/赊销初始状态、幂等重放、历史流水快照不随规则/全局策略修改变化。
 */
class DistCommissionCalculationIntegrationTest extends DistIntegrationTestSupport {

    @Autowired
    private CommissionAccrualService commissionAccrualService;

    private void seedThreeLevelChain() {
        seedRelation(7010L, 9122L, null, "/", 0, "ACTIVE");
        seedRelation(7011L, 9123L, 7010L, "/7010/", 1, "ACTIVE");
        seedRelation(7012L, 9124L, 7011L, "/7010/7011/", 2, "ACTIVE");
    }

    private OrderShippedCommissionItem normal(long skuId, String name, int qty, String unitPrice, String lineAmount) {
        return new OrderShippedCommissionItem("NORMAL", skuId, name, qty, bd(unitPrice), bd(lineAmount));
    }

    private OrderShippedCommissionItem gift(long skuId, String name, int qty, String lineAmount) {
        return new OrderShippedCommissionItem("GIFT", skuId, name, qty, bd("0.00"), bd(lineAmount));
    }

    private OrderShippedCommissionEvent cashEvent(long orderId, long buyerUserId, List<OrderShippedCommissionItem> items,
                                                  String goods, String freight, LocalDateTime expireAt) {
        BigDecimal g = bd(goods);
        BigDecimal f = bd(freight);
        return new OrderShippedCommissionEvent(orderId, "ORD-" + orderId, STORE, OWNER, buyerUserId, 9680L,
                "CASH", "WECHAT_JSAPI", g, f, g.add(f), LocalDateTime.now(), expireAt, items);
    }

    @Test
    void fixedPerBoxExcludesGiftAndSkuOverrideTakesPrecedence() throws Exception {
        seedCreditBase();
        createAdminUser();
        String adminToken = adminToken();
        seedThreeLevelChain();
        long globalRuleId = createGlobalRule(adminToken, "一级按箱", 1, "FIXED_PER_BOX", "2.00", null, "PROPORTIONAL");
        HttpResponse<String> skuRuleResp = postJson("/api/v1/admin/dist/commission-rules",
                "{\"name\":\"SKU8501一级按箱覆盖\",\"scope\":\"SKU\",\"skuId\":8501,\"level\":1,"
                        + "\"ruleType\":\"FIXED_PER_BOX\",\"amount\":\"5.00\",\"clawbackPolicy\":\"PROPORTIONAL\","
                        + "\"priority\":10,\"status\":\"ENABLED\"}", adminToken);
        assertEquals(200, skuRuleResp.statusCode(), skuRuleResp.body());
        createGlobalRule(adminToken, "二级按箱", 2, "FIXED_PER_BOX", "1.00", null, "PROPORTIONAL");

        LocalDateTime expireAt = LocalDateTime.now().plusDays(15).withNano(0);
        OrderShippedCommissionEvent event = cashEvent(73101L, 9124L, List.of(
                normal(SKU, "主品A", 2, "10.00", "20.00"),
                normal(8501L, "主品B", 5, "10.00", "50.00"),
                gift(8502L, "赠品C", 3, "0.00")), "70.00", "20.00", expireAt);
        commissionAccrualService.onOrderShipped(event);

        assertEquals(2, count("SELECT COUNT(*) FROM biz_dist_commission_ledger WHERE order_id = 73101"));
        Map<String, Object> lvl1 = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_dist_commission_ledger WHERE order_id = 73101 AND level = 1");
        // 主品A 2 箱 * 全局 2.00 = 4.00；主品B 5 箱 * SKU 覆盖 5.00 = 25.00；赠品 3 箱不计
        assertMoney("29.00", (BigDecimal) lvl1.get("commission_amount"));
        assertMoney("7.00", (BigDecimal) lvl1.get("base_amount"));
        assertEquals(9123L, ((Number) lvl1.get("user_id")).longValue());
        assertEquals("WAIT_AFTER_SALE", lvl1.get("status"));
        assertEquals("PROPORTIONAL", lvl1.get("clawback_policy"));
        assertEquals("commission:earn:73101:1:9123", lvl1.get("idempotent_key"));
        assertEquals(expireAt, lvl1.get("after_sale_expire_at"));
        JsonNode snapshot = parse(String.valueOf(lvl1.get("rule_snapshot")));
        assertEquals(2, snapshot.path("components").size(), "应同时记录全局与 SKU 覆盖两部分计算明细");
        assertEquals(globalRuleId, snapshot.path("ruleId").asLong());
        assertTrue(String.valueOf(lvl1.get("rule_snapshot")).contains("8501"));

        Map<String, Object> lvl2 = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_dist_commission_ledger WHERE order_id = 73101 AND level = 2");
        // 7 主品箱 * 1.00 = 7.00；赠品不计
        assertMoney("7.00", (BigDecimal) lvl2.get("commission_amount"));
        assertEquals(9122L, ((Number) lvl2.get("user_id")).longValue());

        // 同一事件重放幂等：不产生重复流水、不改金额
        commissionAccrualService.onOrderShipped(event);
        assertEquals(2, count("SELECT COUNT(*) FROM biz_dist_commission_ledger WHERE order_id = 73101"));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_dist_commission_ledger WHERE order_id = 73101 AND level = 3"));
    }

    @Test
    void fixedPerOrderAndPercentOfNetAmountExcludeFreightAndGiftAndSetInitialStatuses() throws Exception {
        seedCreditBase();
        createAdminUser();
        String adminToken = adminToken();
        seedThreeLevelChain();
        createGlobalRule(adminToken, "一级按单", 1, "FIXED_PER_ORDER", "12.50", null, "PROPORTIONAL");
        createGlobalRule(adminToken, "二级净额5%", 2, "PERCENT_OF_NET_AMOUNT", null, "0.0500", "PROPORTIONAL");

        LocalDateTime expireAt = LocalDateTime.now().plusDays(15).withNano(0);
        commissionAccrualService.onOrderShipped(cashEvent(73102L, 9124L, List.of(
                normal(SKU, "主品A", 3, "33.33", "100.00"),
                normal(8501L, "主品B", 2, "25.00", "50.00"),
                gift(8502L, "赠品C", 2, "100.00")), "150.00", "20.00", expireAt));

        Map<String, Object> lvl1 = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_dist_commission_ledger WHERE order_id = 73102 AND level = 1");
        assertMoney("12.50", (BigDecimal) lvl1.get("commission_amount"));
        assertMoney("1.00", (BigDecimal) lvl1.get("base_amount"));
        assertEquals("FIXED_PER_ORDER", lvl1.get("rule_type"));
        assertEquals("WAIT_AFTER_SALE", lvl1.get("status"), "现结初始 WAIT_AFTER_SALE");

        Map<String, Object> lvl2 = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_dist_commission_ledger WHERE order_id = 73102 AND level = 2");
        // 主品实付净额 150.00 * 5% = 7.50；不含运费 20、不含赠品行 100
        assertMoney("150.00", (BigDecimal) lvl2.get("base_amount"));
        assertMoney("7.50", (BigDecimal) lvl2.get("commission_amount"));
        assertEquals("PERCENT_OF_NET_AMOUNT", lvl2.get("rule_type"));
        assertEquals("WAIT_AFTER_SALE", lvl2.get("status"));

        // 赊销订单初始 WAIT_REPAYMENT
        OrderShippedCommissionEvent creditEvent = new OrderShippedCommissionEvent(73103L, "ORD-73103", STORE, OWNER,
                9124L, 9680L, "CREDIT", "CREDIT", bd("150.00"), bd("20.00"), bd("170.00"),
                LocalDateTime.now(), expireAt, List.of(normal(SKU, "主品A", 15, "10.00", "150.00")));
        commissionAccrualService.onOrderShipped(creditEvent);
        assertEquals(2, count("SELECT COUNT(*) FROM biz_dist_commission_ledger WHERE order_id = 73103 "
                + "AND status = 'WAIT_REPAYMENT'"));
        Map<String, Object> creditLvl1 = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_dist_commission_ledger WHERE order_id = 73103 AND level = 1");
        assertMoney("12.50", (BigDecimal) creditLvl1.get("commission_amount"));
        Map<String, Object> creditLvl2 = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_dist_commission_ledger WHERE order_id = 73103 AND level = 2");
        assertMoney("7.50", (BigDecimal) creditLvl2.get("commission_amount"));
    }

    @Test
    void selfPurchaseSkippedSilentlyAndHistoricalSnapshotFrozenAcrossRuleAndPolicyChanges() throws Exception {
        seedCreditBase();
        createAdminUser();
        String adminToken = adminToken();
        seedRelation(7020L, 9122L, null, "/", 0, "ACTIVE");
        seedRelation(7021L, 9123L, 7020L, "/7020/", 1, "ACTIVE");
        createGlobalRule(adminToken, "一级按单旧规则", 1, "FIXED_PER_ORDER", "10.00", null, "PROPORTIONAL");

        LocalDateTime expireAt = LocalDateTime.now().plusDays(15).withNano(0);
        // 受益人为门店 OWNER（9122）→ 自购静默跳过，不抛异常、不落流水
        commissionAccrualService.onOrderShipped(new OrderShippedCommissionEvent(73104L, "ORD-73104", STORE, 9122L,
                9123L, 9680L, "CASH", "WECHAT_JSAPI", bd("100.00"), bd("0.00"), bd("100.00"),
                LocalDateTime.now(), expireAt, List.of(normal(SKU, "主品A", 10, "10.00", "100.00"))));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_dist_commission_ledger WHERE order_id = 73104"));

        // 正常订单：记录规则快照
        commissionAccrualService.onOrderShipped(cashEvent(73105L, 9123L,
                List.of(normal(SKU, "主品A", 10, "10.00", "100.00")), "100.00", "0.00", expireAt));
        Map<String, Object> oldLedger = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_dist_commission_ledger WHERE order_id = 73105 AND level = 1");
        long ruleId = ((Number) oldLedger.get("rule_id")).longValue();
        assertMoney("10.00", (BigDecimal) oldLedger.get("commission_amount"));
        assertEquals("PROPORTIONAL", oldLedger.get("clawback_policy"));
        assertEquals("一级按单旧规则", parse(String.valueOf(oldLedger.get("rule_snapshot"))).path("name").asText());

        // 修改旧规则金额与策略：历史流水快照与金额绝不变；新订单按新规则计提
        HttpResponse<String> updated = putJson("/api/v1/admin/dist/commission-rules/" + ruleId,
                "{\"name\":\"一级按单旧规则改\",\"scope\":\"GLOBAL\",\"level\":1,"
                        + "\"ruleType\":\"FIXED_PER_ORDER\",\"amount\":\"20.00\",\"clawbackPolicy\":\"FULL_ORDER\","
                        + "\"priority\":0,\"status\":\"ENABLED\"}", adminToken);
        assertEquals(200, updated.statusCode(), updated.body());
        HttpResponse<String> cfg = putJson("/api/v1/admin/dist/config",
                "{\"commissionClawbackPolicy\":\"FULL_ORDER\"}", adminToken);
        assertEquals(200, cfg.statusCode(), cfg.body());

        commissionAccrualService.onOrderShipped(cashEvent(73106L, 9123L,
                List.of(normal(SKU, "主品A", 10, "10.00", "100.00")), "100.00", "0.00", expireAt));
        Map<String, Object> oldAfterChange = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_dist_commission_ledger WHERE order_id = 73105 AND level = 1");
        assertMoney("10.00", (BigDecimal) oldAfterChange.get("commission_amount"));
        assertEquals("PROPORTIONAL", oldAfterChange.get("clawback_policy"));
        assertEquals("一级按单旧规则", parse(String.valueOf(oldAfterChange.get("rule_snapshot"))).path("name").asText());
        assertMoney("10.00", bd(parse(String.valueOf(oldAfterChange.get("rule_snapshot"))).path("amount").asText()));
        Map<String, Object> newLedger = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_dist_commission_ledger WHERE order_id = 73106 AND level = 1");
        assertMoney("20.00", (BigDecimal) newLedger.get("commission_amount"));
        assertEquals("FULL_ORDER", newLedger.get("clawback_policy"));

        // 规则更新显式清理 null 字段：切换为 SKU+比例制后旧 amount/policy 被清空，再切回 GLOBAL 时 skuId/rate 被清空
        HttpResponse<String> toSkuPercent = putJson("/api/v1/admin/dist/commission-rules/" + ruleId,
                "{\"name\":\"一级按单旧规则改\",\"scope\":\"SKU\",\"skuId\":8501,\"level\":1,"
                        + "\"ruleType\":\"PERCENT_OF_NET_AMOUNT\",\"rate\":\"0.0500\",\"priority\":0,\"status\":\"ENABLED\"}",
                adminToken);
        assertEquals(200, toSkuPercent.statusCode(), toSkuPercent.body());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_dist_commission_rule WHERE id = ? AND scope = 'SKU' "
                + "AND sku_id = 8501 AND amount IS NULL AND rate = 0.0500 AND clawback_policy IS NULL", ruleId));
        HttpResponse<String> backToGlobal = putJson("/api/v1/admin/dist/commission-rules/" + ruleId,
                "{\"name\":\"一级按单旧规则改\",\"scope\":\"GLOBAL\",\"level\":1,\"ruleType\":\"FIXED_PER_ORDER\","
                        + "\"amount\":\"12.00\",\"priority\":0,\"status\":\"ENABLED\"}", adminToken);
        assertEquals(200, backToGlobal.statusCode(), backToGlobal.body());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_dist_commission_rule WHERE id = ? AND scope = 'GLOBAL' "
                + "AND sku_id IS NULL AND amount = 12.00 AND rate IS NULL AND clawback_policy IS NULL", ruleId));

        // 规则 CRUD：列表、level>2 拒绝 422 DIST_422_001、删除后无规则；无 clawbackPolicy 的规则跟随全局策略快照
        HttpResponse<String> badLevel = postJson("/api/v1/admin/dist/commission-rules",
                "{\"name\":\"三级非法\",\"scope\":\"GLOBAL\",\"level\":3,\"ruleType\":\"FIXED_PER_ORDER\","
                        + "\"amount\":\"1.00\",\"priority\":0,\"status\":\"ENABLED\"}", adminToken);
        assertEquals(422, badLevel.statusCode(), badLevel.body());
        assertEquals("DIST_422_001", parse(badLevel.body()).path("code").asText());

        HttpResponse<String> list = get("/api/v1/admin/dist/commission-rules?level=1", adminToken);
        assertEquals(200, list.statusCode(), list.body());
        assertTrue(parse(list.body()).path("data").size() >= 1);
        HttpResponse<String> deleted = delete("/api/v1/admin/dist/commission-rules/" + ruleId, adminToken);
        assertEquals(200, deleted.statusCode(), deleted.body());
        assertTrue(parse(deleted.body()).path("data").asBoolean());
        assertFalse(get("/api/v1/admin/dist/commission-rules", adminToken).body().contains("一级按单旧规则改"));

        createGlobalRule(adminToken, "跟随全局策略规则", 1, "FIXED_PER_ORDER", "15.00", null, null);
        commissionAccrualService.onOrderShipped(cashEvent(73107L, 9123L,
                List.of(normal(SKU, "主品A", 10, "10.00", "100.00")), "100.00", "0.00", expireAt));
        Map<String, Object> followFull = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_dist_commission_ledger WHERE order_id = 73107 AND level = 1");
        assertMoney("15.00", (BigDecimal) followFull.get("commission_amount"));
        assertEquals("FULL_ORDER", followFull.get("clawback_policy"));
        assertTrue(parse(String.valueOf(followFull.get("rule_snapshot"))).path("clawbackPolicy").isNull());

        putJson("/api/v1/admin/dist/config", "{\"commissionClawbackPolicy\":\"PROPORTIONAL\"}", adminToken);
        commissionAccrualService.onOrderShipped(cashEvent(73108L, 9123L,
                List.of(normal(SKU, "主品A", 10, "10.00", "100.00")), "100.00", "0.00", expireAt));
        Map<String, Object> followProp = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_dist_commission_ledger WHERE order_id = 73108 AND level = 1");
        assertEquals("PROPORTIONAL", followProp.get("clawback_policy"));
    }

    private HttpResponse<String> delete(String path, String token) throws Exception {
        java.net.http.HttpRequest req = java.net.http.HttpRequest.newBuilder(java.net.URI.create(url(path)))
                .header("satoken", token).DELETE().build();
        return HTTP.send(req, HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
    }
}
