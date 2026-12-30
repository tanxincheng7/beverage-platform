package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.net.http.HttpResponse;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.order.service.OrderMaintenanceService;

/**
 * M4 红队 MAJOR：autoReceiveExpiredOrders 分批 + 每单独立短事务——批量超过 1 条时其中 1 条已变更状态
 * 不会拖垮其余到期单自动收货，重复执行幂等。
 */
class OrderAutoReceiveBatchIntegrationTest extends OrderIntegrationTestSupport {

    @Autowired
    private OrderMaintenanceService orderMaintenanceService;

    @Test
    void autoReceiveProcessesMultipleExpiredOrdersAndSkipsAlreadyChangedOne() throws Exception {
        seedWarehouse(WH_DEFAULT, "默认总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        createUser(9681, "13900009681", "下单老板", null);
        createOwnedStore(9301, 9681, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedOrderProduct(8500, "自动收货饮料", bd("10.00"), 1);
        seedStock(WH_DEFAULT, 8500, 10, 0, 10, 0);
        String token = loginAndGetToken("13900009681");

        long order1 = createOrder(token);
        long order2 = createOrder(token);
        long order3 = createOrder(token);
        jdbcTemplate.update("""
                UPDATE biz_order SET status = 'SHIPPED', auto_receive_at = DATE_SUB(NOW(), INTERVAL 5 MINUTE)
                 WHERE id IN (?, ?)
                """, order1, order2);
        // 第 3 条到期单已被其他流程变更状态（不再 SHIPPED），不得拖垮其余到期单自动收货
        jdbcTemplate.update("""
                UPDATE biz_order SET status = 'RECEIVED', auto_receive_at = DATE_SUB(NOW(), INTERVAL 5 MINUTE),
                       received_time = NOW()
                 WHERE id = ?
                """, order3);
        int order1VersionBefore = jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, order1);

        assertEquals(2, orderMaintenanceService.autoReceiveExpiredOrders(LocalDateTime.now()));
        assertEquals("RECEIVED", statusOf(order1));
        assertEquals("RECEIVED", statusOf(order2));
        assertEquals(order1VersionBefore + 1, jdbcTemplate.queryForObject(
                "SELECT version FROM biz_order WHERE id = ?", Integer.class, order1));
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT received_time FROM biz_order WHERE id = ?", LocalDateTime.class, order1));
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT received_time FROM biz_order WHERE id = ?", LocalDateTime.class, order2));
        assertEquals("RECEIVED", statusOf(order3));

        // 再次执行：无到期 SHIPPED 单，幂等返回 0
        assertEquals(0, orderMaintenanceService.autoReceiveExpiredOrders(LocalDateTime.now()));
    }

    private String statusOf(long orderId) {
        return jdbcTemplate.queryForObject("SELECT status FROM biz_order WHERE id = ?", String.class, orderId);
    }

    private long createOrder(String token) throws Exception {
        HttpResponse<String> resp = postJson("/api/v1/store/orders",
                orderJson(itemsJson(8500, 1), "OWN_DELIVERY", "WECHAT_JSAPI", null, null), token);
        assertEquals(200, resp.statusCode(), resp.body());
        return parse(resp.body()).path("data").path("id").asLong();
    }
}
