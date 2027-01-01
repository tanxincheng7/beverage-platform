package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 第 3 轮审查 MAJOR 回归：未出库部分 DAMAGE_REFUND 完结后再出库，
 * 实际出库库存、三联送货单与佣金计提（FIXED_PER_BOX / PERCENT_OF_NET_AMOUNT）均只按剩余可发数量/金额计算。
 */
class UnshippedRefundShipCommissionIntegrationTest extends ReturnIntegrationTestSupport {

    private static final long PROMOTER_L1_USER = 9688L;
    private static final long PROMOTER_L2_USER = 9687L;

    private void seedTwoLevelChain() {
        jdbcTemplate.update("""
                INSERT INTO biz_dist_relation (id, user_id, parent_id, ancestor_path, depth, node_type, status)
                VALUES (7092, ?, NULL, '/', 0, 'USER', 'ACTIVE')
                """, PROMOTER_L2_USER);
        jdbcTemplate.update("""
                INSERT INTO biz_dist_relation (id, user_id, parent_id, ancestor_path, depth, node_type, status)
                VALUES (7091, ?, 7092, '/7092/', 1, 'USER', 'ACTIVE')
                """, PROMOTER_L1_USER);
        jdbcTemplate.update("""
                INSERT INTO biz_dist_relation (id, user_id, parent_id, ancestor_path, depth, node_type, status)
                VALUES (7090, ?, 7091, '/7092/7091/', 2, 'USER', 'ACTIVE')
                """, OWNER);
    }

    private void createRule(String adminToken, String name, int level, String ruleType, String amount, String rate)
            throws Exception {
        StringBuilder body = new StringBuilder("{\"name\":\"").append(name).append("\",\"scope\":\"GLOBAL\",")
                .append("\"level\":").append(level).append(",\"ruleType\":\"").append(ruleType).append("\"");
        if (amount != null) {
            body.append(",\"amount\":\"").append(amount).append("\"");
        }
        if (rate != null) {
            body.append(",\"rate\":\"").append(rate).append("\"");
        }
        body.append(",\"clawbackPolicy\":\"PROPORTIONAL\",\"priority\":0,\"status\":\"ENABLED\"}");
        HttpResponse<String> resp = postJson("/api/v1/admin/dist/commission-rules", body.toString(), adminToken);
        assertEquals(200, resp.statusCode(), resp.body());
    }

    private static JsonNode findMainItem(JsonNode items) {
        for (JsonNode n : items) {
            if ("NORMAL".equals(n.path("itemType").asText())) {
                return n;
            }
        }
        throw new AssertionError("delivery slip missing NORMAL item");
    }

    @Test
    void partialUnshippedRefundReducesShippedStockDeliverySlipAndCommissionBase() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        String whToken = loginAndGetToken("13900009680");
        seedTwoLevelChain();
        createRule(adminToken, "一级按箱", 1, "FIXED_PER_BOX", "2.00", null);
        createRule(adminToken, "二级净额5%", 2, "PERCENT_OF_NET_AMOUNT", null, "0.0500");

        long orderId = createPaidOrderViaWechat(ownerToken, 10, "WECHAT_JSAPI");
        long mainItemId = orderItemId(orderId, "NORMAL");

        // 未出库先破损仅退款 2 箱（20.00）并同步退款成功直接完结：只释放锁库 2 箱，不入库
        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/damage-before-ship.jpg"), returnItemsJson(mainItemId, 2));
        assertEquals(200, submitted.statusCode(), submitted.body());
        JsonNode submittedData = parse(submitted.body()).path("data");
        assertEquals(0, bd("20.00").compareTo(bd(submittedData.path("goodsRefundAmount").asText())));
        long returnId = submittedData.path("id").asLong();
        stubWechatRefundSuccess("RF-UNSHIP-COMM", 10000, 2000);
        HttpResponse<String> approved = approveReturn(adminToken, returnId);
        assertEquals(200, approved.statusCode(), approved.body());
        assertEquals("COMPLETED", parse(approved.body()).path("data").path("status").asText());
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
        assertEquals(2, jdbcTemplate.queryForObject(
                "SELECT refunded_qty FROM biz_order_item WHERE id = ?", Integer.class, mainItemId));
        assertEquals(8, intField(stockRow(WH_DEFAULT, SKU), "locked_qty"));
        assertEquals(2, intField(stockRow(WH_DEFAULT, SKU), "available_qty"));
        assertEquals(10, intField(stockRow(WH_DEFAULT, SKU), "physical_qty"));

        // 配货后打印三联送货单：主品行只显示实际可发 8 箱 / 80.00
        HttpResponse<String> picking = postEmpty("/api/v1/admin/orders/" + orderId + "/start-picking", whToken);
        assertEquals(200, picking.statusCode(), picking.body());
        HttpResponse<String> slipResp = get("/api/v1/admin/orders/" + orderId + "/delivery-slip", whToken);
        assertEquals(200, slipResp.statusCode(), slipResp.body());
        JsonNode slipData = parse(slipResp.body()).path("data");
        JsonNode slipMain = findMainItem(slipData.path("items"));
        assertEquals(8, slipMain.path("qty").asInt());
        assertEquals(0, bd("80.00").compareTo(bd(slipMain.path("lineAmount").asText())));
        // 头金额按展示行重算，与明细行合计一致
        assertEquals(0, bd("80.00").compareTo(bd(slipData.path("goodsAmount").asText())));
        assertEquals(0, bd("0.00").compareTo(bd(slipData.path("freightAmount").asText())));
        assertEquals(0, bd("0.00").compareTo(bd(slipData.path("giftRefAmount").asText())));
        assertEquals(0, bd("80.00").compareTo(bd(slipData.path("totalAmount").asText())));

