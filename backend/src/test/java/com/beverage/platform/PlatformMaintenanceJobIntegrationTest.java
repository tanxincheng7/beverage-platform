package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.job.scheduler.PlatformMaintenanceScheduler;
import com.beverage.platform.testsupport.PaymentTestEnvironment;

/**
 * M4 红队 BLOCKER：job 调度 relay（PlatformMaintenanceScheduler，GET_LOCK 多实例互斥）——
 * ① PENDING 退款单经调度方法自动拉起并由 WireMock 收敛 SUCCESS；
 * ② 超时未付单自动取消并释放锁定库存；
 * ③ GET_LOCK 被占用时跳过本轮，释放后恢复；全部调度入口均已正确装配。
 */
class PlatformMaintenanceJobIntegrationTest extends PaymentIntegrationTestSupport {

    @Autowired
    private PlatformMaintenanceScheduler scheduler;
    @Autowired
    private DataSource dataSource;

    @Test
    void scheduledRefundCompensationCompletesPendingRefundViaWireMock() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        String orderNo = orderNoOf(orderId);
        long paymentId = paymentIdOf(orderId);
        String outRefundNo = orderNo + ":cancel";
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"50300001\",\"status\":\"PROCESSING\",\"amount\":{\"total\":2000,\"refund\":2000}}");
        assertEquals(200, postEmpty("/api/v1/store/orders/" + orderId + "/cancel", ownerToken).statusCode());
        assertEquals("PROCESSING", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_refund_record WHERE order_id = ?", String.class, orderId));

        jdbcTemplate.update(
                "UPDATE biz_refund_record SET update_time = DATE_SUB(NOW(), INTERVAL 4 MINUTE) WHERE order_id = ?",
                orderId);
        PaymentTestEnvironment.resetWireMock();
        PaymentTestEnvironment.stubWechatGet("/v3/refund/domestic/refunds/" + outRefundNo, 404,
                "{\"code\":\"RESOURCE_NOT_EXISTS\",\"message\":\"退款单不存在\"}");
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"50300002\",\"status\":\"SUCCESS\","
                        + "\"success_time\":\"2026-12-30T21:00:00+08:00\",\"amount\":{\"total\":2000,\"refund\":2000}}");

        assertTrue(scheduler.runCompensateRefunds());
        assertEquals("SUCCESS", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_refund_record WHERE order_id = ?", String.class, orderId));
        assertEquals("REFUNDED", paymentStatus(paymentId));
        assertEquals("REFUNDED", orderStatus(orderId));
        assertEquals(0, bd("20.00").compareTo(jdbcTemplate.queryForObject(
                "SELECT refunded_amount FROM biz_payment_record WHERE id = ?", BigDecimal.class, paymentId)));
    }

    @Test
    void scheduledTimeoutCancelReleasesStock() throws Exception {
        seedPaymentBase();
        String ownerToken = loginAndGetToken("13900009681");
        long orderId = createStoreOrder(ownerToken, 2, "WECHAT_JSAPI");
        assertEquals(2, intField(stockRow(WH_DEFAULT, SKU), "locked_qty"));
        jdbcTemplate.update(
                "UPDATE biz_order SET lock_expire_time = DATE_SUB(NOW(), INTERVAL 1 HOUR) WHERE id = ?", orderId);

        assertTrue(scheduler.runCancelExpiredOrders());
        assertEquals("CANCELLED", orderStatus(orderId));
        assertEquals("TIMEOUT_CANCEL", jdbcTemplate.queryForObject(
                "SELECT cancel_type FROM biz_order WHERE id = ?", String.class, orderId));
        assertEquals(0, intField(stockRow(WH_DEFAULT, SKU), "locked_qty"));
        assertEquals(10, intField(stockRow(WH_DEFAULT, SKU), "available_qty"));
    }

    @Test
    void getLockPreventsOverlappingExecutionAndAllJobsAreWired() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            try (PreparedStatement lock = connection.prepareStatement("SELECT GET_LOCK(?, 0)")) {
                lock.setString(1, PlatformMaintenanceScheduler.LOCK_REFUND_COMPENSATE);
                try (ResultSet rs = lock.executeQuery()) {
                    assertTrue(rs.next() && rs.getInt(1) == 1, "测试连接应能预先获取任务锁");
                }
            }
            try {
                assertFalse(scheduler.runCompensateRefunds(), "GET_LOCK 被其他实例占用时任务必须直接跳过本轮");
            } finally {
                try (PreparedStatement release = connection.prepareStatement("SELECT RELEASE_LOCK(?)")) {
                    release.setString(1, PlatformMaintenanceScheduler.LOCK_REFUND_COMPENSATE);
                    try (ResultSet rs = release.executeQuery()) {
                        assertTrue(rs.next() && rs.getInt(1) == 1, "finally 中必须成功释放任务锁");
                    }
                }
            }
        }
        // 锁释放后任务恢复执行；全部调度入口的 facade 装配均正常
        assertTrue(scheduler.runCompensateRefunds());
        assertTrue(scheduler.runCompensatePayments());
        assertTrue(scheduler.runCompensateLatePaidPayments());
        assertTrue(scheduler.runCancelExpiredOrders());
        assertTrue(scheduler.runAutoReceiveExpiredOrders());
        assertTrue(scheduler.runReclaimPublicSea());
        assertTrue(scheduler.runCreditOverdueScan());
        assertTrue(scheduler.runCreditRepayRemind());
        assertTrue(scheduler.runUnlockCommissions());
    }
}
