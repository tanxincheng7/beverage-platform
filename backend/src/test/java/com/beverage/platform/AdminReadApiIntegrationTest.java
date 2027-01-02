package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 后台只读接口集成测试：订单分页、对公待核销分页、授信/预存流水、业务员下拉、送货单 createTime。
 */
class AdminReadApiIntegrationTest extends SfaInvoiceExportTestSupport {

    private static final long SUPER_ADMIN_ID = 9150L;
    private static final String SUPER_ADMIN_PHONE = "13900009150";
    private static final long ADMIN_ID = 9151L;
    private static final String ADMIN_PHONE = "13900009151";
    private static final long FINANCE_ID = 9152L;
    private static final String FINANCE_PHONE = "13900009152";
    private static final long WAREHOUSE_ID = 9153L;
    private static final String WAREHOUSE_PHONE = "13900009153";
    private static final long STORE_ID = 9301L;
    private static final long OTHER_STORE_ID = 9302L;

    private void seedAdminUsers() {
        createUser(SUPER_ADMIN_ID, SUPER_ADMIN_PHONE, "测试超管", null, "SUPER_ADMIN");
        createUser(ADMIN_ID, ADMIN_PHONE, "测试管理员", null, "ADMIN");
        createUser(FINANCE_ID, FINANCE_PHONE, "测试财务", null, "FINANCE");
        createUser(WAREHOUSE_ID, WAREHOUSE_PHONE, "测试仓管", null, "WAREHOUSE");
        createUser(9160L, "13900009160", "业务员甲", "330000,330100", "SALESMAN");
        createUser(9161L, "13900009161", "业务员乙", "*", "SALESMAN", "PROMOTER");
        createUser(9162L, "13900009162", "已禁用业务员", null, "SALESMAN");
        jdbcTemplate.update("UPDATE sys_user SET status = 'DISABLED' WHERE id = 9162");
        createUser(9163L, "13900009163", "非业务员", null, "ADMIN");
    }

    private void seedOrders() {
        LocalDateTime t1 = LocalDateTime.of(2027, 1, 1, 10, 0, 0);
        LocalDateTime t2 = LocalDateTime.of(2027, 1, 2, 10, 0, 0);
        LocalDateTime t3 = LocalDateTime.of(2027, 1, 1, 9, 0, 0);
        seedBizOrder(9701L, "ORD-READ-001", STORE_ID, "IT-演示门店A", 9681L, "PAID_WAIT_PICK",
                "CASH", "OFFLINE_TRANSFER", null, "张三", "13812345678",
                "80.00", "20.00", "100.00", "0.00", "0.00", "代下单", t1, null);
        jdbcTemplate.update("""
                UPDATE biz_order SET source = 'ASSISTED', offline_verify_status = 'WAIT_VERIFY',
                       delivery_type = 'OWN_DELIVERY', salesman_id = 9160
                 WHERE id = 9701
                """);
        seedBizOrder(9702L, "ORD-READ-002", OTHER_STORE_ID, "IT-演示门店B", 9682L, "SHIPPED",
                "CASH", "WECHAT_JSAPI", null, "李四", "13987654321",
                "50.00", "0.00", "50.00", "50.00", "0.00", "自助下单", t2, t2);
        jdbcTemplate.update("UPDATE biz_order SET delivery_type = 'THIRD_PARTY_LOGISTICS' WHERE id = 9702");
        seedBizOrder(9703L, "ORD-READ-003", STORE_ID, "IT-演示门店A", 9681L, "PICKING",
                "CREDIT", null, null, "王五", "13700001111",
                "40.00", "0.00", "40.00", "0.00", "0.00", "配货中", t3, null);
        seedOrderItem(9731L, 9703L, "NORMAL", 9901L, "测试可乐", 2, "20.00", "40.00");
    }

