package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.beverage.platform.testsupport.TestOrderReturnCompletedHookRecorder;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 5（四路分流）：赊销未结清冲抵账单释放额度 / 已结清自动入预存（无负欠款）；
 * 对公已核销 PAID_WAIT_PICK 单禁止自助秒退 → 售后 PREPAY（幂等）或 MANUAL_REFUND（回单号必填，非财务 403）。
 */
class ReturnFourRoutesIntegrationTest extends ReturnIntegrationTestSupport {

    @Test
    void creditUnsettledReturnOffsetsBillAndReleasesCredit() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        long accountId = 9011;
        seedCreditAccount(accountId, STORE, "500.00", "100.00", "0.00", "NORMAL", 0, 0);
        seedBill(8201L, accountId, STORE, "2026-12", LocalDate.of(2027, 1, 15),
                "100.00", "0.00", "100.00", "WAIT_REPAYMENT");
        long orderId = 76011L;
        seedReturnOrder(orderId, "ORD-CR-76011", "RECEIVED", "CREDIT", "CREDIT", "NOT_REQUIRED",
                "100.00", "0.00", "100.00", "100.00");
        seedReturnOrderItem(82111L, orderId, "NORMAL", SKU, "赊销饮料", 10, "10.00", "100.00", null, null);
        seedBillOrder(91111L, 8201L, orderId, STORE, "100.00");

        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "RETURN_GOODS", null, "[]",
                returnItemsJson(82111L, 3));
        assertEquals(200, submitted.statusCode(), submitted.body());
        long returnId = parse(submitted.body()).path("data").path("id").asLong();
        assertEquals(0, bd("30.00").compareTo(bd(parse(submitted.body()).path("data")
                .path("actualRefundAmount").asText())));

        HttpResponse<String> approved = approveReturn(adminToken, returnId);
        assertEquals(200, approved.statusCode(), approved.body());
        JsonNode data = parse(approved.body()).path("data");
        assertEquals("APPROVED", data.path("status").asText(), "RETURN_GOODS 审核通过等待仓库收货");

        // 仓库收货后（整箱退货需先入库）进入赊销冲抵并直接 COMPLETED
        long returnItemId = data.path("items").get(0).path("id").asLong();
        HttpResponse<String> received = receiveReturn(loginAndGetToken("13900009680"), returnId,
                Map.of(returnItemId, "GOOD_STOCK"));
        assertEquals(200, received.statusCode(), received.body());
        JsonNode receivedData = parse(received.body()).path("data");
        assertEquals("COMPLETED", receivedData.path("status").asText());
        assertEquals("CREDIT_RELEASE", receivedData.path("refundType").asText());

        assertMoney("-30.00", dec("SELECT change_amount FROM biz_credit_ledger WHERE idempotent_key = ? "
                + "AND biz_type = 'CREDIT_RETURN_OFFSET'", "credit:return:" + returnId));
        assertEquals(0, bd("70.00").compareTo(dec("SELECT total_amount FROM biz_credit_bill WHERE id = 8201")));
        assertEquals(0, bd("70.00").compareTo(dec("SELECT unpaid_amount FROM biz_credit_bill WHERE id = 8201")));
        assertEquals(0, bd("70.00").compareTo(dec("SELECT used_amount FROM biz_credit_account WHERE id = ?",
                accountId)));
        assertEquals(0, bd("430.00").compareTo(dec("SELECT available_amount FROM biz_credit_account WHERE id = ?",
                accountId)));
        assertMoney("30.00", dec("SELECT refunded_amount FROM biz_order WHERE id = ?", orderId));
        assertEquals("RECEIVED", orderStatus(orderId), "部分退货保留原履约状态，绝不改 REFUNDED");
        assertEquals(0, count("SELECT COUNT(*) FROM biz_prepay_ledger"));
        assertEquals(1, TestOrderReturnCompletedHookRecorder.events().size());
        assertEquals(false, TestOrderReturnCompletedHookRecorder.events().get(0).fullOrderReturn());
    }

    @Test
    void creditSettledReturnTransfersFullAmountToPrepay() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        long accountId = 9012;
        seedCreditAccount(accountId, STORE, "500.00", "0.00", "0.00", "NORMAL", 0, 0);
        seedBill(8202L, accountId, STORE, "2026-11", LocalDate.of(2026, 12, 15),
                "100.00", "100.00", "0.00", "SETTLED");
        long orderId = 76012L;
        seedReturnOrder(orderId, "ORD-CR-76012", "RECEIVED", "CREDIT", "CREDIT", "NOT_REQUIRED",
                "100.00", "0.00", "100.00", "100.00");
        seedReturnOrderItem(82112L, orderId, "NORMAL", SKU, "赊销饮料", 10, "10.00", "100.00", null, null);
        seedBillOrder(91112L, 8202L, orderId, STORE, "100.00");

        // 破损仅退款（DAMAGE_REFUND）审批通过即结算：账单已结清 → 全额入预存
        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/damage-cr.jpg"), returnItemsJson(82112L, 3));
        assertEquals(200, submitted.statusCode(), submitted.body());
        long returnId = parse(submitted.body()).path("data").path("id").asLong();
        HttpResponse<String> approved = approveReturn(adminToken, returnId);
        assertEquals(200, approved.statusCode(), approved.body());
        JsonNode data = parse(approved.body()).path("data");
        assertEquals("COMPLETED", data.path("status").asText());
        assertEquals("CREDIT_RELEASE", data.path("refundType").asText());

        assertMoney("30.00", dec("SELECT balance FROM biz_prepay_account WHERE store_id = ?", STORE));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_prepay_ledger WHERE idempotent_key = ? "
                + "AND biz_type = 'RECHARGE' AND change_amount = 30.00",
                "prepay:in:CREDIT_RETURN_OVERPAY:" + returnId));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE biz_type = 'CREDIT_RETURN_OFFSET'"));
        assertMoney("0.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", accountId));
        assertMoney("30.00", dec("SELECT refunded_amount FROM biz_order WHERE id = ?", orderId));
        assertEquals("RECEIVED", orderStatus(orderId));
    }

    @Test
    void creditUnshippedOrdersCannotSubmitAfterSale() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String[] statuses = {"PAID_WAIT_PICK", "PICKING"};
        long orderId = 76020L;
        long itemId = 82120L;
        for (String status : statuses) {
            seedReturnOrder(orderId, "ORD-CR-U-" + orderId, status, "CREDIT", "CREDIT", "NOT_REQUIRED",
                    "100.00", "0.00", "100.00", "100.00");
            seedReturnOrderItem(itemId, orderId, "NORMAL", SKU, "未出库赊销饮料", 10, "10.00", "100.00", null, null);
            HttpResponse<String> rejected = submitReturn(ownerToken, orderId, "RETURN_GOODS", null, "[]",
                    returnItemsJson(itemId, 1));
            assertEquals(409, rejected.statusCode(), rejected.body());
            assertEquals("RETURN_409_001", parse(rejected.body()).path("code").asText());
            orderId++;
            itemId++;
        }
        assertEquals(0, count("SELECT COUNT(*) FROM biz_return_order"));
    }

    @Test
    void offlineVerifiedOrderAfterSalePrepayIdempotentAndSelfCancelStillBlocked() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        String financeToken = financeToken();
        long orderId = createOfflineVerifiedOrder(ownerToken, financeToken, SKU, 2);
        long itemId = orderItemId(orderId, "NORMAL");

        // Sprint 1 铁律：对公已核销 PAID_WAIT_PICK 禁止自助秒退
        HttpResponse<String> cancel = postEmpty("/api/v1/store/orders/" + orderId + "/cancel", ownerToken);
        assertEquals(409, cancel.statusCode(), cancel.body());
        assertEquals("ORDER_409_003", parse(cancel.body()).path("code").asText());

        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/damage-off.jpg"), returnItemsJson(itemId, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        long returnId = parse(submitted.body()).path("data").path("id").asLong();
        assertEquals(0, bd("10.00").compareTo(bd(parse(submitted.body()).path("data")
                .path("actualRefundAmount").asText())));

        HttpResponse<String> approved = approveReturn(adminToken, returnId);
        assertEquals(200, approved.statusCode(), approved.body());
        assertEquals("APPROVED", parse(approved.body()).path("data").path("status").asText(),
                "对公已核销单等待财务选择 PREPAY/MANUAL_REFUND");

        // 非财务角色（普通 ADMIN / WAREHOUSE）不能执行财务打款 → 403 AUTH_403_001
        HttpResponse<String> adminSettle = offlineSettle(adminToken, returnId, "PREPAY", null);
        assertEquals(403, adminSettle.statusCode(), adminSettle.body());
        assertEquals("AUTH_403_001", parse(adminSettle.body()).path("code").asText());
        HttpResponse<String> whSettle = offlineSettle(loginAndGetToken("13900009680"), returnId, "PREPAY", null);
        assertEquals(403, whSettle.statusCode(), whSettle.body());

        HttpResponse<String> settled = offlineSettle(financeToken, returnId, "PREPAY", null);
        assertEquals(200, settled.statusCode(), settled.body());
        JsonNode data = parse(settled.body()).path("data");
        assertEquals("COMPLETED", data.path("status").asText());
        assertEquals("PREPAY", data.path("refundType").asText());
        assertMoney("10.00", dec("SELECT balance FROM biz_prepay_account WHERE store_id = ?", STORE));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_prepay_ledger WHERE idempotent_key = ? "
                + "AND biz_type = 'OFFLINE_VERIFY_REFUND' AND change_amount = 10.00",
                "prepay:in:OFFLINE_VERIFY_REFUND:" + returnId));
        assertMoney("10.00", dec("SELECT refunded_amount FROM biz_order WHERE id = ?", orderId));
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));

        // 幂等重复结算：不重复入预存/不重复触发钩子
        HttpResponse<String> replay = offlineSettle(financeToken, returnId, "PREPAY", null);
        assertEquals(200, replay.statusCode(), replay.body());
        assertMoney("10.00", dec("SELECT balance FROM biz_prepay_account WHERE store_id = ?", STORE));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_prepay_ledger WHERE idempotent_key = ?",
                "prepay:in:OFFLINE_VERIFY_REFUND:" + returnId));
        assertEquals(1, TestOrderReturnCompletedHookRecorder.events().size());
        // 对公已核销订单部分退款后仍禁止自助秒退（订单状态保持 PAID_WAIT_PICK 且 offline_verify VERIFIED）
        HttpResponse<String> cancelAgain = postEmpty("/api/v1/store/orders/" + orderId + "/cancel", ownerToken);
        assertEquals(409, cancelAgain.statusCode(), cancelAgain.body());
        assertEquals("ORDER_409_003", parse(cancelAgain.body()).path("code").asText());
    }

    @Test
    void offlineManualRefundRequiresVoucherAndCompletesAfterGoodsReceipt() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        String financeToken = financeToken();
        String whToken = loginAndGetToken("13900009680");
        long orderId = createOfflineVerifiedOrder(ownerToken, financeToken, SKU, 2);
        shipOrder(orderId, whToken);
        long itemId = orderItemId(orderId, "NORMAL");

        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "RETURN_GOODS", null, "[]",
                returnItemsJson(itemId, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        long returnId = parse(submitted.body()).path("data").path("id").asLong();
        HttpResponse<String> approved = approveReturn(adminToken, returnId);
        assertEquals(200, approved.statusCode(), approved.body());
        long returnItemId = parse(approved.body()).path("data").path("items").get(0).path("id").asLong();

        // 普通 ADMIN 不能执行仓库收货（矩阵 403）；WAREHOUSE 可以
        HttpResponse<String> adminReceive = receiveReturn(adminToken, returnId,
                Map.of(returnItemId, "GOOD_STOCK"));
        assertEquals(403, adminReceive.statusCode(), adminReceive.body());
        assertEquals("AUTH_403_001", parse(adminReceive.body()).path("code").asText());
        HttpResponse<String> received = receiveReturn(whToken, returnId, Map.of(returnItemId, "GOOD_STOCK"));
        assertEquals(200, received.statusCode(), received.body());
        assertEquals("GOODS_RECEIVED", parse(received.body()).path("data").path("status").asText());

        // MANUAL_REFUND 必须录入线下网银退款回单号
        HttpResponse<String> missingVoucher = offlineSettle(financeToken, returnId, "MANUAL_REFUND", null);
        assertEquals(400, missingVoucher.statusCode(), missingVoucher.body());
        assertEquals("COMMON_400_001", parse(missingVoucher.body()).path("code").asText());
        HttpResponse<String> settled = offlineSettle(financeToken, returnId, "MANUAL_REFUND", "BANK-20261231-001");
        assertEquals(200, settled.statusCode(), settled.body());
        JsonNode data = parse(settled.body()).path("data");
        assertEquals("COMPLETED", data.path("status").asText());
        assertEquals("MANUAL_REFUND", data.path("refundType").asText());
        assertEquals("BANK-20261231-001", data.path("manualRefundVoucherNo").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM biz_prepay_ledger"));
        assertMoney("10.00", dec("SELECT refunded_amount FROM biz_order WHERE id = ?", orderId));
        assertEquals("SHIPPED", orderStatus(orderId));
        assertEquals(1, TestOrderReturnCompletedHookRecorder.events().size());
    }
}
