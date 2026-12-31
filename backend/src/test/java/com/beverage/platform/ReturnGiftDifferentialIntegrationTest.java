package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.beverage.platform.testsupport.PaymentTestEnvironment;
import com.beverage.platform.testsupport.TestOrderReturnCompletedHookRecorder;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 3：买赠累计差分全场景（未破门槛 D=0；破门槛 RETURN_GIFT 不扣钱且赠品按 GOOD_STOCK/SCRAP_STOCK 入仓隔离；
 * 破门槛 DEDUCT_REFUND 按 gift_ref_price 扣减且第二次部分退货同一赠品不二次扣；NewDeduct &gt; MainRefund 时
 * ActualRefund=0.00、差额写 biz_return_gift_debt(UNPAID)、财务标记 PAID/OFFSET）。
 */
class ReturnGiftDifferentialIntegrationTest extends ReturnIntegrationTestSupport {

    private void seedGiftStock(long giftSkuId, String giftPrice) {
        jdbcTemplate.update("UPDATE biz_warehouse_stock SET physical_qty = 100, available_qty = 100 "
                + "WHERE warehouse_id = ? AND sku_id = ?", WH_DEFAULT, SKU);
        seedOrderProduct(giftSkuId, "赠品饮料", bd(giftPrice), 1);
        seedStock(WH_DEFAULT, giftSkuId, 100, 0, 100, 0);
    }

    private Map<String, Long> itemIdsByType(JsonNode data) {
        Map<String, Long> map = new HashMap<>();
        for (JsonNode item : data.path("items")) {
            map.put(item.path("itemType").asText(), item.path("id").asLong());
        }
        return map;
    }

