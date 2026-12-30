package com.beverage.platform;

import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.order.service.OrderMaintenanceService;
import com.beverage.platform.testsupport.PaymentTestEnvironment;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 4：线下对公回单全流程 + 权限 + IDOR：
 * 门店 A 不能给门店 B 订单传回单（403）；待核销单不被 cancelExpiredOrders 误关；
 * 非财务角色（ADMIN/WAREHOUSE/STORE_OWNER）审批 403；财务驳回 → 重提 → 财务通过 → PAID_WAIT_PICK（重复通过幂等）；
 * 已核销禁止再驳回（PAY_409_005）与自助秒退（ORDER_409_003）。
 */
class PaymentOfflineTransferIntegrationTest extends PaymentIntegrationTestSupport {

    private static final long OWNER_B = 9682;
    private static final long STORE_B = 9302;
    private static final long ADMIN_USER = 9686;
    private static final long FINANCE_USER = 9687;

    @Autowired
    private OrderMaintenanceService orderMaintenanceService;

    private String offlineJson(long orderId, String bankRemark, String... receipts) {
        String urls = Arrays.stream(receipts).map(r -> "\"" + r + "\"").collect(Collectors.joining(","));
        return "{\"orderId\":" + orderId + ",\"receiptUrls\":[" + urls + "],"
                + "\"payerAccountName\":\"杭州测试商贸有限公司\",\"payerAccountNo\":\"6222020202021234\","
                + "\"paidOfflineTime\":\"2026-12-30 10:00:00\",\"bankRemark\":\"" + bankRemark + "\"}";
    }

