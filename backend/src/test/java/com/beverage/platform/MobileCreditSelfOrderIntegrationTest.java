package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 移动端支持：门店 OWNER 自助赊销下单（POST /api/v1/store/orders + settlementType=CREDIT）集成测试。
 */
class MobileCreditSelfOrderIntegrationTest extends SfaInvoiceExportTestSupport {

    private static final long OWNER = 9681L;
    private static final String OWNER_PHONE = "13900009681";
    private static final long STAFF = 9683L;
    private static final String STAFF_PHONE = "13900009683";
    private static final long STORE = 9301L;
    private static final long ACCOUNT_ID = 9001L;
    private static final long SKU = 8500L;

    private void seedBase(String total, String used, String frozen, String status,
                          int manualFrozen, int overdueLocked) throws Exception {
        seedWarehouse(WH_DEFAULT, "默认总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        createUser(OWNER, OWNER_PHONE, "门店老板", null);
        createUser(STAFF, STAFF_PHONE, "门店店员", null);
        createOwnedStore(STORE, OWNER, "APPROVED", "330000", "330100", "STANDARD", 1);
        createMember(STORE * 10 + 2, STORE, STAFF, "STAFF", "ENABLED", 0, "ORDER_PLACE");
        seedOrderProduct(SKU, "赊销测试饮料", bd("10.00"), 1);
        seedStock(WH_DEFAULT, SKU, 10, 0, 10, 0);
        seedCreditAccount(ACCOUNT_ID, STORE, total, used, frozen, status, manualFrozen, overdueLocked);
    }

    private String creditOrderJson(int qty) {
        // 故意不传 payChannel：CREDIT 结算由服务端强制写 payChannel=CREDIT，不读取请求值
        return "{\"items\":[{\"skuId\":" + SKU + ",\"qty\":" + qty + "}],"
                + "\"deliveryType\":\"OWN_DELIVERY\",\"settlementType\":\"CREDIT\"}";
    }

    private void assertNoSideEffects() {
        assertEquals(0, count("SELECT COUNT(*) FROM biz_order"));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_credit_ledger"));
        assertEquals(0, intField(stockRow(WH_DEFAULT, SKU), "locked_qty"));
        assertEquals(10, intField(stockRow(WH_DEFAULT, SKU), "available_qty"));
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_store WHERE id = ? AND last_order_at IS NOT NULL", Integer.class, STORE));
    }

    @Test
    void staffCreditOrderIsForbiddenAndOwnerCreditOrderFreezesAndEntersPaidWaitPickDirectly() throws Exception {
        seedBase("100.00", "0.00", "0.00", "NORMAL", 0, 0);
        String ownerToken = loginAndGetToken(OWNER_PHONE);
        String staffToken = loginAndGetToken(STAFF_PHONE);

        // STAFF 尝试自助赊销 → 403 AUTH_403_002，整单不落库、不锁库、不冻结
        HttpResponse<String> staffResp = postJson("/api/v1/store/orders", creditOrderJson(2), staffToken);
        assertEquals(403, staffResp.statusCode(), staffResp.body());
        assertEquals("AUTH_403_002", parse(staffResp.body()).path("code").asText());
        assertNoSideEffects();
        assertEquals(0, bd("0.00").compareTo(dec(
                "SELECT frozen_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID)));

        // OWNER 自助赊销：直接 PAID_WAIT_PICK，冻结额度、锁库、写账本、更新 last_order_at
        HttpResponse<String> created = postJson("/api/v1/store/orders", creditOrderJson(2), ownerToken);
        assertEquals(200, created.statusCode(), created.body());
        JsonNode data = parse(created.body()).path("data");
        long orderId = data.path("id").asLong();
        assertEquals("PAID_WAIT_PICK", data.path("status").asText());
        assertEquals("SELF", data.path("source").asText());
        assertEquals("CREDIT", data.path("settlementType").asText());
        assertEquals("CREDIT", data.path("payChannel").asText());
        assertEquals("20.00", data.path("goodsAmount").asText());
        assertEquals("0.00", data.path("freightAmount").asText());
        assertEquals("20.00", data.path("totalAmount").asText());
        assertEquals("20.00", data.path("paidAmount").asText());
        assertEquals("20.00", data.path("creditFrozenAmount").asText());
        assertEquals(ACCOUNT_ID, data.path("creditAccountId").asLong());
        assertTrue(data.hasNonNull("payTime"));

        assertEquals("PAID_WAIT_PICK", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_order WHERE id = ?", String.class, orderId));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_order WHERE status IN ('WAIT_PAY','WAIT_OWNER_CONFIRM')"));
        assertEquals("CREDIT", jdbcTemplate.queryForObject(
                "SELECT pay_channel FROM biz_order WHERE id = ?", String.class, orderId));
        assertEquals(0, bd("20.00").compareTo(dec(
                "SELECT credit_frozen_amount FROM biz_order WHERE id = ?", orderId)));
        assertEquals(0, bd("20.00").compareTo(dec(
                "SELECT paid_amount FROM biz_order WHERE id = ?", orderId)));

        assertEquals(2, intField(stockRow(WH_DEFAULT, SKU), "locked_qty"));
        assertEquals(8, intField(stockRow(WH_DEFAULT, SKU), "available_qty"));
        assertEquals(0, bd("20.00").compareTo(dec(
                "SELECT frozen_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID)));
        assertEquals(0, bd("0.00").compareTo(dec(
                "SELECT used_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID)));
        assertEquals(0, bd("80.00").compareTo(dec(
                "SELECT available_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID)));
        assertEquals(1, count("""
                SELECT COUNT(*) FROM biz_credit_ledger
                 WHERE order_id = ? AND account_id = ? AND biz_type = 'CREDIT_FREEZE'
                   AND idempotent_key = ? AND change_amount = 20.00
                """, orderId, ACCOUNT_ID, "credit:freeze:" + orderId));
        LocalDateTime lastOrderAt = jdbcTemplate.queryForObject(
                "SELECT last_order_at FROM biz_store WHERE id = ?", LocalDateTime.class, STORE);
        assertNotNull(lastOrderAt, "自助赊销成功后必须更新 biz_store.last_order_at");
        assertTrue(lastOrderAt.isAfter(LocalDateTime.now().minusMinutes(5)));
        assertEquals(OWNER, jdbcTemplate.queryForObject(
                "SELECT owner_confirm_user_id FROM biz_order WHERE id = ?", Long.class, orderId));
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT owner_confirm_time FROM biz_order WHERE id = ?", LocalDateTime.class, orderId));
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT owner_confirm_ip FROM biz_order WHERE id = ?", String.class, orderId));
    }

    @Test
    void frozenOverdueAndInsufficientCreditRollbackOrderStockAndLedgerCompletely() throws Exception {
        seedBase("100.00", "0.00", "0.00", "NORMAL", 0, 0);
        String ownerToken = loginAndGetToken(OWNER_PHONE);

        // 1) 人工冻结 → 409 CREDIT_409_001
        jdbcTemplate.update("UPDATE biz_credit_account SET status = 'FROZEN', manual_frozen = 1 WHERE id = ?",
                ACCOUNT_ID);
        HttpResponse<String> frozen = postJson("/api/v1/store/orders", creditOrderJson(2), ownerToken);
        assertEquals(409, frozen.statusCode(), frozen.body());
        assertEquals("CREDIT_409_001", parse(frozen.body()).path("code").asText());
        assertNoSideEffects();
        assertEquals(0, bd("0.00").compareTo(dec(
                "SELECT frozen_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID)));

        // 2) 逾期锁定 → 409 CREDIT_409_002
        jdbcTemplate.update("UPDATE biz_credit_account SET status = 'OVERDUE_LOCKED', manual_frozen = 0, "
                + "overdue_locked = 1 WHERE id = ?", ACCOUNT_ID);
        HttpResponse<String> overdueLocked = postJson("/api/v1/store/orders", creditOrderJson(2), ownerToken);
        assertEquals(409, overdueLocked.statusCode(), overdueLocked.body());
        assertEquals("CREDIT_409_002", parse(overdueLocked.body()).path("code").asText());
        assertNoSideEffects();

        // 3) 存在逾期未结清账单（状态 NORMAL 但重新逾期判定命中）→ 409 CREDIT_409_002
        jdbcTemplate.update("UPDATE biz_credit_account SET status = 'NORMAL', overdue_locked = 0 WHERE id = ?",
                ACCOUNT_ID);
        seedBill(9801L, ACCOUNT_ID, STORE, "2026-01", LocalDate.now().minusDays(30),
                "10.00", "0.00", "10.00", "WAIT_REPAYMENT");
        HttpResponse<String> overdueBill = postJson("/api/v1/store/orders", creditOrderJson(2), ownerToken);
        assertEquals(409, overdueBill.statusCode(), overdueBill.body());
        assertEquals("CREDIT_409_002", parse(overdueBill.body()).path("code").asText());
        assertNoSideEffects();
        jdbcTemplate.update("DELETE FROM biz_credit_bill WHERE id = 9801");

        // 4) 额度不足（可用 10.00 < 应付 20.00）→ 409 CREDIT_409_003，库存与额度全回滚
        jdbcTemplate.update("UPDATE biz_credit_account SET total_credit = 10.00, used_amount = 0.00, "
                + "frozen_amount = 0.00, available_amount = 10.00 WHERE id = ?", ACCOUNT_ID);
        HttpResponse<String> insufficient = postJson("/api/v1/store/orders", creditOrderJson(2), ownerToken);
        assertEquals(409, insufficient.statusCode(), insufficient.body());
        assertEquals("CREDIT_409_003", parse(insufficient.body()).path("code").asText());
        assertNoSideEffects();
        assertEquals(0, bd("0.00").compareTo(dec(
                "SELECT frozen_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID)));
        assertEquals(0, bd("10.00").compareTo(dec(
                "SELECT available_amount FROM biz_credit_account WHERE id = ?", ACCOUNT_ID)));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_stock_log"));
    }
}
