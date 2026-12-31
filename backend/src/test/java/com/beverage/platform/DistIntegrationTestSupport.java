package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.http.HttpResponse;
import java.time.LocalDateTime;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;

import tools.jackson.databind.JsonNode;

/**
 * Sprint 2 Task 2.3 dist 集成测试支撑：复用 CreditIntegrationTestSupport（门店 9301 / OWNER 9681 /
 * 仓管 9680 / FINANCE 9686 / 商品 SKU 8500 / 仓 7001），每用例前清理 dist/佣金/提现数据。
 * 本域测试额外使用用户 9100-9199 / 门店 9200-9299 / 交接日志 9400-9499，用例前后一并清理。
 */
public abstract class DistIntegrationTestSupport extends CreditIntegrationTestSupport {

    @BeforeEach
    @AfterEach
    void cleanDistOwnedCustomerFixtures() {
        jdbcTemplate.update("""
                DELETE FROM biz_customer_audit_log
                 WHERE store_id BETWEEN 9200 AND 9299
                    OR target_user_id BETWEEN 9100 AND 9199
                    OR operator_id BETWEEN 9100 AND 9199
                """);
        jdbcTemplate.update("""
                DELETE FROM biz_handover_log
                 WHERE id BETWEEN 9400 AND 9499
                    OR from_user_id BETWEEN 9100 AND 9199
                    OR to_user_id BETWEEN 9100 AND 9199
                    OR operator_id BETWEEN 9100 AND 9199
                """);
        jdbcTemplate.update("DELETE FROM biz_store_member WHERE store_id BETWEEN 9200 AND 9299 OR user_id BETWEEN 9100 AND 9199");
        jdbcTemplate.update("DELETE FROM biz_store WHERE id BETWEEN 9200 AND 9299 OR owner_user_id BETWEEN 9100 AND 9199");
        jdbcTemplate.update("DELETE FROM biz_order_item WHERE order_id IN (SELECT id FROM biz_order WHERE store_id BETWEEN 9200 AND 9299)");
        jdbcTemplate.update("DELETE FROM biz_order WHERE store_id BETWEEN 9200 AND 9299 OR user_id BETWEEN 9100 AND 9199");
        jdbcTemplate.update("DELETE FROM sys_user_role WHERE user_id BETWEEN 9100 AND 9199");
        jdbcTemplate.update("DELETE FROM sys_user WHERE id BETWEEN 9100 AND 9199");
        jdbcTemplate.update("UPDATE sys_config SET config_value = '2' WHERE config_key = 'MAX_COMMISSION_LEVEL'");
        jdbcTemplate.update("UPDATE sys_config SET config_value = 'PROPORTIONAL' "
                + "WHERE config_key = 'commission_clawback_policy'");
    }

    protected static final long ADMIN_USER = 9685;
    protected static final String ADMIN_PHONE = "13900009685";

    protected void createAdminUser() {
        createUser(ADMIN_USER, ADMIN_PHONE, "后台管理员", null, "ADMIN");
    }

    protected String adminToken() throws Exception {
        return loginAndGetToken(ADMIN_PHONE);
    }

    protected long seedRelation(long id, long userId, Long parentId, String ancestorPath, int depth, String status) {
        jdbcTemplate.update("""
                INSERT INTO biz_dist_relation
                    (id, user_id, parent_id, ancestor_path, depth, node_type, status)
                VALUES (?, ?, ?, ?, ?, 'USER', ?)
                """, id, userId, parentId, ancestorPath, depth, status);
        return id;
    }

    protected long seedCommissionAccount(long userId, String available, String frozen, String totalWithdrawn) {
        long id = IdWorker.getId();
        jdbcTemplate.update("""
                INSERT INTO biz_commission_account
                    (id, user_id, available_balance, frozen_withdraw_amount, total_withdrawn, version)
                VALUES (?, ?, ?, ?, ?, 0)
                """, id, userId, bd(available), bd(frozen), bd(totalWithdrawn));
        return id;
    }

    protected long seedCommissionAccountWithId(long id, long userId, String available, String frozen,
                                               String totalWithdrawn) {
        jdbcTemplate.update("""
                INSERT INTO biz_commission_account
                    (id, user_id, available_balance, frozen_withdraw_amount, total_withdrawn, version)
                VALUES (?, ?, ?, ?, ?, 0)
                """, id, userId, bd(available), bd(frozen), bd(totalWithdrawn));
        return id;
    }

