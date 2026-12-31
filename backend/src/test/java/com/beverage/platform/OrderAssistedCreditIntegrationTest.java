package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.spi.CreditOrderSpi;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 2：模式 A 代下单 + OWNER/STAFF 权限 + 真实 CreditOrderSpi（credit 模块）二次校验冻结直达 PAID_WAIT_PICK；
 * 逾期账单存在时确认瞬间重新判定并拒绝；取消释放冻结；出库切账生成月结账单。
 */
class OrderAssistedCreditIntegrationTest extends OrderIntegrationTestSupport {

    @Autowired
    private CreditOrderSpi creditOrderSpi;

    private static final long OWNER = 9681;
    private static final long STAFF = 9683;
    private static final long SALESMAN = 9684;
    private static final long OTHER_SALESMAN = 9685;
    private static final long STORE = 9301;
    private static final long CREDIT_ACCOUNT_ID = 9001;

    private void seedBase() {
        seedWarehouse(WH_DEFAULT, "默认总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        createUser(OWNER, "13900009681", "门店老板", null);
        createUser(STAFF, "13900009683", "门店店员", null);
        createUser(SALESMAN, "13900009684", "归属业务员", null, "SALESMAN");
        createUser(OTHER_SALESMAN, "13900009685", "其他业务员", null, "SALESMAN");
        createStore(STORE, "IT-店铺9301", OWNER, "APPROVED", "330000", "330100", SALESMAN, LocalDateTime.now(), null);
        jdbcTemplate.update("UPDATE biz_store SET customer_level = 'STANDARD' WHERE id = ?", STORE);
        createMember(STORE * 10 + 1, STORE, OWNER, "OWNER", "ENABLED", 1, "");
        createMember(STORE * 10 + 2, STORE, STAFF, "STAFF", "ENABLED", 0, "ORDER_VIEW");
        seedOrderProduct(8500, "代下单饮料", bd("10.00"), 1);
        seedStock(WH_DEFAULT, 8500, 10, 0, 10, 0);
        jdbcTemplate.update("""
                INSERT INTO biz_credit_account
                    (id, account_no, store_id, total_credit, used_amount, frozen_amount, available_amount,
                     status, manual_frozen, overdue_locked, version, create_by, update_by, deleted)
                VALUES (?, 'CA9001', ?, 100.00, 0.00, 0.00, 100.00, 'NORMAL', 0, 0, 0, ?, ?, 0)
                """, CREDIT_ACCOUNT_ID, STORE, OWNER, OWNER);
    }

    private String assistedJson(long skuId, int qty, String settlementType, String payChannel) {
        return "{\"storeId\":" + STORE + ",\"items\":[{\"skuId\":" + skuId + ",\"qty\":" + qty + "}],"
                + "\"deliveryType\":\"OWN_DELIVERY\",\"settlementType\":\"" + settlementType + "\""
                + (payChannel == null ? "" : ",\"payChannel\":\"" + payChannel + "\"") + "}";
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private BigDecimal decimal(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, BigDecimal.class, args);
    }

    @Test
    void assistedOrderOwnershipAndOwnerStaffCreditConfirmFlow() throws Exception {
        seedBase();
        String ownerToken = loginAndGetToken("13900009681");
        String staffToken = loginAndGetToken("13900009683");
        String salesmanToken = loginAndGetToken("13900009684");
        String otherSalesmanToken = loginAndGetToken("13900009685");

        // 非归属业务员代下单 → 403 SFA_403_001
        HttpResponse<String> notOwner = postJson("/api/v1/sfa/orders/assisted",
                assistedJson(8500, 1, "CREDIT", null), otherSalesmanToken);
        assertEquals(403, notOwner.statusCode(), notOwner.body());
        assertEquals("SFA_403_001", parse(notOwner.body()).path("code").asText());
        // 非 SALESMAN 角色代下单 → 同样 403 SFA_403_001
        assertEquals(403, postJson("/api/v1/sfa/orders/assisted",
                assistedJson(8500, 1, "CREDIT", null), ownerToken).statusCode());

        // 归属业务员代下单（赊销）→ WAIT_OWNER_CONFIRM、锁库、生成分享令牌
        HttpResponse<String> created = postJson("/api/v1/sfa/orders/assisted",
                assistedJson(8500, 3, "CREDIT", null), salesmanToken);
        assertEquals(200, created.statusCode(), created.body());
        JsonNode data = parse(created.body()).path("data");
        long orderId = data.path("orderId").asLong();
        assertEquals("WAIT_OWNER_CONFIRM", data.path("status").asText());
        assertEquals("CREDIT", data.path("settlementType").asText());
        assertEquals("30.00", data.path("totalAmount").asText());
        String shareToken = data.path("shareToken").asText();
        assertTrue(shareToken.length() >= 16);
        assertTrue(data.path("miniProgramPath").asText().contains("orderNo=" + data.path("orderNo").asText())
                && data.path("miniProgramPath").asText().contains("shareToken=" + shareToken));
        assertTrue(!data.path("lockExpireTime").isNull());
        assertEquals(3, intField(stockRow(WH_DEFAULT, 8500), "locked_qty"));
        // 赊销未确认前不得产生冻结流水/额度变更
        assertEquals(0, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE order_id = ?", orderId));
        assertEquals(0, bd("0.00").compareTo(
                decimal("SELECT frozen_amount FROM biz_credit_account WHERE id = ?", CREDIT_ACCOUNT_ID)));

        // STAFF 确认赊销 → 403 AUTH_403_002（@RequireStoreOwner）
        HttpResponse<String> staffConfirm = postJson("/api/v1/store/orders/" + orderId + "/confirm-credit",
                "{\"shareToken\":\"" + shareToken + "\"}", staffToken);
        assertEquals(403, staffConfirm.statusCode(), staffConfirm.body());
        assertEquals("AUTH_403_002", parse(staffConfirm.body()).path("code").asText());

        // OWNER 错误令牌 → 403 ORDER_403_002
        HttpResponse<String> badToken = postJson("/api/v1/store/orders/" + orderId + "/confirm-credit",
                "{\"shareToken\":\"wrong-token\"}", ownerToken);
        assertEquals(403, badToken.statusCode(), badToken.body());
        assertEquals("ORDER_403_002", parse(badToken.body()).path("code").asText());

        // OWNER 正确确认：真实 CreditOrderSpi 二次校验并冻结，订单直达 PAID_WAIT_PICK（不经 WAIT_PAY）
        HttpResponse<String> confirmed = postJsonWithHeaders(
                "/api/v1/store/orders/" + orderId + "/confirm-credit",
                "{\"shareToken\":\"" + shareToken + "\"}", ownerToken,
                Map.of("X-Forwarded-For", "10.1.2.3, 10.0.0.1"));
        assertEquals(200, confirmed.statusCode(), confirmed.body());
        JsonNode cData = parse(confirmed.body()).path("data");
        assertEquals("PAID_WAIT_PICK", cData.path("status").asText());
        assertEquals("CREDIT", cData.path("payChannel").asText());
        assertEquals(OWNER, cData.path("ownerConfirmUserId").asLong());
        assertTrue(!cData.path("ownerConfirmTime").isNull());
        assertEquals("10.1.2.3", cData.path("ownerConfirmIp").asText());
        assertEquals(CREDIT_ACCOUNT_ID, cData.path("creditAccountId").asLong());
        assertEquals("30.00", cData.path("creditFrozenAmount").asText());
        assertEquals("30.00", cData.path("paidAmount").asText());
        assertTrue(!cData.path("payTime").isNull());
        assertEquals("ASSISTED", cData.path("source").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE order_id = ? AND biz_type = 'CREDIT_FREEZE' "
                + "AND idempotent_key = ?", orderId, "credit:freeze:" + orderId));
        assertEquals(0, bd("30.00").compareTo(
                decimal("SELECT frozen_amount FROM biz_credit_account WHERE id = ?", CREDIT_ACCOUNT_ID)));
        assertEquals(0, bd("70.00").compareTo(
                decimal("SELECT available_amount FROM biz_credit_account WHERE id = ?", CREDIT_ACCOUNT_ID)));
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT last_order_at FROM biz_store WHERE id = ?", LocalDateTime.class, STORE));

        // 逾期账单存在：确认瞬间必须重新执行逾期判定（统一 DB SQL）→ 409 CREDIT_409_002，
        // 账户置 OVERDUE_LOCKED 且订单保持 WAIT_OWNER_CONFIRM、库存保持锁定
        jdbcTemplate.update("""
                INSERT INTO biz_credit_bill
                    (id, bill_no, account_id, store_id, bill_month, due_date, total_amount, paid_amount,
                     unpaid_amount, status, overdue_flag, version, deleted)
                VALUES (9101, 'BILL9101', ?, ?, '2026-11', DATE_SUB(CURDATE(), INTERVAL 10 DAY),
                        10.00, 0.00, 10.00, 'WAIT_REPAYMENT', 0, 0, 0)
                """, CREDIT_ACCOUNT_ID, STORE);
        HttpResponse<String> created2 = postJson("/api/v1/sfa/orders/assisted",
                assistedJson(8500, 2, "CREDIT", null), salesmanToken);
        assertEquals(200, created2.statusCode(), created2.body());
        long orderId2 = parse(created2.body()).path("data").path("orderId").asLong();
        String shareToken2 = parse(created2.body()).path("data").path("shareToken").asText();
        HttpResponse<String> lockedConfirm = postJson("/api/v1/store/orders/" + orderId2 + "/confirm-credit",
                "{\"shareToken\":\"" + shareToken2 + "\"}", ownerToken);
        assertEquals(409, lockedConfirm.statusCode(), lockedConfirm.body());
        assertEquals("CREDIT_409_002", parse(lockedConfirm.body()).path("code").asText());
        JsonNode lockedOrder = parse(get("/api/v1/store/orders/" + orderId2, ownerToken).body()).path("data");
        assertEquals("WAIT_OWNER_CONFIRM", lockedOrder.path("status").asText());
        assertEquals(5, intField(stockRow(WH_DEFAULT, 8500), "locked_qty")); // 3 + 2 保持锁定不回滚
        // 失败确认事务整体回滚：订单仍 WAIT_OWNER_CONFIRM、无冻结流水、账户保持原状态（不依赖缓存 status 放行）
        assertEquals("NORMAL", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_credit_account WHERE id = ?", String.class, CREDIT_ACCOUNT_ID));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE order_id = ?", orderId2));
    }

