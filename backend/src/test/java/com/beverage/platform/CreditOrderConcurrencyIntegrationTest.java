package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 2（并发防绕过）：5 线程同时确认同一授信账户下的超额赊销代下单——
 * 条件 UPDATE + 账户行锁保证恰好 2 单成功、3 单 CREDIT_409_003，额度永不为负，
 * 且不存在先 SELECT 后无条件 UPDATE 的超额穿透。
 */
class CreditOrderConcurrencyIntegrationTest extends CreditIntegrationTestSupport {

    private static final long SALESMAN = 9684;
    private static final long ACCOUNT_ID = 9002;

    @Test
    void concurrentConfirmNeverOverFreezesCredit() throws Exception {
        seedCreditBase();
        createUser(SALESMAN, "13900009684", "业务员", null, "SALESMAN");
        jdbcTemplate.update("UPDATE biz_store SET salesman_id = ? WHERE id = ?", SALESMAN, STORE);
        seedCreditAccount(ACCOUNT_ID, STORE, "50.00", "0.00", "0.00", "NORMAL", 0, 0);

        String ownerToken = loginAndGetToken("13900009681");
        String salesmanToken = loginAndGetToken("13900009684");
        List<Long> orderIds = new ArrayList<>();
        List<String> shareTokens = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            HttpResponse<String> created = postJson("/api/v1/sfa/orders/assisted",
                    "{\"storeId\":" + STORE + ",\"items\":[{\"skuId\":" + SKU + ",\"qty\":2}],"
                            + "\"deliveryType\":\"OWN_DELIVERY\",\"settlementType\":\"CREDIT\"}", salesmanToken);
            assertEquals(200, created.statusCode(), created.body());
            JsonNode data = parse(created.body()).path("data");
            orderIds.add(data.path("orderId").asLong());
            shareTokens.add(data.path("shareToken").asText());
        }

        ExecutorService pool = Executors.newFixedThreadPool(5);
        CountDownLatch ready = new CountDownLatch(5);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<HttpResponse<String>>> futures = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                final long orderId = orderIds.get(i);
                final String token = shareTokens.get(i);
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    return postJson("/api/v1/store/orders/" + orderId + "/confirm-credit",
                            "{\"shareToken\":\"" + token + "\"}", ownerToken);
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            int success = 0;
            int insufficient = 0;
            for (Future<HttpResponse<String>> future : futures) {
                HttpResponse<String> resp = future.get(30, TimeUnit.SECONDS);
                if (resp.statusCode() == 200) {
                    success++;
                    assertEquals("PAID_WAIT_PICK",
                            parse(resp.body()).path("data").path("status").asText());
                } else {
                    assertEquals(409, resp.statusCode(), resp.body());
                    assertEquals("CREDIT_409_003", parse(resp.body()).path("code").asText());
                    insufficient++;
                }
            }
            assertEquals(2, success, "50 额度下 5 单各 20 元恰好 2 单成功");
            assertEquals(3, insufficient);
        } finally {
            pool.shutdownNow();
        }

        assertMoney("40.00", dec("SELECT frozen_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertMoney("10.00", dec("SELECT available_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertMoney("0.00", dec("SELECT used_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID));
        assertEquals(2, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE account_id = ? AND biz_type = 'CREDIT_FREEZE'",
                ACCOUNT_ID));
        assertEquals(2, count("SELECT COUNT(*) FROM biz_order WHERE status = 'PAID_WAIT_PICK'"));
        assertEquals(3, count("SELECT COUNT(*) FROM biz_order WHERE status = 'WAIT_OWNER_CONFIRM'"));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_credit_account WHERE available_amount < 0"));
    }
}