    private void seedPaymentRecords() {
        LocalDateTime now = LocalDateTime.of(2027, 1, 2, 12, 0, 0);
        jdbcTemplate.update("""
                INSERT INTO biz_payment_record
                    (id, payment_no, order_id, order_no, store_id, channel, biz_type, amount, status,
                     offline_verify_status, receipt_urls, payer_account_name, payer_account_no_mask,
                     paid_offline_time, bank_remark, idempotent_key, refunded_amount, create_time)
                VALUES (9801, 'PAYOFF001', 9701, 'ORD-READ-001', ?, 'OFFLINE_TRANSFER', 'ORDER', 100.00, 'PAYING',
                        'WAIT_VERIFY', '["payment/receipt-1.jpg"]', '对公户名', '6222********1234',
                        ?, '银行流水备注', 'pay:ORD-READ-001:OFFLINE_TRANSFER:1', 0.00, ?)
                """, STORE_ID, now, now);
        jdbcTemplate.update("""
                INSERT INTO biz_payment_record
                    (id, payment_no, order_id, order_no, store_id, channel, biz_type, amount, status,
                     offline_verify_status, receipt_urls, idempotent_key, refunded_amount, create_time)
                VALUES (9802, 'PAYOFF002', 9702, 'ORD-READ-002', ?, 'OFFLINE_TRANSFER', 'ORDER', 50.00, 'SUCCESS',
                        'VERIFIED', '["payment/receipt-2.jpg"]', 'pay:ORD-READ-002:OFFLINE_TRANSFER:1', 0.00, ?)
                """, OTHER_STORE_ID, now);
        jdbcTemplate.update("""
                INSERT INTO biz_payment_record
                    (id, payment_no, order_id, order_no, store_id, channel, biz_type, amount, status,
                     offline_verify_status, idempotent_key, refunded_amount, create_time)
                VALUES (9803, 'PAYONLINE001', 9702, 'ORD-READ-002', ?, 'WECHAT_JSAPI', 'ORDER', 50.00, 'SUCCESS',
                        'NOT_REQUIRED', 'pay:ORD-READ-002:WECHAT_JSAPI:1', 0.00, ?)
                """, OTHER_STORE_ID, now);
    }

    private void seedLedgers() {
        LocalDateTime t1 = LocalDateTime.of(2027, 1, 1, 10, 0, 0);
        LocalDateTime t2 = LocalDateTime.of(2027, 1, 2, 10, 0, 0);
        jdbcTemplate.update("""
                INSERT INTO biz_credit_ledger
                    (id, account_id, store_id, biz_type, change_amount, idempotent_key, create_time)
                VALUES (9851, 990001, ?, 'CREDIT_FREEZE', 100.00, 'credit:test:9851', ?),
                       (9852, 990001, ?, 'CREDIT_ADJUST', 200.00, 'credit:test:9852', ?),
                       (9853, 990002, ?, 'CREDIT_FREEZE', 50.00, 'credit:test:9853', ?)
                """, STORE_ID, t1, STORE_ID, t2, OTHER_STORE_ID, t2);
        jdbcTemplate.update("""
                INSERT INTO biz_prepay_ledger
                    (id, account_id, store_id, biz_type, change_amount, balance_after, idempotent_key, create_time)
                VALUES (9861, 990003, ?, 'RECHARGE', 100.00, 100.00, 'prepay:test:9861', ?),
                       (9862, 990004, ?, 'ADJUST', 10.00, 10.00, 'prepay:test:9862', ?)
                """, STORE_ID, t1, OTHER_STORE_ID, t2);
    }

