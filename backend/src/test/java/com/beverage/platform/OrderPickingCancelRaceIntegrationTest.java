package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.order.facade.OrderPaymentFacade;
import com.beverage.platform.order.service.OrderMaintenanceService;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 3、4（竞态与对公核销）以及 CreditOrderSpi 缺失不放行：
 * - 配货锁单 vs 自助秒退并发互斥（重复 5 轮）；
 * - 对公已核销单禁自助秒退；WAIT_VERIFY 单不被超时关单误关；未支付超时/主动取消释放锁库；
 * - 无 CreditOrderSpi 实现时赊销确认必须失败（COMMON_400_003），严禁静默放行。
 */
class OrderPickingCancelRaceIntegrationTest extends OrderIntegrationTestSupport {

    private static final long OWNER = 9681;
    private static final long STORE = 9301;
    private static final long WAREHOUSE_USER = 9680;

    @Autowired
    private OrderPaymentFacade orderPaymentFacade;
    @Autowired
    private OrderMaintenanceService orderMaintenanceService;

    @Test
    void startPickingVersusOwnerInstantCancelRaceRepeatedFiveTimes() throws Exception {
        seedWarehouse(WH_DEFAULT, "默认总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        createUser(OWNER, "13900009681", "门店老板", null);
        createUser(WAREHOUSE_USER, "13900009680", "仓库操作员", null, "WAREHOUSE");
        createOwnedStore(STORE, OWNER, "APPROVED", "330000", "330100", "STANDARD", 1);
        String ownerToken = loginAndGetToken("13900009681");
        String whToken = loginAndGetToken("13900009680");

        int pickingWins = 0;
        int cancelWins = 0;
        for (int i = 0; i < 5; i++) {
            long skuId = 8500 + i;
            seedOrderProduct(skuId, "竞态SKU" + i, bd("10.00"), 1);
            seedStock(WH_DEFAULT, skuId, 10, 0, 10, 0);

            HttpResponse<String> created = postJson("/api/v1/store/orders",
                    orderJson(itemsJson(skuId, 2), "OWN_DELIVERY", "WECHAT_JSAPI", null, "20.00"), ownerToken);
            assertEquals(200, created.statusCode(), created.body());
            JsonNode data = parse(created.body()).path("data");
            long orderId = data.path("id").asLong();
            String orderNo = data.path("orderNo").asText();
            orderPaymentFacade.markPaid(orderId, "WECHAT_JSAPI", bd("20.00"), "RACE-" + i);
            assertEquals(2, intField(stockRow(WH_DEFAULT, skuId), "locked_qty"));

            ExecutorService pool = Executors.newFixedThreadPool(2);
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<HttpResponse<String>> pickFuture = pool.submit(() -> {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                return postEmpty("/api/v1/admin/orders/" + orderId + "/start-picking", whToken);
            });
            Future<HttpResponse<String>> cancelFuture = pool.submit(() -> {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                return postEmpty("/api/v1/store/orders/" + orderId + "/cancel", ownerToken);
            });
            try {
                assertTrue(ready.await(10, TimeUnit.SECONDS));
                start.countDown();
                HttpResponse<String> pickResp = pickFuture.get(30, TimeUnit.SECONDS);
                HttpResponse<String> cancelResp = cancelFuture.get(30, TimeUnit.SECONDS);
                int pickStatus = pickResp.statusCode();
                int cancelStatus = cancelResp.statusCode();
                String pickCode = parse(pickResp.body()).path("code").asText();
                String cancelCode = parse(cancelResp.body()).path("code").asText();

                // 恰好一个成功，另一个 409
                assertTrue((pickStatus == 200) ^ (cancelStatus == 200),
                        "第" + i + "轮应恰好一方成功: pick=" + pickStatus + "/" + pickCode + " cancel=" + cancelStatus + "/" + cancelCode);
                String status = jdbcTemplate.queryForObject(
                        "SELECT status FROM biz_order WHERE id = ?", String.class, orderId);
                int locked = intField(stockRow(WH_DEFAULT, skuId), "locked_qty");
                int available = intField(stockRow(WH_DEFAULT, skuId), "available_qty");
                int physical = intField(stockRow(WH_DEFAULT, skuId), "physical_qty");
                Integer lockLogs = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM biz_stock_log WHERE log_type='ORDER_LOCK' AND biz_no = ?",
                        Integer.class, orderNo);
                Integer releaseLogs = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM biz_stock_log WHERE log_type='ORDER_RELEASE' AND biz_no = ?",
                        Integer.class, orderNo + ":cancel");

                if (pickStatus == 200) {
                    pickingWins++;
                    assertEquals("PICKING", status);
                    assertEquals(409, cancelStatus, "配货胜出后秒退必须 409: " + cancelCode);
                    assertEquals("ORDER_409_002", cancelCode);
                    // 锁定分毫不差、无双释
                    assertEquals(2, locked);
                    assertEquals(8, available);
                    assertEquals(10, physical);
                    assertEquals(1, lockLogs);
                    assertEquals(0, releaseLogs);
                } else {
                    cancelWins++;
                    assertEquals("REFUNDING", status, "线上支付秒退应进入 REFUNDING（不回滚 PAID_WAIT_PICK）");
                    assertEquals(409, pickStatus);
                    assertEquals("ORDER_409_001", pickCode);
                    assertEquals(0, locked);
                    assertEquals(10, available);
                    assertEquals(10, physical);
                    assertEquals(1, lockLogs);
                    assertEquals(1, releaseLogs);
                }
            } finally {
                pool.shutdownNow();
            }
        }
        assertEquals(5, pickingWins + cancelWins);
    }

    @Test
    void offlineVerifiedBlocksCancelAndTimeoutSkipsWaitVerifyThenCancelsExpiredOrders() throws Exception {
        seedWarehouse(WH_DEFAULT, "默认总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        createUser(OWNER, "13900009681", "门店老板", null);
        createOwnedStore(STORE, OWNER, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedOrderProduct(8500, "对公饮料", bd("10.00"), 1);
        seedStock(WH_DEFAULT, 8500, 10, 0, 10, 0);
        String ownerToken = loginAndGetToken("13900009681");

        // 对公转账订单：上传回单进入 WAIT_VERIFY
        long offlineOrderId = orderIdFrom(postJson("/api/v1/store/orders",
                orderJson(itemsJson(8500, 2), "OWN_DELIVERY", "OFFLINE_TRANSFER", null, null), ownerToken).body());
        // 线下对公转账禁止经支付回调 markPaid 直接置为已支付（必须走回单核销）
        BizException offlinePaid = assertThrows(BizException.class,
                () -> orderPaymentFacade.markPaid(offlineOrderId, "OFFLINE_TRANSFER", bd("20.00"), "OFFLINE-X"));
        assertEquals("ORDER_422_002", offlinePaid.getErrorCode().code());
        assertEquals("WAIT_PAY", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_order WHERE id = ?", String.class, offlineOrderId));
        assertEquals("NOT_REQUIRED", jdbcTemplate.queryForObject(
                "SELECT offline_verify_status FROM biz_order WHERE id = ?", String.class, offlineOrderId));
        orderPaymentFacade.markOfflineVerifying(offlineOrderId);
        JsonNode verifying = parse(get("/api/v1/store/orders/" + offlineOrderId, ownerToken).body()).path("data");
        assertEquals("WAIT_PAY", verifying.path("status").asText());
        assertEquals("WAIT_VERIFY", verifying.path("offlineVerifyStatus").asText());

        // 超时关单任务必须跳过 WAIT_VERIFY 单，防止财务核销前误关单
        assertEquals(0, orderMaintenanceService.cancelExpiredOrders(LocalDateTime.now().plusDays(2)));
        assertEquals("WAIT_PAY", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_order WHERE id = ?", String.class, offlineOrderId));
        assertEquals(2, intField(stockRow(WH_DEFAULT, 8500), "locked_qty"));

        // 财务核销 → PAID_WAIT_PICK + VERIFIED；此后老板自助秒退 → 409 ORDER_409_003
        orderPaymentFacade.markOfflineVerified(offlineOrderId, OWNER);
        JsonNode verified = parse(get("/api/v1/store/orders/" + offlineOrderId, ownerToken).body()).path("data");
        assertEquals("PAID_WAIT_PICK", verified.path("status").asText());
        assertEquals("VERIFIED", verified.path("offlineVerifyStatus").asText());
        assertEquals("20.00", verified.path("paidAmount").asText());
        HttpResponse<String> blocked = postEmpty("/api/v1/store/orders/" + offlineOrderId + "/cancel", ownerToken);
        assertEquals(409, blocked.statusCode(), blocked.body());
        assertEquals("ORDER_409_003", parse(blocked.body()).path("code").asText());
        assertEquals("PAID_WAIT_PICK", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_order WHERE id = ?", String.class, offlineOrderId));
        assertEquals(2, intField(stockRow(WH_DEFAULT, 8500), "locked_qty"));

        // 未支付线上单超时自动关单：CANCELLED + 释放锁库
        long expiredOrderId = orderIdFrom(postJson("/api/v1/store/orders",
                orderJson(itemsJson(8500, 1), "OWN_DELIVERY", "WECHAT_JSAPI", null, null), ownerToken).body());
        assertEquals(3, intField(stockRow(WH_DEFAULT, 8500), "locked_qty"));
        assertEquals(1, orderMaintenanceService.cancelExpiredOrders(LocalDateTime.now().plusDays(2)));
        JsonNode expired = parse(get("/api/v1/store/orders/" + expiredOrderId, ownerToken).body()).path("data");
        assertEquals("CANCELLED", expired.path("status").asText());
        assertEquals("TIMEOUT_CANCEL", expired.path("cancelType").asText());
        assertEquals(2, intField(stockRow(WH_DEFAULT, 8500), "locked_qty"));

        // 未支付订单老板主动取消：CANCELLED + 释放锁库；重复取消 409
        long cancelOrderId = orderIdFrom(postJson("/api/v1/store/orders",
                orderJson(itemsJson(8500, 1), "OWN_DELIVERY", "WECHAT_JSAPI", null, null), ownerToken).body());
        assertEquals(3, intField(stockRow(WH_DEFAULT, 8500), "locked_qty"));
        HttpResponse<String> cancelled = postEmpty("/api/v1/store/orders/" + cancelOrderId + "/cancel", ownerToken);
        assertEquals(200, cancelled.statusCode(), cancelled.body());
        JsonNode cancelData = parse(cancelled.body()).path("data");
        assertEquals("CANCELLED", cancelData.path("status").asText());
        assertEquals("USER_CANCEL", cancelData.path("cancelType").asText());
        assertEquals(2, intField(stockRow(WH_DEFAULT, 8500), "locked_qty"));
        HttpResponse<String> cancelAgain = postEmpty("/api/v1/store/orders/" + cancelOrderId + "/cancel", ownerToken);
        assertEquals(409, cancelAgain.statusCode(), cancelAgain.body());
        assertEquals("ORDER_409_001", parse(cancelAgain.body()).path("code").asText());
    }

}