    @Test
    void offlineTransferFullFlowPermissionsIdorTimeoutAndResubmit() throws Exception {
        seedPaymentBase();
        createUser(OWNER_B, "13900009682", "门店老板B", null);
        createOwnedStore(STORE_B, OWNER_B, "APPROVED", "330000", "330100", "STANDARD", 1);
        createUser(ADMIN_USER, "13900009686", "后台管理员", null, "ADMIN");
        createUser(FINANCE_USER, "13900009687", "财务专员", null, "FINANCE");
        String ownerToken = loginAndGetToken("13900009681");
        String ownerBToken = loginAndGetToken("13900009682");
        String adminToken = loginAndGetToken("13900009686");
        String financeToken = loginAndGetToken("13900009687");
        String whToken = loginAndGetToken("13900009680");

        long orderId = createStoreOrder(ownerToken, 2, "OFFLINE_TRANSFER");
        String orderNo = orderNoOf(orderId);

        // IDOR：门店 B 不能给门店 A 的订单传回单
        HttpResponse<String> idor = postJson("/api/v1/store/payments/offline-transfer",
                offlineJson(orderId, "冒名回单", "oss/pay/forged.jpg"), ownerBToken);
        assertEquals(403, idor.statusCode(), idor.body());
        assertEquals("ORDER_403_001", parse(idor.body()).path("code").asText());
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM biz_payment_record", Integer.class));

        // 非 OFFLINE_TRANSFER 订单不可提交对公回单
        long onlineOrderId = createStoreOrder(ownerToken, 1, "WECHAT_JSAPI");
        HttpResponse<String> wrongChannel = postJson("/api/v1/store/payments/offline-transfer",
                offlineJson(onlineOrderId, "线上单", "oss/pay/wrong.jpg"), ownerToken);
        assertEquals(422, wrongChannel.statusCode(), wrongChannel.body());
        assertEquals("PAY_422_001", parse(wrongChannel.body()).path("code").asText());

        // 门店 A 上传回单 → PAYING + WAIT_VERIFY，订单 offline_verify_status = WAIT_VERIFY
        HttpResponse<String> submitted = postJson("/api/v1/store/payments/offline-transfer",
                offlineJson(orderId, "流水尾号8899", "oss/pay/receipt-1.jpg", "oss/pay/receipt-2.jpg"), ownerToken);
        assertEquals(200, submitted.statusCode(), submitted.body());
        JsonNode submitData = parse(submitted.body()).path("data");
        long paymentId = submitData.path("id").asLong();
        assertEquals("OFFLINE_TRANSFER", submitData.path("channel").asText());
        assertEquals("PAYING", submitData.path("status").asText());
        assertEquals("WAIT_VERIFY", submitData.path("offlineVerifyStatus").asText());
        assertEquals("20.00", submitData.path("amount").asText());
        assertEquals("流水尾号8899", submitData.path("bankRemark").asText());
        assertEquals("6222********1234", submitData.path("payerAccountNoMask").asText());
        assertEquals(2, submitData.path("receiptUrls").size());
        assertEquals("杭州测试商贸有限公司", submitData.path("payerAccountName").asText());
        assertTrue(submitData.path("verifyBy").isNull());
        Map<String, Object> payRow = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_payment_record WHERE id = ?", paymentId);
        assertEquals("pay:" + orderNo + ":OFFLINE_TRANSFER:1", payRow.get("idempotent_key"));
        Map<String, Object> orderRow = jdbcTemplate.queryForMap(
                "SELECT status, offline_verify_status FROM biz_order WHERE id = ?", orderId);
        assertEquals("WAIT_PAY", orderRow.get("status"));
        assertEquals("WAIT_VERIFY", orderRow.get("offline_verify_status"));

        // 待核销单不被超时关单误关：now+2 天后在线未支付单 order2 被正常超时关单（返回 1），
        // 对公 WAIT_VERIFY 的 order1 保持 WAIT_PAY 且锁定库存不释放（锁定量 = 2）
        assertEquals(1, orderMaintenanceService.cancelExpiredOrders(LocalDateTime.now().plusDays(2)));
        assertEquals("WAIT_PAY", orderStatus(orderId));
        assertEquals("WAIT_VERIFY", jdbcTemplate.queryForObject(
                "SELECT offline_verify_status FROM biz_order WHERE id = ?", String.class, orderId));
        assertEquals("CANCELLED", orderStatus(onlineOrderId));
        assertEquals(2, intField(stockRow(WH_DEFAULT, SKU), "locked_qty"));

        // 待核销期间禁止发起线上支付（防双渠道重复付款）与主动取消（防凭证核销死锁）
        HttpResponse<String> onlineWhileVerifying = postCreatePayment(ownerToken, orderId, "WECHAT_JSAPI");
        assertEquals(409, onlineWhileVerifying.statusCode(), onlineWhileVerifying.body());
        assertEquals("PAY_409_001", parse(onlineWhileVerifying.body()).path("code").asText());
        HttpResponse<String> cancelWhileVerifying = postEmpty(
                "/api/v1/store/orders/" + orderId + "/cancel", ownerToken);
        assertEquals(409, cancelWhileVerifying.statusCode(), cancelWhileVerifying.body());
        assertEquals("ORDER_409_001", parse(cancelWhileVerifying.body()).path("code").asText());
        assertEquals("WAIT_PAY", orderStatus(orderId));
        assertEquals("WAIT_VERIFY", jdbcTemplate.queryForObject(
                "SELECT offline_verify_status FROM biz_order WHERE id = ?", String.class, orderId));
        assertEquals(2, intField(stockRow(WH_DEFAULT, SKU), "locked_qty"));
        assertEquals(1, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM biz_payment_record", Integer.class));

        // 反向防双渠道：订单已发起线上支付（PAYING，已拿到 prepay_id）时禁止再提交对公回单
        long dualOrder = createStoreOrder(ownerToken, 1, "OFFLINE_TRANSFER");
        stubWechatPayCreate("WECHAT_JSAPI", "wx_dual_channel_prepay");
        HttpResponse<String> dualOnline = postCreatePayment(ownerToken, dualOrder, "WECHAT_JSAPI");
        assertEquals(200, dualOnline.statusCode(), dualOnline.body());
        HttpResponse<String> offlineAfterOnline = postJson("/api/v1/store/payments/offline-transfer",
                offlineJson(dualOrder, "双渠道回单", "oss/pay/dual.jpg"), ownerToken);
        assertEquals(409, offlineAfterOnline.statusCode(), offlineAfterOnline.body());
        assertEquals("PAY_409_001", parse(offlineAfterOnline.body()).path("code").asText());
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_payment_record WHERE order_id = ?", Integer.class, dualOrder));
        assertEquals("WECHAT_JSAPI", jdbcTemplate.queryForObject(
                "SELECT channel FROM biz_payment_record WHERE order_id = ?", String.class, dualOrder));
        // 取消该未支付订单释放锁定库存，恢复后续断言基数（2 = order1 的锁定量）
        assertEquals(200, postEmpty("/api/v1/store/orders/" + dualOrder + "/cancel", ownerToken).statusCode());
        assertEquals(2, intField(stockRow(WH_DEFAULT, SKU), "locked_qty"));

        // 待核销期间重复提交 → 409 PAY_409_005
        HttpResponse<String> duplicate = postJson("/api/v1/store/payments/offline-transfer",
                offlineJson(orderId, "重复提交", "oss/pay/receipt-dup.jpg"), ownerToken);
        assertEquals(409, duplicate.statusCode(), duplicate.body());
        assertEquals("PAY_409_005", parse(duplicate.body()).path("code").asText());
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_payment_record WHERE order_id = ?", Integer.class, orderId));

        // 非财务角色（ADMIN / WAREHOUSE / STORE_OWNER）审批一律 403 AUTH_403_001
        for (String token : new String[] {adminToken, whToken, ownerToken}) {
            HttpResponse<String> approveDenied = postJson(
                    "/api/v1/admin/payments/" + paymentId + "/offline-approve", "{\"remark\":\"x\"}", token);
            assertEquals(403, approveDenied.statusCode(), approveDenied.body());
            assertEquals("AUTH_403_001", parse(approveDenied.body()).path("code").asText());
            HttpResponse<String> rejectDenied = postJson(
                    "/api/v1/admin/payments/" + paymentId + "/offline-reject", "{\"remark\":\"x\"}", token);
            assertEquals(403, rejectDenied.statusCode(), rejectDenied.body());
            assertEquals("AUTH_403_001", parse(rejectDenied.body()).path("code").asText());
        }
        assertEquals("WAIT_VERIFY", jdbcTemplate.queryForObject(
                "SELECT offline_verify_status FROM biz_payment_record WHERE id = ?", String.class, paymentId));

        // 财务驳回：驳回原因必填
        HttpResponse<String> missingRemark = postJson(
                "/api/v1/admin/payments/" + paymentId + "/offline-reject", "{}", financeToken);
        assertEquals(400, missingRemark.statusCode(), missingRemark.body());
        assertEquals("COMMON_400_001", parse(missingRemark.body()).path("code").asText());

        HttpResponse<String> rejected = postJson("/api/v1/admin/payments/" + paymentId + "/offline-reject",
                "{\"remark\":\"回单金额与订单不符\"}", financeToken);
        assertEquals(200, rejected.statusCode(), rejected.body());
        JsonNode rejectedData = parse(rejected.body()).path("data");
        assertEquals("REJECTED", rejectedData.path("offlineVerifyStatus").asText());
        assertEquals("FAILED", rejectedData.path("status").asText());
        assertEquals(FINANCE_USER, rejectedData.path("verifyBy").asLong());
        assertEquals("回单金额与订单不符", rejectedData.path("verifyRemark").asText());
        assertEquals("REJECTED", jdbcTemplate.queryForObject(
                "SELECT offline_verify_status FROM biz_order WHERE id = ?", String.class, orderId));
        assertEquals("WAIT_PAY", orderStatus(orderId));

        // 已驳回：再次驳回或直接通过 → 409 PAY_409_005
        HttpResponse<String> rejectAgain = postJson("/api/v1/admin/payments/" + paymentId + "/offline-reject",
                "{\"remark\":\"再次驳回\"}", financeToken);
        assertEquals(409, rejectAgain.statusCode(), rejectAgain.body());
        assertEquals("PAY_409_005", parse(rejectAgain.body()).path("code").asText());
        HttpResponse<String> approveRejected = postJson("/api/v1/admin/payments/" + paymentId + "/offline-approve",
                "{\"remark\":\"x\"}", financeToken);
        assertEquals(409, approveRejected.statusCode(), approveRejected.body());
        assertEquals("PAY_409_005", parse(approveRejected.body()).path("code").asText());

        // 门店重新提交回单：复用同一支付单，恢复 WAIT_VERIFY/PAYING，清空审核信息
        HttpResponse<String> resubmitted = postJson("/api/v1/store/payments/offline-transfer",
                offlineJson(orderId, "重新上传-流水尾号9900", "oss/pay/receipt-3.jpg"), ownerToken);
        assertEquals(200, resubmitted.statusCode(), resubmitted.body());
        JsonNode resubmitData = parse(resubmitted.body()).path("data");
        assertEquals(paymentId, resubmitData.path("id").asLong());
        assertEquals("PAYING", resubmitData.path("status").asText());
        assertEquals("WAIT_VERIFY", resubmitData.path("offlineVerifyStatus").asText());
        assertEquals("重新上传-流水尾号9900", resubmitData.path("bankRemark").asText());
        assertEquals(1, resubmitData.path("receiptUrls").size());
        assertTrue(resubmitData.path("verifyBy").isNull());
        assertTrue(resubmitData.path("verifyRemark").isNull());
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_payment_record WHERE order_id = ?", Integer.class, orderId));
        assertEquals("WAIT_VERIFY", jdbcTemplate.queryForObject(
                "SELECT offline_verify_status FROM biz_order WHERE id = ?", String.class, orderId));

        // 财务通过 → 支付单 VERIFIED/SUCCESS；订单 PAID_WAIT_PICK，记录核销人/时间，更新 last_order_at
        HttpResponse<String> approved = postJson("/api/v1/admin/payments/" + paymentId + "/offline-approve",
                "{\"remark\":\"已核对银行入账\"}", financeToken);
        assertEquals(200, approved.statusCode(), approved.body());
        JsonNode approvedData = parse(approved.body()).path("data");
        assertEquals("VERIFIED", approvedData.path("offlineVerifyStatus").asText());
        assertEquals("SUCCESS", approvedData.path("status").asText());
        assertEquals(FINANCE_USER, approvedData.path("verifyBy").asLong());
        assertEquals("已核对银行入账", approvedData.path("verifyRemark").asText());
        String verifyTime = approvedData.path("verifyTime").asText();
        assertTrue(!verifyTime.isBlank() && !"null".equals(verifyTime));

        Map<String, Object> orderAfter = jdbcTemplate.queryForMap(
                "SELECT status, offline_verify_status, offline_verify_by, offline_verify_time, paid_amount, pay_time "
                        + "FROM biz_order WHERE id = ?", orderId);
        assertEquals("PAID_WAIT_PICK", orderAfter.get("status"));
        assertEquals("VERIFIED", orderAfter.get("offline_verify_status"));
        assertEquals(FINANCE_USER, ((Number) orderAfter.get("offline_verify_by")).longValue());
        assertNotNull(orderAfter.get("offline_verify_time"));
        assertEquals(0, bd("20.00").compareTo((BigDecimal) orderAfter.get("paid_amount")));
        assertNotNull(orderAfter.get("pay_time"));
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT last_order_at FROM biz_store WHERE id = ?", LocalDateTime.class, STORE));
        assertEquals(2, intField(stockRow(WH_DEFAULT, SKU), "locked_qty"));
        // 已核销后 PAID_WAIT_PICK 阶段：门店自助秒退 → 409 ORDER_409_003
        HttpResponse<String> instantCancel = postEmpty("/api/v1/store/orders/" + orderId + "/cancel", ownerToken);
        assertEquals(409, instantCancel.statusCode(), instantCancel.body());
        assertEquals("ORDER_409_003", parse(instantCancel.body()).path("code").asText());
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));