    protected long seedOrderRow(long orderId, String orderNo, long storeId, long buyerUserId, String status,
                                String settlementType, String payChannel, String goodsAmount,
                                String freightAmount, String totalAmount, String paidAmount,
                                LocalDateTime afterSaleExpireAt) {
        jdbcTemplate.update("""
                INSERT INTO biz_order
                    (id, order_no, source, store_id, user_id, status, settlement_type, pay_channel,
                     goods_amount, freight_amount, total_amount, paid_amount, refunded_amount,
                     version, deleted, after_sale_expire_at)
                VALUES (?, ?, 'SELF', ?, ?, ?, ?, ?, ?, ?, ?, ?, 0.00, 0, 0, ?)
                """, orderId, orderNo, storeId, buyerUserId, status, settlementType, payChannel,
                bd(goodsAmount), bd(freightAmount), bd(totalAmount), bd(paidAmount), afterSaleExpireAt);
        return orderId;
    }

    protected long seedEarnLedger(long id, long userId, long orderId, String amount, String status,
                                  String clawbackPolicy) {
        jdbcTemplate.update("""
                INSERT INTO biz_dist_commission_ledger
                    (id, user_id, order_id, order_no, store_id, buyer_user_id, level, entry_type,
                     rule_type, base_amount, commission_amount, clawback_policy, status,
                     after_sale_expire_at, idempotent_key)
                VALUES (?, ?, ?, ?, ?, ?, 1, 'EARN', 'FIXED_PER_ORDER', 1.00, ?, ?, ?, NOW(),
                        ?)
                """, id, userId, orderId, "ORD-" + orderId, STORE, OWNER, bd(amount), clawbackPolicy, status,
                "seed:earn:" + id);
        return id;
    }

    protected long createGlobalRule(String adminToken, String name, int level, String ruleType, String amount,
                                    String rate, String clawbackPolicy) throws Exception {
        StringBuilder body = new StringBuilder("{\"name\":\"").append(name).append("\",\"scope\":\"GLOBAL\",")
                .append("\"level\":").append(level).append(",\"ruleType\":\"").append(ruleType).append("\"");
        if (amount != null) {
            body.append(",\"amount\":\"").append(amount).append("\"");
        }
        if (rate != null) {
            body.append(",\"rate\":\"").append(rate).append("\"");
        }
        if (clawbackPolicy != null) {
            body.append(",\"clawbackPolicy\":\"").append(clawbackPolicy).append("\"");
        }
        body.append(",\"priority\":0,\"status\":\"ENABLED\"}");
        HttpResponse<String> resp = postJson("/api/v1/admin/dist/commission-rules", body.toString(), adminToken);
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode data = parse(resp.body()).path("data");
        return data.path("id").asLong();
    }

    protected long createPaidAndShipOrder(String ownerToken, String warehouseToken, int qty) throws Exception {
        long orderId = createPaidOrderViaWechat(ownerToken, qty, "WECHAT_JSAPI");
        HttpResponse<String> picking = postEmpty("/api/v1/admin/orders/" + orderId + "/start-picking",
                warehouseToken);
        assertEquals(200, picking.statusCode(), picking.body());
        HttpResponse<String> shipped = postJson("/api/v1/admin/orders/" + orderId + "/ship",
                "{\"driverName\":\"司机甲\",\"driverPlate\":\"浙A12345\"}", warehouseToken);
        assertEquals(200, shipped.statusCode(), shipped.body());
        return orderId;
    }

    protected HttpResponse<String> submitWithdraw(String token, String requestNo, String amount) throws Exception {
        return postJson("/api/v1/dist/me/withdraws",
                "{\"amount\":\"" + amount + "\",\"bankAccountName\":\"张三\",\"bankName\":\"工商银行\","
                        + "\"bankCardNo\":\"6222020202021234\",\"requestNo\":\"" + requestNo + "\"}", token);
    }

    protected static void assertMoney(String expected, java.math.BigDecimal actual, String message) {
        if (actual == null) {
            throw new AssertionError(message + ": expected " + expected + " but was null");
        }
        assertEquals(0, new java.math.BigDecimal(expected).compareTo(actual),
                message + ": expected " + expected + " but was " + actual);
    }
}