    @Test
    void adminOrderListSupportsFiltersPaginationMaskingAndRoles() throws Exception {
        seedAdminUsers();
        seedOrders();
        String superToken = loginAndGetToken(SUPER_ADMIN_PHONE);

        HttpResponse<String> page1 = get("/api/v1/admin/orders?page=1&size=1", superToken);
        assertEquals(200, page1.statusCode(), page1.body());
        JsonNode data = parse(page1.body()).path("data");
        assertEquals(3, data.path("total").asLong());
        assertEquals(1, data.path("records").size());
        assertEquals(1, data.path("page").asInt());
        assertEquals(1, data.path("size").asInt());
        assertEquals("ORD-READ-002", data.path("records").get(0).path("orderNo").asText());
        assertFalse(data.path("records").get(0).path("proxyOrder").asBoolean());
        assertFalse(page1.body().contains("13812345678"), "后台订单列表不得返回明文手机号");
        assertFalse(page1.body().contains("13987654321"), "后台订单列表不得返回明文手机号");
        assertFalse(page1.body().contains("13700001111"), "后台订单列表不得返回明文手机号");

        HttpResponse<String> page2 = get("/api/v1/admin/orders?page=2&size=1", superToken);
        assertEquals(200, page2.statusCode(), page2.body());
        JsonNode second = parse(page2.body()).path("data").path("records").get(0);
        assertEquals("ORD-READ-001", second.path("orderNo").asText());
        assertEquals("138****5678", second.path("receiverPhoneMasked").asText());
        assertTrue(second.path("proxyOrder").asBoolean());
        assertEquals("IT-演示门店A", second.path("storeName").asText());

        assertEquals(1, parse(get("/api/v1/admin/orders?isProxyOrder=true", superToken).body())
                .path("data").path("total").asLong());
        assertEquals(2, parse(get("/api/v1/admin/orders?isProxyOrder=false", superToken).body())
                .path("data").path("total").asLong());
        assertEquals(1, parse(get("/api/v1/admin/orders?orderNo=READ-002", superToken).body())
                .path("data").path("total").asLong());
        assertEquals(0, parse(get("/api/v1/admin/orders?orderNo=%25", superToken).body())
                .path("data").path("total").asLong(), "orderNo 的 % 必须按字面量匹配");
        assertEquals(0, parse(get("/api/v1/admin/orders?orderNo=_", superToken).body())
                .path("data").path("total").asLong(), "orderNo 的 _ 必须按字面量匹配");
        assertEquals(2, parse(get("/api/v1/admin/orders?storeId=" + STORE_ID, superToken).body())
                .path("data").path("total").asLong());
        assertEquals(1, parse(get("/api/v1/admin/orders?status=SHIPPED&deliveryType=THIRD_PARTY_LOGISTICS"
                + "&settlementType=CASH", superToken).body()).path("data").path("total").asLong());
        assertEquals(1, parse(get("/api/v1/admin/orders?startTime=2027-01-01%2012:00:00"
                + "&endTime=2027-01-02%2023:59:59", superToken).body()).path("data").path("total").asLong());
        assertEquals(400, get("/api/v1/admin/orders?status=NOT_A_STATUS", superToken).statusCode());
        assertEquals(400, get("/api/v1/admin/orders?page=0", superToken).statusCode());
        assertEquals(400, get("/api/v1/admin/orders?size=101", superToken).statusCode());
        assertEquals(400, get("/api/v1/admin/orders?startTime=2027-01-03%2000:00:00"
                + "&endTime=2027-01-01%2000:00:00", superToken).statusCode());

        // 角色：FINANCE / ADMIN / WAREHOUSE 可读；门店账号 403；未登录 401
        assertEquals(200, get("/api/v1/admin/orders", loginAndGetToken(FINANCE_PHONE)).statusCode());
        assertEquals(200, get("/api/v1/admin/orders", loginAndGetToken(ADMIN_PHONE)).statusCode());
        assertEquals(200, get("/api/v1/admin/orders", loginAndGetToken(WAREHOUSE_PHONE)).statusCode());
        createUser(9164L, "13900009164", "门店老板", null, "STORE_OWNER");
        HttpResponse<String> storeResp = get("/api/v1/admin/orders", loginAndGetToken("13900009164"));
        assertEquals(403, storeResp.statusCode(), storeResp.body());
        assertEquals("AUTH_403_001", parse(storeResp.body()).path("code").asText());
        assertEquals(401, get("/api/v1/admin/orders", null).statusCode());
    }