        // 订单进入 PICKING 后财务重复通过：仍幂等返回 200 当前记录（不调用订单回写、不改 verifyTime/订单 version）
        HttpResponse<String> picking = postEmpty("/api/v1/admin/orders/" + orderId + "/start-picking", whToken);
        assertEquals(200, picking.statusCode(), picking.body());
        assertEquals("PICKING", orderStatus(orderId));
        int orderVersion = jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, orderId);
        HttpResponse<String> approveAgain = postJson("/api/v1/admin/payments/" + paymentId + "/offline-approve",
                "{\"remark\":\"重复通过不应覆盖\"}", financeToken);
        assertEquals(200, approveAgain.statusCode(), approveAgain.body());
        JsonNode againData = parse(approveAgain.body()).path("data");
        assertEquals("VERIFIED", againData.path("offlineVerifyStatus").asText());
        assertEquals(verifyTime, againData.path("verifyTime").asText());
        assertEquals("已核对银行入账", againData.path("verifyRemark").asText());
        assertEquals(orderVersion, jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, orderId));
        assertEquals("PICKING", orderStatus(orderId));

        // 已核销后：财务再驳回 → 409 PAY_409_005
        HttpResponse<String> rejectAfterVerified = postJson(
                "/api/v1/admin/payments/" + paymentId + "/offline-reject", "{\"remark\":\"迟到驳回\"}", financeToken);
        assertEquals(409, rejectAfterVerified.statusCode(), rejectAfterVerified.body());
        assertEquals("PAY_409_005", parse(rejectAfterVerified.body()).path("code").asText());

        // 不存在的支付单 → 404 PAY_404_001
        HttpResponse<String> missing = postJson("/api/v1/admin/payments/999999999/offline-approve",
                "{\"remark\":\"x\"}", financeToken);
        assertEquals(404, missing.statusCode(), missing.body());
        assertEquals("PAY_404_001", parse(missing.body()).path("code").asText());
    }

    @Test
    void concurrentOnlinePayAndOfflineSubmitOnlyOneActivePaymentWins() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 1, "OFFLINE_TRANSFER");
        stubWechatPayCreate("WECHAT_JSAPI", "wx_vs_offline_prepay");
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(2);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        try {
            java.util.concurrent.Future<HttpResponse<String>> online = pool.submit(() -> {
                ready.countDown();
                start.await(10, java.util.concurrent.TimeUnit.SECONDS);
                return postCreatePayment(ownerToken, orderId, "WECHAT_JSAPI");
            });
            java.util.concurrent.Future<HttpResponse<String>> offline = pool.submit(() -> {
                ready.countDown();
                start.await(10, java.util.concurrent.TimeUnit.SECONDS);
                return postJson("/api/v1/store/payments/offline-transfer",
                        offlineJson(orderId, "并发回单", "oss/pay/concurrent.jpg"), ownerToken);
            });
            org.junit.jupiter.api.Assertions.assertTrue(ready.await(10, java.util.concurrent.TimeUnit.SECONDS));
            start.countDown();
            HttpResponse<String> r1 = online.get(30, java.util.concurrent.TimeUnit.SECONDS);
            HttpResponse<String> r2 = offline.get(30, java.util.concurrent.TimeUnit.SECONDS);
            int success = (r1.statusCode() == 200 ? 1 : 0) + (r2.statusCode() == 200 ? 1 : 0);
            assertEquals(1, success, "线上发起与对公回单并发仅允许一方成功: " + r1.body() + " / " + r2.body());
            HttpResponse<String> loser = r1.statusCode() == 200 ? r2 : r1;
            assertEquals(409, loser.statusCode(), loser.body());
            assertEquals("PAY_409_001", parse(loser.body()).path("code").asText());
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_payment_record WHERE order_id = ?", Integer.class, orderId));
        String channel = jdbcTemplate.queryForObject(
                "SELECT channel FROM biz_payment_record WHERE order_id = ?", String.class, orderId);
        if ("OFFLINE_TRANSFER".equals(channel)) {
            assertEquals("WAIT_VERIFY", jdbcTemplate.queryForObject(
                    "SELECT offline_verify_status FROM biz_order WHERE id = ?", String.class, orderId));
        } else {
            assertEquals("WECHAT_JSAPI", channel);
            assertEquals("NOT_REQUIRED", jdbcTemplate.queryForObject(
                    "SELECT offline_verify_status FROM biz_order WHERE id = ?", String.class, orderId));
        }
    }

    @Test
    void timeoutCancelInvokesCloseHookAndStillSkipsWaitVerifyOfflineOrder() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        // 线上待支付单（已有 PAYING 支付单 + prepay）：超时关单后必须触发 closeOrder 钩子
        long onlineOrder = createStoreOrder(ownerToken, 1, "WECHAT_JSAPI");
        stubWechatPayCreate("WECHAT_JSAPI", "wx_timeout_prepay");
        JsonNode pay = createWechatPayment(ownerToken, onlineOrder, "WECHAT_JSAPI");
        String paymentNo = pay.path("paymentNo").asText();
        PaymentTestEnvironment.stubWechatPost(
                "/v3/pay/transactions/out-trade-no/" + paymentNo + "/close", 204, "");
        // 对公待核销单：必须继续被超时关单跳过
        long offlineOrder = createStoreOrder(ownerToken, 1, "OFFLINE_TRANSFER");
        HttpResponse<String> submitted = postJson("/api/v1/store/payments/offline-transfer",
                offlineJson(offlineOrder, "待核销", "oss/pay/timeout.jpg"), ownerToken);
        assertEquals(200, submitted.statusCode(), submitted.body());
        assertEquals(2, intField(stockRow(WH_DEFAULT, SKU), "locked_qty"));

        assertEquals(1, orderMaintenanceService.cancelExpiredOrders(LocalDateTime.now().plusDays(2)));
        assertEquals("CANCELLED", orderStatus(onlineOrder));
        assertEquals("WAIT_PAY", orderStatus(offlineOrder));
        assertEquals("WAIT_VERIFY", jdbcTemplate.queryForObject(
                "SELECT offline_verify_status FROM biz_order WHERE id = ?", String.class, offlineOrder));
        assertEquals(1, intField(stockRow(WH_DEFAULT, SKU), "locked_qty"));
        assertEquals(1, PaymentTestEnvironment.wireMock().findAll(postRequestedFor(
                urlPathEqualTo("/v3/pay/transactions/out-trade-no/" + paymentNo + "/close"))).size());
        assertEquals("WAIT_VERIFY", jdbcTemplate.queryForObject(
                "SELECT offline_verify_status FROM biz_payment_record WHERE order_id = ?", String.class, offlineOrder));
    }
}