    @Test
    void assistedCashOrderStartsInWaitPay() throws Exception {
        seedBase();
        String salesmanToken = loginAndGetToken("13900009684");
        HttpResponse<String> created = postJson("/api/v1/sfa/orders/assisted",
                assistedJson(8500, 1, "CASH", "OFFLINE_TRANSFER"), salesmanToken);
        assertEquals(200, created.statusCode(), created.body());
        JsonNode data = parse(created.body()).path("data");
        assertEquals("WAIT_PAY", data.path("status").asText());
        assertEquals("CASH", data.path("settlementType").asText());
        assertTrue(data.path("shareToken").isNull());
        assertEquals(1, intField(stockRow(WH_DEFAULT, 8500), "locked_qty"));
        // 现结代下单缺 payChannel → 400
        HttpResponse<String> missingChannel = postJson("/api/v1/sfa/orders/assisted",
                assistedJson(8500, 1, "CASH", null), salesmanToken);
        assertEquals(400, missingChannel.statusCode(), missingChannel.body());
    }

    @Test
    void creditOrderCancelReleasesFrozenAndShipNotifiesCreditSpi() throws Exception {
        seedBase();
        createUser(9680, "13900009680", "仓库操作员", null, "WAREHOUSE");
        String ownerToken = loginAndGetToken("13900009681");
        String salesmanToken = loginAndGetToken("13900009684");
        String whToken = loginAndGetToken("13900009680");

        // 赊销单 1：确认冻结 → PAID_WAIT_PICK → 老板秒退 → CANCELLED + 释放库存 + 授信解冻
        HttpResponse<String> created1 = postJson("/api/v1/sfa/orders/assisted",
                assistedJson(8500, 2, "CREDIT", null), salesmanToken);
        assertEquals(200, created1.statusCode(), created1.body());
        long orderId1 = parse(created1.body()).path("data").path("orderId").asLong();
        String shareToken1 = parse(created1.body()).path("data").path("shareToken").asText();
        HttpResponse<String> confirmed1 = postJson("/api/v1/store/orders/" + orderId1 + "/confirm-credit",
                "{\"shareToken\":\"" + shareToken1 + "\"}", ownerToken);
        assertEquals(200, confirmed1.statusCode(), confirmed1.body());
        assertEquals("PAID_WAIT_PICK", parse(confirmed1.body()).path("data").path("status").asText());
        assertEquals(2, intField(stockRow(WH_DEFAULT, 8500), "locked_qty"));
        assertEquals(0, bd("20.00").compareTo(
                decimal("SELECT frozen_amount FROM biz_credit_account WHERE id = ?", CREDIT_ACCOUNT_ID)));

        HttpResponse<String> cancelled = postEmpty("/api/v1/store/orders/" + orderId1 + "/cancel", ownerToken);
        assertEquals(200, cancelled.statusCode(), cancelled.body());
        JsonNode cancelData = parse(cancelled.body()).path("data");
        assertEquals("CANCELLED", cancelData.path("status").asText());
        assertEquals("SELF_INSTANT_REFUND", cancelData.path("cancelType").asText());
        assertEquals(0, intField(stockRow(WH_DEFAULT, 8500), "locked_qty"));
        assertEquals(10, intField(stockRow(WH_DEFAULT, 8500), "available_qty"));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE order_id = ? AND biz_type = 'CREDIT_UNFREEZE' "
                + "AND idempotent_key = ? AND change_amount = -20.00", orderId1, "credit:unfreeze:" + orderId1));
        assertEquals(0, bd("0.00").compareTo(
                decimal("SELECT frozen_amount FROM biz_credit_account WHERE id = ?", CREDIT_ACCOUNT_ID)));
        assertEquals(0, bd("100.00").compareTo(
                decimal("SELECT available_amount FROM biz_credit_account WHERE id = ?", CREDIT_ACCOUNT_ID)));

        // 赊销单 2：确认 → 配货 → 出库 → 真实 CreditOrderSpi.onOrderShipped 切账生成消费账单
        HttpResponse<String> created2 = postJson("/api/v1/sfa/orders/assisted",
                assistedJson(8500, 3, "CREDIT", null), salesmanToken);
        assertEquals(200, created2.statusCode(), created2.body());
        long orderId2 = parse(created2.body()).path("data").path("orderId").asLong();
        String shareToken2 = parse(created2.body()).path("data").path("shareToken").asText();
        HttpResponse<String> confirmed2 = postJson("/api/v1/store/orders/" + orderId2 + "/confirm-credit",
                "{\"shareToken\":\"" + shareToken2 + "\"}", ownerToken);
        assertEquals(200, confirmed2.statusCode(), confirmed2.body());
        assertEquals(3, intField(stockRow(WH_DEFAULT, 8500), "locked_qty"));

        HttpResponse<String> picking = postEmpty("/api/v1/admin/orders/" + orderId2 + "/start-picking", whToken);
        assertEquals(200, picking.statusCode(), picking.body());
        assertEquals("PICKING", parse(picking.body()).path("data").path("status").asText());
        HttpResponse<String> shipped = postJson("/api/v1/admin/orders/" + orderId2 + "/ship",
                "{\"driverName\":\"李师傅\",\"driverPlate\":\"浙A12345\"}", whToken);
        assertEquals(200, shipped.statusCode(), shipped.body());
        JsonNode shippedData = parse(shipped.body()).path("data");
        assertEquals("SHIPPED", shippedData.path("status").asText());
        assertEquals(7, intField(stockRow(WH_DEFAULT, 8500), "physical_qty"));
        assertEquals(0, intField(stockRow(WH_DEFAULT, 8500), "locked_qty"));

        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_ledger WHERE order_id = ? AND biz_type = 'CREDIT_SHIP_DEDUCT' "
                + "AND idempotent_key = ? AND change_amount = 30.00", orderId2, "credit:ship:" + orderId2));
        assertEquals(0, bd("0.00").compareTo(
                decimal("SELECT frozen_amount FROM biz_credit_account WHERE id = ?", CREDIT_ACCOUNT_ID)));
        assertEquals(0, bd("30.00").compareTo(
                decimal("SELECT used_amount FROM biz_credit_account WHERE id = ?", CREDIT_ACCOUNT_ID)));
        assertEquals(0, bd("70.00").compareTo(
                decimal("SELECT available_amount FROM biz_credit_account WHERE id = ?", CREDIT_ACCOUNT_ID)));
        String billMonth = YearMonth.now().toString();
        Long billId = jdbcTemplate.queryForObject(
                "SELECT id FROM biz_credit_bill WHERE account_id = ? AND bill_month = ?", Long.class,
                CREDIT_ACCOUNT_ID, billMonth);
        assertNotNull(billId);
        assertEquals(0, bd("30.00").compareTo(
                decimal("SELECT total_amount FROM biz_credit_bill WHERE id = ?", billId)));
        assertEquals(0, bd("30.00").compareTo(
                decimal("SELECT unpaid_amount FROM biz_credit_bill WHERE id = ?", billId)));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_credit_bill_order WHERE bill_id = ? AND order_id = ? "
                + "AND amount = 30.00 AND is_paid_off = 0", billId, orderId2));
        assertEquals(billId, jdbcTemplate.queryForObject(
                "SELECT bill_id FROM biz_order WHERE id = ?", Long.class, orderId2));
        assertEquals(billMonth, jdbcTemplate.queryForObject(
                "SELECT bill_month FROM biz_order WHERE id = ?", String.class, orderId2));
    }
}
