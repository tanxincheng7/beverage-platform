package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.beverage.platform.testsupport.PaymentTestEnvironment;

import tools.jackson.databind.JsonNode;

/**
 * Sprint 2 Task 2.2 售后退货集成测试支撑：复用 CreditIntegrationTestSupport（门店 9301 / OWNER 9681 /
 * 仓管 9680 / FINANCE 9686 / 预存与赊销种子），每用例自动清理退货/退款/订单/支付数据。
 */
public abstract class ReturnIntegrationTestSupport extends CreditIntegrationTestSupport {

    protected static final long ADMIN_USER = 9685;
    protected static final String ADMIN_PHONE = "13900009685";
    protected static final long GIFT_SKU = 8501;

    protected void createAdminUser() {
        createUser(ADMIN_USER, ADMIN_PHONE, "后台管理员", null, "ADMIN");
    }

    protected String adminToken() throws Exception {
        return loginAndGetToken(ADMIN_PHONE);
    }

    /** 门店下单（指定 SKU 与数量，可带运费模板） */
    protected long createStoreOrderWithSku(String ownerToken, long skuId, int qty, String payChannel,
                                           Long freightTemplateId) throws Exception {
        HttpResponse<String> created = postJson("/api/v1/store/orders",
                orderJson(itemsJson(skuId, qty), "OWN_DELIVERY", payChannel, freightTemplateId, null), ownerToken);
        assertEquals(200, created.statusCode(), created.body());
        return parse(created.body()).path("data").path("id").asLong();
    }