    @Test
    void offlinePaymentPageDefaultsToWaitVerifyAndReturnsVouchers() throws Exception {
        seedAdminUsers();
        seedOrders();
        seedPaymentRecords();
        String financeToken = loginAndGetToken(FINANCE_PHONE);

        HttpResponse<String> resp = get("/api/v1/admin/payments/offline", financeToken);
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode data = parse(resp.body()).path("data");
        assertEquals(1, data.path("total").asLong());
        JsonNode row = data.path("records").get(0);
        assertEquals("PAYOFF001", row.path("paymentNo").asText());
        assertEquals("ORD-READ-001", row.path("orderNo").asText());
        assertEquals("100.00", row.path("amount").asText());
        assertEquals("银行流水备注", row.path("bankRemark").asText());
        assertEquals("payment/receipt-1.jpg", row.path("receiptUrls").get(0).asText());
        assertEquals("WAIT_VERIFY", row.path("offlineVerifyStatus").asText());

        assertEquals(1, parse(get("/api/v1/admin/payments/offline?offlineVerifyStatus=VERIFIED", financeToken).body())
                .path("data").path("total").asLong());
        assertEquals(1, parse(get("/api/v1/admin/payments/offline?offlineVerifyStatus=WAIT_VERIFY&payNo=OFF001",
                financeToken).body()).path("data").path("total").asLong());
        assertEquals(1, parse(get("/api/v1/admin/payments/offline?offlineVerifyStatus=WAIT_VERIFY&orderNo=READ-001",
                financeToken).body()).path("data").path("total").asLong());
        assertEquals(0, parse(get("/api/v1/admin/payments/offline?offlineVerifyStatus=WAIT_VERIFY&payNo=NOPE",
                financeToken).body()).path("data").path("total").asLong());
        assertEquals(0, parse(get("/api/v1/admin/payments/offline?offlineVerifyStatus=WAIT_VERIFY&payNo=%25",
                financeToken).body()).path("data").path("total").asLong(), "payNo 的 % 必须按字面量匹配");
        assertEquals(400, get("/api/v1/admin/payments/offline?offlineVerifyStatus=BAD", financeToken).statusCode());
        assertEquals(400, get("/api/v1/admin/payments/offline?size=0", financeToken).statusCode());

        assertEquals(200, get("/api/v1/admin/payments/offline", loginAndGetToken(SUPER_ADMIN_PHONE)).statusCode());
        assertEquals(403, get("/api/v1/admin/payments/offline", loginAndGetToken(WAREHOUSE_PHONE)).statusCode());
        assertEquals(403, get("/api/v1/admin/payments/offline", loginAndGetToken(ADMIN_PHONE)).statusCode());
        assertEquals(401, get("/api/v1/admin/payments/offline", null).statusCode());
    }

    @Test
    void creditAndPrepayLedgerPagingFiltersAndRoles() throws Exception {
        seedAdminUsers();
        seedLedgers();
        String financeToken = loginAndGetToken(FINANCE_PHONE);

        HttpResponse<String> creditResp = get("/api/v1/admin/credit/ledgers?page=1&size=1", financeToken);
        assertEquals(200, creditResp.statusCode(), creditResp.body());
        JsonNode credit = parse(creditResp.body()).path("data");
        assertEquals(3, credit.path("total").asLong());
        assertEquals(1, credit.path("records").size());
        assertEquals(9853L, credit.path("records").get(0).path("id").asLong());
        assertEquals("50.00", credit.path("records").get(0).path("changeAmount").asText());

        JsonNode byStore = parse(get("/api/v1/admin/credit/ledgers?storeId=" + STORE_ID, financeToken).body())
                .path("data");
        assertEquals(2, byStore.path("total").asLong());
        assertEquals(9852L, byStore.path("records").get(0).path("id").asLong());
        assertEquals(1, parse(get("/api/v1/admin/credit/ledgers?storeId=" + STORE_ID
                + "&bizType=CREDIT_FREEZE", financeToken).body()).path("data").path("total").asLong());
        assertEquals(2, parse(get("/api/v1/admin/credit/ledgers?startTime=2027-01-02%2000:00:00"
                + "&endTime=2027-01-02%2023:59:59", financeToken).body()).path("data").path("total").asLong());
        assertEquals(400, get("/api/v1/admin/credit/ledgers?bizType=BAD", financeToken).statusCode());
        assertEquals(400, get("/api/v1/admin/credit/ledgers?page=0", financeToken).statusCode());
        assertEquals(400, get("/api/v1/admin/credit/ledgers?startTime=2027-01-03%2000:00:00"
                + "&endTime=2027-01-01%2000:00:00", financeToken).statusCode());
        assertEquals(200, get("/api/v1/admin/credit/ledgers", loginAndGetToken(SUPER_ADMIN_PHONE)).statusCode());
        assertEquals(403, get("/api/v1/admin/credit/ledgers", loginAndGetToken(WAREHOUSE_PHONE)).statusCode());
        assertEquals(401, get("/api/v1/admin/credit/ledgers", null).statusCode());

        HttpResponse<String> prepayResp = get("/api/v1/admin/credit/prepay-ledgers", financeToken);
        assertEquals(200, prepayResp.statusCode(), prepayResp.body());
        JsonNode prepay = parse(prepayResp.body()).path("data");
        assertEquals(2, prepay.path("total").asLong());
        assertEquals(9862L, prepay.path("records").get(0).path("id").asLong());
        assertEquals("10.00", prepay.path("records").get(0).path("balanceAfter").asText());
        assertEquals(1, parse(get("/api/v1/admin/credit/prepay-ledgers?storeId=" + STORE_ID
                + "&bizType=RECHARGE", financeToken).body()).path("data").path("total").asLong());
        assertEquals(0, parse(get("/api/v1/admin/credit/prepay-ledgers?storeId=" + STORE_ID
                + "&bizType=ADJUST", financeToken).body()).path("data").path("total").asLong());
        assertEquals(400, get("/api/v1/admin/credit/prepay-ledgers?bizType=BAD", financeToken).statusCode());
        assertEquals(403, get("/api/v1/admin/credit/prepay-ledgers", loginAndGetToken(ADMIN_PHONE)).statusCode());
        assertEquals(403, get("/api/v1/admin/credit/prepay-ledgers", loginAndGetToken(WAREHOUSE_PHONE)).statusCode());
    }

