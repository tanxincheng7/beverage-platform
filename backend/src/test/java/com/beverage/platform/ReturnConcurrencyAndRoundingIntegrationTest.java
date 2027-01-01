package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.beverage.platform.testsupport.TestOrderReturnCompletedHookRecorder;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 1/2：并发防超退（5 线程退 3 箱 → 恰 3 成功 2 笔 409 RETURN_409_002，撤回释放占用）
 * 与主品累计差分防舍入漂移（100.00 买 3 箱分 3 次退 1 箱 → 33.33/33.34/33.33，合计 100.00；
 * 前两次不退运费，第 3 次整单全退才退运费并推进 REFUNDED）。
 */
class ReturnConcurrencyAndRoundingIntegrationTest extends ReturnIntegrationTestSupport {

    @Test
    void concurrentReturnRequestsNeverExceedOrderedQtyAndWithdrawReleasesOccupancy() throws Exception {
        seedCreditBase();
        String ownerToken = loginAndGetToken("13900009681");
        String whToken = loginAndGetToken("13900009680");
        long orderId = createPaidOrderViaWechat(ownerToken, 10, "WECHAT_JSAPI");
        shipOrder(orderId, whToken);
        long itemId = orderItemId(orderId, "NORMAL");

        ExecutorService pool = Executors.newFixedThreadPool(5);
        CountDownLatch ready = new CountDownLatch(5);
        CountDownLatch start = new CountDownLatch(1);
        List<Long> successIds = new ArrayList<>();
        int success = 0;
        int rejected = 0;
        try {
            List<Future<HttpResponse<String>>> futures = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    return submitReturn(ownerToken, orderId, "RETURN_GOODS", null, "[]",
                            returnItemsJson(itemId, 3));
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            for (Future<HttpResponse<String>> future : futures) {
                HttpResponse<String> resp = future.get(30, TimeUnit.SECONDS);
                if (resp.statusCode() == 200) {
                    success++;
                    successIds.add(parse(resp.body()).path("data").path("id").asLong());
                } else {
                    assertEquals(409, resp.statusCode(), resp.body());
                    assertEquals("RETURN_409_002", parse(resp.body()).path("code").asText());
                    rejected++;
                }
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(3, success, "10 箱订单 5 线程各退 3 箱：恰好 3 笔成功占 9 箱");
        assertEquals(2, rejected);
        assertEquals(3, count("SELECT COUNT(*) FROM biz_return_order WHERE order_id = ? AND status = 'PENDING'",
                orderId));
        assertEquals(9, count("SELECT COALESCE(SUM(ri.qty), 0) FROM biz_return_item ri "
                + "JOIN biz_return_order r ON r.id = ri.return_id WHERE r.order_id = ? AND r.status = 'PENDING'",
                orderId));

        // 撤回一笔释放 3 箱后可再申请 3 箱
        long withdrawId = successIds.get(0);
        HttpResponse<String> cancelled = postEmpty("/api/v1/store/returns/" + withdrawId + "/cancel", ownerToken);
        assertEquals(200, cancelled.statusCode(), cancelled.body());
        assertEquals("CANCELLED", parse(cancelled.body()).path("data").path("status").asText());
        HttpResponse<String> again = submitReturn(ownerToken, orderId, "RETURN_GOODS", null, "[]",
                returnItemsJson(itemId, 3));
        assertEquals(200, again.statusCode(), again.body());
        assertEquals("PENDING", parse(again.body()).path("data").path("status").asText());
        assertEquals(9, count("SELECT COALESCE(SUM(ri.qty), 0) FROM biz_return_item ri "
                + "JOIN biz_return_order r ON r.id = ri.return_id WHERE r.order_id = ? AND r.status = 'PENDING'",
                orderId));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_return_order WHERE order_id = ? AND status = 'CANCELLED'",
                orderId));
        // 超过剩余 1 箱再申请 2 箱仍被拦截
        HttpResponse<String> over = submitReturn(ownerToken, orderId, "RETURN_GOODS", null, "[]",
                returnItemsJson(itemId, 2));
        assertEquals(409, over.statusCode(), over.body());
        assertEquals("RETURN_409_002", parse(over.body()).path("code").asText());
    }

    @Test
    void mainItemCumulativeDifferenceAvoidsRoundingDriftAndFreightOnlyOnFullReturn() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        String whToken = loginAndGetToken("13900009680");
        String financeToken = financeToken();

        long orderId = 76001L;
        long itemId = 82001L;
        seedReturnOrder(orderId, "ORD-ROUND-76001", "RECEIVED", "CASH", "OFFLINE_TRANSFER", "VERIFIED",
                "100.00", "10.00", "110.00", "110.00");
        seedReturnOrderItem(itemId, orderId, "NORMAL", SKU, "累计差分饮料", 3, "33.33", "100.00", null, null);