    @Test
    void unbrokenThresholdHasNoGiftDeduction() throws Exception {
        seedCreditBase();
        createAdminUser();
        seedGiftStock(GIFT_SKU, "10.00");
        seedPromoRule(9481L, "FULL_AMOUNT_GIFT", SKU, GIFT_SKU, null, bd("100.00"), 1, 0, null);
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        String financeToken = financeToken();
        long orderId = createOfflineVerifiedOrder(ownerToken, financeToken, SKU, 20);
        assertEquals(1, count("SELECT COUNT(*) FROM biz_order_item WHERE order_id = ? AND item_type = 'GIFT'",
                orderId));
        assertEquals(0, bd("10.00").compareTo(dec("SELECT gift_ref_amount FROM biz_order WHERE id = ?", orderId)));
        long mainItemId = orderItemId(orderId, "NORMAL");

        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "RETURN_GOODS", null, "[]",
                returnItemsJson(mainItemId, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        JsonNode data = parse(submitted.body()).path("data");
        long returnId = data.path("id").asLong();
        assertEquals(0, bd("10.00").compareTo(bd(data.path("goodsRefundAmount").asText())));
        assertEquals(0, bd("0.00").compareTo(bd(data.path("giftDeductAmount").asText())));
        assertEquals(0, bd("10.00").compareTo(bd(data.path("actualRefundAmount").asText())));
        assertEquals(0, bd("0.00").compareTo(bd(data.path("giftDebtAmount").asText())));
        assertEquals(1, data.path("items").size(), "未破门槛不产生赠品退回行");

        HttpResponse<String> approved = approveReturn(adminToken, returnId);
        assertEquals(200, approved.statusCode(), approved.body());
        JsonNode approvedData = parse(approved.body()).path("data");
        assertEquals("APPROVED", approvedData.path("status").asText());
        assertEquals(0, bd("0.00").compareTo(bd(approvedData.path("giftDeductAmount").asText())));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_return_gift_deduct WHERE order_id = ?", orderId));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_return_gift_debt WHERE order_id = ?", orderId));
    }

    @Test
    void brokenThresholdReturnGiftDeductsNoCashAndStocksGiftByDisposeType() throws Exception {
        seedCreditBase();
        createAdminUser();
        seedGiftStock(GIFT_SKU, "20.00");
        seedPromoRule(9482L, "BUY_X_GIFT_Y", SKU, GIFT_SKU, 10, null, 1, 0, null);
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        String whToken = loginAndGetToken("13900009680");
        String financeToken = financeToken();
        long orderId = createOfflineVerifiedOrder(ownerToken, financeToken, SKU, 10);
        long mainItemId = orderItemId(orderId, "NORMAL");
        long giftItemId = orderItemId(orderId, "GIFT");

        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "RETURN_GOODS", "RETURN_GIFT", "[]",
                returnItemsJson(mainItemId, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        JsonNode data = parse(submitted.body()).path("data");
        long returnId = data.path("id").asLong();
        assertEquals(0, bd("0.00").compareTo(bd(data.path("giftDeductAmount").asText())));
        assertEquals(0, bd("10.00").compareTo(bd(data.path("goodsRefundAmount").asText())));
        assertEquals(0, bd("10.00").compareTo(bd(data.path("actualRefundAmount").asText())));
        assertEquals(0, bd("0.00").compareTo(bd(data.path("giftDebtAmount").asText())));
        assertEquals("RETURN_GIFT", data.path("giftRefundMode").asText());
        assertEquals(2, data.path("items").size(), "自动追加退回赠品行");
        JsonNode giftRow = null;
        for (JsonNode item : data.path("items")) {
            if ("GIFT".equals(item.path("itemType").asText())) {
                giftRow = item;
            }
        }
        assertNotNull(giftRow);
        assertEquals(1, giftRow.path("qty").asInt());
        assertEquals(0, bd("0.00").compareTo(bd(giftRow.path("refundAmount").asText())));
        assertEquals("GIFT_RETURNED", giftRow.path("refundDeductType").asText());

        HttpResponse<String> approved = approveReturn(adminToken, returnId);
        assertEquals(200, approved.statusCode(), approved.body());
        assertEquals("APPROVED", parse(approved.body()).path("data").path("status").asText());
        assertEquals(0, bd("20.00").compareTo(dec(
                "SELECT deduct_amount FROM biz_return_gift_deduct WHERE order_id = ? AND gift_line_id = ?",
                orderId, giftItemId)));
        assertEquals("RETURN_GIFT", jdbcTemplate.queryForObject(
                "SELECT last_mode FROM biz_return_gift_deduct WHERE order_id = ? AND gift_line_id = ?",
                String.class, orderId, giftItemId));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_return_gift_debt WHERE order_id = ?", orderId));

        Map<String, Long> ids = itemIdsByType(parse(approved.body()).path("data"));
        HttpResponse<String> received = receiveReturn(whToken, returnId,
                Map.of(ids.get("NORMAL"), "GOOD_STOCK", ids.get("GIFT"), "SCRAP_STOCK"));
        assertEquals(200, received.statusCode(), received.body());
        assertEquals("GOODS_RECEIVED", parse(received.body()).path("data").path("status").asText());
        // 良品入库：physical/available +1；报损隔离：仅 scrap_qty +1，不污染可售库存
        assertEquals(101, intField(stockRow(WH_DEFAULT, SKU), "physical_qty"));
        assertEquals(91, intField(stockRow(WH_DEFAULT, SKU), "available_qty"));
        assertEquals(100, intField(stockRow(WH_DEFAULT, GIFT_SKU), "physical_qty"));
        assertEquals(99, intField(stockRow(WH_DEFAULT, GIFT_SKU), "available_qty"));
        assertEquals(1, intField(stockRow(WH_DEFAULT, GIFT_SKU), "scrap_qty"));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_stock_log WHERE log_type = 'RETURN_GOOD_IN' AND biz_id IS NULL "
                + "AND remark = ?", "售后退货良品入库-" + jdbcTemplate.queryForObject(
                "SELECT return_no FROM biz_return_order WHERE id = ?", String.class, returnId)));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_stock_log WHERE log_type = 'RETURN_SCRAP_IN'"));

        // 对公已核销单选择 PREPAY：预存款入账 + 幂等
        HttpResponse<String> settled = offlineSettle(financeToken, returnId, "PREPAY", null);
        assertEquals(200, settled.statusCode(), settled.body());
        assertEquals("COMPLETED", parse(settled.body()).path("data").path("status").asText());
        assertEquals("PREPAY", parse(settled.body()).path("data").path("refundType").asText());
        assertEquals(0, bd("10.00").compareTo(dec(
                "SELECT balance FROM biz_prepay_account WHERE store_id = ?", STORE)));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_prepay_ledger WHERE idempotent_key = ? "
                + "AND biz_type = 'OFFLINE_VERIFY_REFUND' AND change_amount = 10.00",
                "prepay:in:OFFLINE_VERIFY_REFUND:" + returnId));
        HttpResponse<String> replay = offlineSettle(financeToken, returnId, "PREPAY", null);
        assertEquals(200, replay.statusCode(), replay.body());
        assertEquals(0, bd("10.00").compareTo(dec(
                "SELECT balance FROM biz_prepay_account WHERE store_id = ?", STORE)));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_prepay_ledger WHERE idempotent_key = ?",
                "prepay:in:OFFLINE_VERIFY_REFUND:" + returnId));
    }

    @Test
    void brokenThresholdDeductRefundWritesGiftDebtAndNeverDoubleDeducts() throws Exception {
        seedCreditBase();
        createAdminUser();
        seedGiftStock(GIFT_SKU, "20.00");
        seedPromoRule(9483L, "BUY_X_GIFT_Y", SKU, GIFT_SKU, 10, null, 1, 0, null);
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        String financeToken = financeToken();
        long orderId = createOfflineVerifiedOrder(ownerToken, financeToken, SKU, 10);
        long mainItemId = orderItemId(orderId, "NORMAL");
        long giftItemId = orderItemId(orderId, "GIFT");

        // 第一次退 1 箱：MainRefund=10.00，NewDeduct=20.00 -> ActualRefund=0.00，欠款 10.00
        HttpResponse<String> first = submitReturn(ownerToken, orderId, "RETURN_GOODS", "DEDUCT_REFUND", "[]",
                returnItemsJson(mainItemId, 1));
        assertEquals(200, first.statusCode(), first.body());
        JsonNode firstData = parse(first.body()).path("data");
        long firstReturnId = firstData.path("id").asLong();
        assertEquals(0, bd("10.00").compareTo(bd(firstData.path("goodsRefundAmount").asText())));
        assertEquals(0, bd("20.00").compareTo(bd(firstData.path("giftDeductAmount").asText())));
        assertEquals(0, bd("0.00").compareTo(bd(firstData.path("actualRefundAmount").asText())));
        assertEquals(0, bd("10.00").compareTo(bd(firstData.path("giftDebtAmount").asText())));
        assertEquals(1, firstData.path("items").size(), "DEDUCT_REFUND 不生成赠品退回行");

        HttpResponse<String> firstApproved = approveReturn(adminToken, firstReturnId);
        assertEquals(200, firstApproved.statusCode(), firstApproved.body());
        assertEquals("APPROVED", parse(firstApproved.body()).path("data").path("status").asText());
        assertEquals(0, bd("20.00").compareTo(dec(
                "SELECT deduct_amount FROM biz_return_gift_deduct WHERE order_id = ? AND gift_line_id = ?",
                orderId, giftItemId)));
        assertEquals("DEDUCT_REFUND", jdbcTemplate.queryForObject(
                "SELECT last_mode FROM biz_return_gift_deduct WHERE order_id = ? AND gift_line_id = ?",
                String.class, orderId, giftItemId));
        Map<String, Object> debt = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_return_gift_debt WHERE order_id = ?", orderId);
        assertEquals(0, bd("10.00").compareTo((BigDecimal) debt.get("debt_amount")));
        assertEquals(0, bd("0.00").compareTo((BigDecimal) debt.get("paid_amount")));
        assertEquals("UNPAID", debt.get("status"));
        assertEquals("giftdebt:" + firstReturnId + ":" + giftItemId, debt.get("idempotent_key"));
        long debtId = ((Number) debt.get("id")).longValue();

        // 紧接着第二次部分退货：GiftDeduct_n 仍 20.00，D0=20.00 -> NewDeduct=0，不二次扣减
        HttpResponse<String> second = submitReturn(ownerToken, orderId, "RETURN_GOODS", "DEDUCT_REFUND", "[]",
                returnItemsJson(mainItemId, 1));
        assertEquals(200, second.statusCode(), second.body());
        JsonNode secondData = parse(second.body()).path("data");
        long secondReturnId = secondData.path("id").asLong();
        assertEquals(0, bd("0.00").compareTo(bd(secondData.path("giftDeductAmount").asText())));
        assertEquals(0, bd("10.00").compareTo(bd(secondData.path("actualRefundAmount").asText())));
        assertEquals(0, bd("0.00").compareTo(bd(secondData.path("giftDebtAmount").asText())));
        HttpResponse<String> secondApproved = approveReturn(adminToken, secondReturnId);
        assertEquals(200, secondApproved.statusCode(), secondApproved.body());
        assertEquals(0, bd("20.00").compareTo(dec(
                "SELECT deduct_amount FROM biz_return_gift_deduct WHERE order_id = ? AND gift_line_id = ?",
                orderId, giftItemId)));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_return_gift_debt WHERE order_id = ?", orderId));
        assertEquals(0, bd("10.00").compareTo(dec(
                "SELECT debt_amount FROM biz_return_gift_debt WHERE id = ?", debtId)));

        // 后台赠品欠款管理：列表 + 财务手动标记 OFFSET/PAID（留操作人/审计信息）
        HttpResponse<String> list = get("/api/v1/admin/returns/gift-debts?status=UNPAID", financeToken);
        assertEquals(200, list.statusCode(), list.body());
        assertEquals(1, parse(list.body()).path("data").size());
        HttpResponse<String> settled = postJson("/api/v1/admin/returns/gift-debts/" + debtId + "/settle",
                "{\"status\":\"OFFSET\",\"offsetRef\":\"FIN-OFF-001\",\"remark\":\"财务冲抵\"}", financeToken);
        assertEquals(200, settled.statusCode(), settled.body());
        JsonNode settledData = parse(settled.body()).path("data");
        assertEquals("OFFSET", settledData.path("status").asText());
        assertEquals(0, bd("10.00").compareTo(bd(settledData.path("paidAmount").asText())));
        assertEquals("FIN-OFF-001", settledData.path("offsetRef").asText());
        assertEquals(FINANCE_USER, settledData.path("operatorId").asLong());
        assertEquals(FINANCE_USER, jdbcTemplate.queryForObject(
                "SELECT operator_id FROM biz_return_gift_debt WHERE id = ?", Long.class, debtId));
        // 重复标记幂等；改标其他终态 409
        HttpResponse<String> replay = postJson("/api/v1/admin/returns/gift-debts/" + debtId + "/settle",
                "{\"status\":\"OFFSET\",\"offsetRef\":\"FIN-OFF-001\"}", financeToken);
        assertEquals(200, replay.statusCode(), replay.body());
        HttpResponse<String> conflict = postJson("/api/v1/admin/returns/gift-debts/" + debtId + "/settle",
                "{\"status\":\"PAID\"}", financeToken);
        assertEquals(409, conflict.statusCode(), conflict.body());
        assertEquals("RETURN_409_001", parse(conflict.body()).path("code").asText());
    }

    @Test
    void zeroActualRefundCompletesDirectlyWithoutCallingPaymentChannel() throws Exception {
        seedCreditBase();
        createAdminUser();
        seedGiftStock(GIFT_SKU, "20.00");
        seedPromoRule(9484L, "BUY_X_GIFT_Y", SKU, GIFT_SKU, 10, null, 1, 0, null);
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        long orderId = createPaidOrderViaWechat(ownerToken, 10, "WECHAT_JSAPI");
        long mainItemId = orderItemId(orderId, "NORMAL");
        long giftItemId = orderItemId(orderId, "GIFT");

        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", "DEDUCT_REFUND",
                evidenceJson("https://example.com/damage-1.jpg"), returnItemsJson(mainItemId, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        JsonNode data = parse(submitted.body()).path("data");
        long returnId = data.path("id").asLong();
        assertEquals(0, bd("0.00").compareTo(bd(data.path("actualRefundAmount").asText())));
        assertEquals(0, bd("10.00").compareTo(bd(data.path("giftDebtAmount").asText())));

        HttpResponse<String> approved = approveReturn(adminToken, returnId);
        assertEquals(200, approved.statusCode(), approved.body());
        JsonNode approvedData = parse(approved.body()).path("data");
        assertEquals("COMPLETED", approvedData.path("status").asText(), "ActualRefund==0 直接完成");
        assertTrue(approvedData.path("refundType").isNull());
        assertEquals(0, count("SELECT COUNT(*) FROM biz_refund_record WHERE order_id = ?", orderId));
        assertEquals(0, PaymentTestEnvironment.wireMock()
                .findAll(com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor(
                        com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching("/v3/refund/.*"))).size());
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
        assertEquals(0, bd("0.00").compareTo(dec("SELECT refunded_amount FROM biz_order WHERE id = ?", orderId)));
        assertEquals(0, bd("10.00").compareTo(dec(
                "SELECT debt_amount FROM biz_return_gift_debt WHERE order_id = ? AND gift_line_id = ?",
                orderId, giftItemId)));
        assertEquals(1, TestOrderReturnCompletedHookRecorder.events().size());
        assertEquals(0, bd("10.00").compareTo(
                TestOrderReturnCompletedHookRecorder.events().get(0).returnMainAmount()));
        assertEquals(false, TestOrderReturnCompletedHookRecorder.events().get(0).fullOrderReturn());
    }
}