    /** 对公转账回单提交并财务核销 → 订单 PAID_WAIT_PICK + OFFLINE_TRANSFER/VERIFIED */
    protected long createOfflineVerifiedOrder(String ownerToken, String financeToken, long skuId, int qty)
            throws Exception {
        long orderId = createStoreOrderWithSku(ownerToken, skuId, qty, "OFFLINE_TRANSFER", null);
        HttpResponse<String> submitted = postJson("/api/v1/store/payments/offline-transfer",
                "{\"orderId\":" + orderId + ",\"receiptUrls\":[\"https://example.com/receipt.jpg\"],"
                        + "\"payerAccountName\":\"测试商贸有限公司\",\"payerAccountNo\":\"6222020202021234\","
                        + "\"paidOfflineTime\":\"2026-12-30 10:00:00\",\"bankRemark\":\"流水尾号1234\"}",
                ownerToken);
        assertEquals(200, submitted.statusCode(), submitted.body());
        long paymentId = parse(submitted.body()).path("data").path("id").asLong();
        HttpResponse<String> approved = postJson("/api/v1/admin/payments/" + paymentId + "/offline-approve",
                "{\"remark\":\"核对到账\"}", financeToken);
        assertEquals(200, approved.statusCode(), approved.body());
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));
        assertEquals("VERIFIED", jdbcTemplate.queryForObject(
                "SELECT offline_verify_status FROM biz_order WHERE id = ?", String.class, orderId));
        return orderId;
    }

    /** 仓库开始配货并出库（将订单推进到 SHIPPED，用于需要整箱退货的已出库场景） */
    protected void shipOrder(long orderId, String warehouseToken) throws Exception {
        HttpResponse<String> picking = postEmpty("/api/v1/admin/orders/" + orderId + "/start-picking",
                warehouseToken);
        assertEquals(200, picking.statusCode(), picking.body());
        HttpResponse<String> shipped = postJson("/api/v1/admin/orders/" + orderId + "/ship", "{}", warehouseToken);
        assertEquals(200, shipped.statusCode(), shipped.body());
        assertEquals("SHIPPED", orderStatus(orderId));
    }

    /** 直接落库订单夹具（用于精确金额/状态场景，不发起外部支付） */
    protected long seedReturnOrder(long orderId, String orderNo, String status, String settlementType,
                                   String payChannel, String offlineVerifyStatus, String goodsAmount,
                                   String freightAmount, String totalAmount, String paidAmount) {
        jdbcTemplate.update("""
                INSERT INTO biz_order
                    (id, order_no, source, store_id, user_id, warehouse_id, status, settlement_type, pay_channel,
                     offline_verify_status, freight_amount, goods_amount, total_amount, paid_amount,
                     refunded_amount, version, deleted)
                VALUES (?, ?, 'SELF', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0.00, 0, 0)
                """, orderId, orderNo, STORE, OWNER, WH_DEFAULT, status, settlementType, payChannel,
                offlineVerifyStatus, bd(freightAmount), bd(goodsAmount), bd(totalAmount), bd(paidAmount));
        return orderId;
    }

    protected long seedReturnOrderItem(long itemId, long orderId, String itemType, long skuId, String skuName,
                                       int qty, String unitPrice, String lineAmount, String giftRefPrice,
                                       Long giftRuleId) {
        jdbcTemplate.update("""
                INSERT INTO biz_order_item
                    (id, order_id, item_type, sku_id, sku_name, box_qty, qty, unit_price, line_amount,
                     gift_ref_price, gift_rule_id, refunded_qty)
                VALUES (?, ?, ?, ?, ?, 1, ?, ?, ?, ?, ?, 0)
                """, itemId, orderId, itemType, skuId, skuName, qty, bd(unitPrice), bd(lineAmount),
                giftRefPrice == null ? null : bd(giftRefPrice), giftRuleId);
        return itemId;
    }

    protected long orderItemId(long orderId, String itemType) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM biz_order_item WHERE order_id = ? AND item_type = ? ORDER BY id ASC LIMIT 1",
                Long.class, orderId, itemType);
    }

    protected String returnItemsJson(Object... orderItemIdQtyPairs) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < orderItemIdQtyPairs.length; i += 2) {
            if (i > 0) {
                sb.append(",");
            }
            sb.append("{\"orderItemId\":").append(orderItemIdQtyPairs[i])
                    .append(",\"qty\":").append(orderItemIdQtyPairs[i + 1]).append("}");
        }
        return sb.append("]").toString();
    }

    protected String evidenceJson(String... urls) {
        if (urls == null || urls.length == 0) {
            return "[]";
        }
        return "[" + java.util.Arrays.stream(urls).map(u -> "\"" + u + "\"").collect(Collectors.joining(",")) + "]";
    }

    protected String createReturnBody(long orderId, String returnType, String giftMode, String evidenceArrayJson,
                                      String itemsJson) {
        StringBuilder sb = new StringBuilder("{\"orderId\":").append(orderId)
                .append(",\"returnType\":\"").append(returnType).append("\"")
                .append(",\"reason\":\"测试售后\",\"description\":\"售后测试\"");
        if (giftMode != null) {
            sb.append(",\"giftRefundMode\":\"").append(giftMode).append("\"");
        }
        sb.append(",\"evidenceImages\":").append(evidenceArrayJson);
        sb.append(",\"items\":").append(itemsJson).append("}");
        return sb.toString();
    }

    protected HttpResponse<String> submitReturn(String token, long orderId, String returnType, String giftMode,
                                                String evidenceArrayJson, String itemsJson) throws Exception {
        return postJson("/api/v1/store/returns",
                createReturnBody(orderId, returnType, giftMode, evidenceArrayJson, itemsJson), token);
    }

    protected HttpResponse<String> approveReturn(String token, long returnId) throws Exception {
        return postJson("/api/v1/admin/returns/" + returnId + "/approve", "{\"remark\":\"审核通过\"}", token);
    }

    protected HttpResponse<String> rejectReturn(String token, long returnId, String reason) throws Exception {
        return postJson("/api/v1/admin/returns/" + returnId + "/reject",
                "{\"reason\":\"" + reason + "\"}", token);
    }

    protected HttpResponse<String> receiveReturn(String token, long returnId, Map<Long, String> disposals)
            throws Exception {
        String items = disposals.entrySet().stream()
                .map(e -> "{\"returnItemId\":" + e.getKey() + ",\"disposeType\":\"" + e.getValue() + "\"}")
                .collect(Collectors.joining(","));
        return postJson("/api/v1/admin/returns/" + returnId + "/receive", "{\"items\":[" + items + "]}", token);
    }

    protected HttpResponse<String> offlineSettle(String token, long returnId, String refundType, String voucherNo)
            throws Exception {
        StringBuilder sb = new StringBuilder("{\"refundType\":\"").append(refundType).append("\"");
        if (voucherNo != null) {
            sb.append(",\"manualRefundVoucherNo\":\"").append(voucherNo).append("\"");
        }
        sb.append(",\"remark\":\"财务结算\"}");
        return postJson("/api/v1/admin/returns/" + returnId + "/offline-settle", sb.toString(), token);
    }

    protected JsonNode detail(JsonNode body) {
        return body.path("data");
    }

    /** 投递微信退款成功回调（真实签名 + AES-256-GCM） */
    protected HttpResponse<String> deliverWechatRefundCallback(String paymentNo, String transactionId,
                                                               String outRefundNo, String refundId,
                                                               long totalCents, long refundCents)
            throws Exception {
        String resource = PaymentTestEnvironment.wechatRefundResourceJson(paymentNo, transactionId, outRefundNo,
                refundId, "SUCCESS", totalCents, refundCents);
        String body = PaymentTestEnvironment.encryptWechatEnvelope("REFUND.SUCCESS", "refund", resource,
                "abcdef123456");
        return postWechatNotify("/api/v1/payments/notify/wechat/refund", body);
    }

    protected void stubWechatRefundSuccess(String refundId, long totalCents, long refundCents) {
        String body = "{\"refund_id\":\"" + refundId + "\",\"status\":\"SUCCESS\","
                + "\"success_time\":\"2026-12-31T10:00:00+08:00\","
                + "\"amount\":{\"total\":" + totalCents + ",\"refund\":" + refundCents + "}}";
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200, body);
    }

    protected void stubWechatRefundProcessing(String refundId, long totalCents, long refundCents) {
        String body = "{\"refund_id\":\"" + refundId + "\",\"status\":\"PROCESSING\","
                + "\"amount\":{\"total\":" + totalCents + ",\"refund\":" + refundCents + "}}";
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200, body);
    }

    protected List<Map<String, Object>> returnItems(long returnId) {
        return jdbcTemplate.queryForList(
                "SELECT * FROM biz_return_item WHERE return_id = ? ORDER BY id ASC", returnId);
    }
}