        BigDecimal[] expectedMain = {bd("33.33"), bd("33.34"), bd("33.33")};
        BigDecimal[] expectedFreight = {bd("0.00"), bd("0.00"), bd("10.00")};
        for (int round = 0; round < 3; round++) {
            HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "RETURN_GOODS", null, "[]",
                    returnItemsJson(itemId, 1));
            assertEquals(200, submitted.statusCode(), submitted.body());
            JsonNode data = parse(submitted.body()).path("data");
            long returnId = data.path("id").asLong();
            assertEquals(0, expectedMain[round].compareTo(bd(data.path("goodsRefundAmount").asText())),
                    "round " + round + " goodsRefund=" + data.path("goodsRefundAmount").asText());
            assertEquals(0, expectedFreight[round].compareTo(bd(data.path("freightRefundAmount").asText())));
            assertEquals(0, expectedMain[round].add(expectedFreight[round])
                    .compareTo(bd(data.path("actualRefundAmount").asText())));
            assertEquals(round == 2, data.path("wholeOrder").asBoolean());

            HttpResponse<String> approved = approveReturn(adminToken, returnId);
            assertEquals(200, approved.statusCode(), approved.body());
            assertEquals("APPROVED", parse(approved.body()).path("data").path("status").asText());

            JsonNode detail = parse(approved.body()).path("data");
            long returnItemId = detail.path("items").get(0).path("id").asLong();
            HttpResponse<String> received = receiveReturn(whToken, returnId, Map.of(returnItemId, "GOOD_STOCK"));
            assertEquals(200, received.statusCode(), received.body());
            assertEquals("GOODS_RECEIVED", parse(received.body()).path("data").path("status").asText());

            HttpResponse<String> settled = offlineSettle(financeToken, returnId, "MANUAL_REFUND",
                    "BANK-RD-" + (round + 1));
            assertEquals(200, settled.statusCode(), settled.body());
            JsonNode settledData = parse(settled.body()).path("data");
            assertEquals("COMPLETED", settledData.path("status").asText());
            assertEquals("MANUAL_REFUND", settledData.path("refundType").asText());
            assertTrue(!settledData.path("completeTime").isNull());
            assertEquals(0, expectedMain[round].compareTo(bd(settledData.path("goodsRefundAmount").asText())));
            assertEquals(0, expectedMain[round].compareTo(
                    dec("SELECT refund_amount FROM biz_return_item WHERE return_id = ?", returnId)));

            String orderStatus = jdbcTemplate.queryForObject(
                    "SELECT status FROM biz_order WHERE id = ?", String.class, orderId);
            if (round < 2) {
                assertEquals("RECEIVED", orderStatus, "部分退货不得将订单误改为 REFUNDED");
                assertEquals(0, count("SELECT COUNT(*) FROM biz_order WHERE id = ? AND cancel_type IS NOT NULL",
                        orderId));
            } else {
                assertEquals("REFUNDED", orderStatus, "第 3 次整单全退清才推进 REFUNDED");
                assertEquals("AFTER_SALE_REFUND", jdbcTemplate.queryForObject(
                        "SELECT cancel_type FROM biz_order WHERE id = ?", String.class, orderId));
                assertNotNull(jdbcTemplate.queryForObject(
                        "SELECT completed_time FROM biz_order WHERE id = ?", LocalDateTime.class, orderId));
            }
            BigDecimal cumulative = BigDecimal.ZERO;
            for (int k = 0; k <= round; k++) {
                cumulative = cumulative.add(expectedMain[k]).add(expectedFreight[k]);
            }
            assertEquals(0, cumulative.compareTo(dec("SELECT refunded_amount FROM biz_order WHERE id = ?", orderId)),
                    "round " + round + " 累计退款应精确");
        }
        // 主品累计精确 100.00；整单退 110.00；库存良品入库 +3
        assertEquals(0, bd("100.00").compareTo(dec(
                "SELECT SUM(refund_amount) FROM biz_return_item ri JOIN biz_return_order r ON r.id = ri.return_id "
                        + "WHERE r.order_id = ?", orderId)));
        assertEquals(0, bd("110.00").compareTo(dec(
                "SELECT refunded_amount FROM biz_order WHERE id = ?", orderId)));
        assertEquals(13, intField(stockRow(WH_DEFAULT, SKU), "physical_qty"));
        assertEquals(3, TestOrderReturnCompletedHookRecorder.events().size());
        List<com.beverage.platform.common.spi.OrderReturnCompletedEvent> events =
                TestOrderReturnCompletedHookRecorder.events();
        for (int i = 0; i < 3; i++) {
            assertEquals(0, expectedMain[i].compareTo(events.get(i).returnMainAmount()));
            assertEquals(0, bd("100.00").compareTo(events.get(i).orderMainPaidAmount()));
            assertEquals(i == 2, events.get(i).fullOrderReturn());
            assertNotNull(events.get(i).completedAt());
        }
        assertEquals(orderId, events.get(0).orderId());
    }
}