        // 出库：实扣剩余 8 箱，锁定归零
        HttpResponse<String> shipped = postJson("/api/v1/admin/orders/" + orderId + "/ship", "{}", whToken);
        assertEquals(200, shipped.statusCode(), shipped.body());
        assertEquals("SHIPPED", parse(shipped.body()).path("data").path("status").asText());
        assertEquals(2, intField(stockRow(WH_DEFAULT, SKU), "physical_qty"));
        assertEquals(0, intField(stockRow(WH_DEFAULT, SKU), "locked_qty"));
        assertEquals(2, intField(stockRow(WH_DEFAULT, SKU), "available_qty"));

        // 佣金计提只按实际出库 8 箱 / 80.00：一级 FIXED_PER_BOX 2.00*8=16.00；二级 5%*80.00=4.00
        Map<String, Object> lvl1 = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_dist_commission_ledger WHERE order_id = ? AND level = 1", orderId);
        assertEquals(PROMOTER_L1_USER, ((Number) lvl1.get("user_id")).longValue());
        assertEquals("FIXED_PER_BOX", lvl1.get("rule_type"));
        assertEquals(0, bd("8.00").compareTo((BigDecimal) lvl1.get("base_amount")));
        assertEquals(0, bd("16.00").compareTo((BigDecimal) lvl1.get("commission_amount")));
        Map<String, Object> lvl2 = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_dist_commission_ledger WHERE order_id = ? AND level = 2", orderId);
        assertEquals(PROMOTER_L2_USER, ((Number) lvl2.get("user_id")).longValue());
        assertEquals("PERCENT_OF_NET_AMOUNT", lvl2.get("rule_type"));
        assertEquals(0, bd("80.00").compareTo((BigDecimal) lvl2.get("base_amount")));
        assertEquals(0, bd("4.00").compareTo((BigDecimal) lvl2.get("commission_amount")));
        // EARN 快照记录实际计佣基数与出库前已完结未出库退货净额
        String snapshot = jdbcTemplate.queryForObject(
                "SELECT rule_snapshot FROM biz_dist_commission_ledger WHERE order_id = ? AND level = 1", String.class,
                orderId);
        assertEquals(0, bd("80.00").compareTo(bd(parse(snapshot).path("commissionBaseGoodsAmount").asText())));
        assertEquals(0, bd("20.00").compareTo(bd(parse(snapshot).path("preShipReturnedMain").asText())));

        // 出库后再退 2 箱（20.00）完结：分子 = 累计 40.00 - 出库前已退 20.00 = 20.00，分母 = 实际计佣基数 80.00
        submitAndCompleteDamageRefund(ownerToken, adminToken, orderId, mainItemId, 2, 2000, "RF-UNSHIP-CLAW-1");
        assertMoneyUnit("-4.00", dec("SELECT commission_amount FROM biz_dist_commission_ledger "
                + "WHERE order_id = ? AND level = 1 AND entry_type = 'REVERSAL'", orderId));
        assertMoneyUnit("12.00", earnNet(orderId, 1));
        assertMoneyUnit("-1.00", dec("SELECT commission_amount FROM biz_dist_commission_ledger "
                + "WHERE order_id = ? AND level = 2 AND entry_type = 'REVERSAL'", orderId));
        assertMoneyUnit("3.00", earnNet(orderId, 2));

        // 出库后再退完剩余 6 箱（60.00）：实际计佣基数 80.00 已全部退完 → 直接扣回剩余全部，累计追回恰好 16.00 / 4.00
        submitAndCompleteDamageRefund(ownerToken, adminToken, orderId, mainItemId, 6, 6000, "RF-UNSHIP-CLAW-2");
        assertMoneyUnit("16.00", reversals(orderId, 1));
        assertMoneyUnit("0.00", earnNet(orderId, 1));
        assertMoneyUnit("4.00", reversals(orderId, 2));
        assertMoneyUnit("0.00", earnNet(orderId, 2));
        assertEquals(2, count("SELECT COUNT(*) FROM biz_dist_commission_ledger WHERE entry_type = 'EARN' "
                + "AND order_id = ? AND status = 'INVALID'", orderId));
    }

    private long submitAndCompleteDamageRefund(String ownerToken, String adminToken, long orderId, long mainItemId,
                                               int qty, long refundCents, String refundId) throws Exception {
        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/" + refundId + ".jpg"), returnItemsJson(mainItemId, qty));
        assertEquals(200, submitted.statusCode(), submitted.body());
        long returnId = parse(submitted.body()).path("data").path("id").asLong();
        stubWechatRefundSuccess(refundId, 10000, refundCents);
        HttpResponse<String> approved = approveReturn(adminToken, returnId);
        assertEquals(200, approved.statusCode(), approved.body());
        assertEquals("COMPLETED", parse(approved.body()).path("data").path("status").asText());
        return returnId;
    }

    private BigDecimal reversals(long orderId, int level) {
        return dec("SELECT COALESCE(SUM(-commission_amount), 0) FROM biz_dist_commission_ledger "
                + "WHERE order_id = ? AND level = ? AND entry_type = 'REVERSAL'", orderId, level);
    }

    private BigDecimal earnNet(long orderId, int level) {
        return dec("SELECT e.commission_amount + COALESCE((SELECT SUM(r.commission_amount) "
                + "FROM biz_dist_commission_ledger r WHERE r.related_ledger_id = e.id AND r.entry_type = 'REVERSAL'), 0) "
                + "FROM biz_dist_commission_ledger e WHERE e.order_id = ? AND e.level = ? AND e.entry_type = 'EARN'",
                orderId, level);
    }

    private static void assertMoneyUnit(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }
}