    @Test
    void salesmenDirectoryReturnsEnabledSalesmanRoleWithMaskedPhone() throws Exception {
        seedAdminUsers();
        HttpResponse<String> resp = get("/api/v1/admin/customers/salesmen", loginAndGetToken(ADMIN_PHONE));
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode rows = parse(resp.body()).path("data");
        assertTrue(rows.size() >= 2);
        JsonNode first = null;
        JsonNode second = null;
        for (JsonNode row : rows) {
            long id = row.path("userId").asLong();
            if (id == 9160L) {
                first = row;
            }
            if (id == 9161L) {
                second = row;
            }
            assertTrue(id != 9162L, "禁用业务员不得返回");
            assertTrue(id != 9163L, "无 SALESMAN 角色用户不得返回");
            assertFalse(row.path("phoneMasked").asText().matches("^1\\d{10}$"), "手机号必须脱敏");
        }
        assertTrue(first != null, "应返回业务员甲");
        assertTrue(second != null, "应返回业务员乙");
        assertEquals("业务员甲", first.path("nickname").asText());
        assertEquals("330000,330100", first.path("salesRegionCode").asText());
        assertEquals("139****9160", first.path("phoneMasked").asText());
        assertFalse(resp.body().contains("13900009160"), "业务员下拉不得返回明文手机号");

        assertEquals(200, get("/api/v1/admin/customers/salesmen", loginAndGetToken(SUPER_ADMIN_PHONE)).statusCode());
        createUser(9165L, "13900009165", "销售经理", null, "SALES_MANAGER");
        assertEquals(200, get("/api/v1/admin/customers/salesmen", loginAndGetToken("13900009165")).statusCode());
        assertEquals(403, get("/api/v1/admin/customers/salesmen", loginAndGetToken(WAREHOUSE_PHONE)).statusCode());
        assertEquals(403, get("/api/v1/admin/customers/salesmen", loginAndGetToken(FINANCE_PHONE)).statusCode());
        assertEquals(401, get("/api/v1/admin/customers/salesmen", null).statusCode());
    }

    @Test
    void deliverySlipIncludesCreateTime() throws Exception {
        seedAdminUsers();
        seedOrders();
        HttpResponse<String> resp = get("/api/v1/admin/orders/9703/delivery-slip", loginAndGetToken(WAREHOUSE_PHONE));
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode data = parse(resp.body()).path("data");
        assertEquals("ORD-READ-003", data.path("orderNo").asText());
        assertEquals("2027-01-01 09:00:00", data.path("createTime").asText());
        assertEquals("40.00", data.path("goodsAmount").asText());
    }
}
