package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.common.spi.OrderShippedCommissionEvent;
import com.beverage.platform.common.spi.OrderShippedCommissionItem;
import com.beverage.platform.dist.service.CommissionAccrualService;

/**
 * 移动端支持：账号自助注销接口集成测试（前置 409 阻断 / 匿名化释放手机号 / 旧 token 401 / 历史订单保留 / 跨用户隔离 /
 * 在营门店 OWNER 禁止注销 / 分销节点置 DISABLED 且注销用户不再被计提佣金）。
 */
class MobileAccountDeletionIntegrationTest extends SfaInvoiceExportTestSupport {

    private static final String DELETE_PATH = "/api/v1/auth/delete-account";
    private static final String OWNER_BLOCK_MESSAGE = "请先完成门店主账号移交或联系管理员停用门店后再注销";

    @Autowired
    private CommissionAccrualService commissionAccrualService;

    private String seedOwner(long userId, String phone, long storeId) throws Exception {
        createUser(userId, phone, "注销测试" + userId, null);
        createOwnedStore(storeId, userId, "APPROVED", "330000", "330100", "STANDARD", 1);
        return loginAndGetToken(phone);
    }

    private HttpResponse<String> deleteAccount(String token, String confirmText) throws Exception {
        String body = confirmText == null ? "{}" : "{\"confirmText\":\"" + confirmText + "\"}";
        return postJson(DELETE_PATH, body, token);
    }

    @Test
    void requiresLoginAndExplicitConfirmTextAndDeletesCleanAccountSafely() throws Exception {
        String phoneA = "13900009180";
        String phoneB = "13900009182";
        // 9180 为门店 9301 的 STAFF（非 OWNER）：验证门店成员账号可正常自助注销并保留历史数据
        createUser(9681L, "13900009681", "门店主账号9681", null);
        createOwnedStore(9301L, 9681L, "APPROVED", "330000", "330100", "STANDARD", 1);
        createUser(9180L, phoneA, "注销用户A", null);
        createMember(93100L, 9301L, 9180L, "STAFF", "ENABLED", 0, "ORDER_VIEW");
        jdbcTemplate.update("""
                UPDATE sys_user SET wechat_unionid = 'union-del', wechat_openid_mp = 'mp-del',
                       wechat_openid_app = 'app-del' WHERE id = 9180
                """);
        createUser(9182L, phoneB, "保留用户B", null);
        createOwnedStore(9302L, 9182L, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedBizOrder(9701L, "ORD-DEL-HIST", 9301L, "IT-店铺9301", 9180L, "COMPLETED", "CASH",
                "OFFLINE_TRANSFER", null, "张三", "13800001111", "10.00", "0.00", "10.00", "10.00", "0.00",
                "历史订单保留", LocalDateTime.of(2027, 1, 1, 10, 0, 0), LocalDateTime.of(2027, 1, 1, 12, 0, 0));

        // 未登录 → 401；错误/缺失确认字段 → 400，账号不受影响
        HttpResponse<String> anonymous = deleteAccount(null, "DELETE");
        assertEquals(401, anonymous.statusCode(), anonymous.body());
        assertEquals("AUTH_401_001", parse(anonymous.body()).path("code").asText());

        String tokenA = loginAndGetToken(phoneA);
        String tokenB = loginAndGetToken(phoneB);
        HttpResponse<String> wrongConfirm = deleteAccount(tokenA, "delete");
        assertEquals(400, wrongConfirm.statusCode(), wrongConfirm.body());
        assertEquals("COMMON_400_001", parse(wrongConfirm.body()).path("code").asText());
        assertEquals(400, deleteAccount(tokenA, null).statusCode());
        assertEquals("ENABLED", jdbcTemplate.queryForObject(
                "SELECT status FROM sys_user WHERE id = 9180", String.class));
        assertEquals(200, get("/api/v1/auth/me", tokenA).statusCode());

        // 干净账号注销成功
        HttpResponse<String> deleted = deleteAccount(tokenA, "DELETE");
        assertEquals(200, deleted.statusCode(), deleted.body());
        assertEquals("0", parse(deleted.body()).path("code").asText());

        Map<String, Object> row = jdbcTemplate.queryForMap("""
                SELECT status, deleted_at, phone, password_hash, wechat_unionid, wechat_openid_mp, wechat_openid_app
                  FROM sys_user WHERE id = 9180
                """);
        assertNotNull(row);
        assertEquals("DELETED", row.get("status"));
        assertNotNull(row.get("deleted_at"));
        String anonymizedPhone = (String) row.get("phone");
        assertNotEquals(phoneA, anonymizedPhone);
        assertTrue(anonymizedPhone.startsWith("DEL"));
        assertTrue(anonymizedPhone.length() <= 20, "phone 列 VARCHAR(20)，匿名化值不得超长");
        assertEquals("", row.get("password_hash"));
        assertEquals(null, row.get("wechat_unionid"));
        assertEquals(null, row.get("wechat_openid_mp"));
        assertEquals(null, row.get("wechat_openid_app"));

        // 门店成员关系禁用但不删除历史订单
        assertEquals("DISABLED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_store_member WHERE store_id = 9301 AND user_id = 9180", String.class));
        assertEquals(1, jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM biz_order
                 WHERE id = 9701 AND store_id = 9301 AND user_id = 9180 AND status = 'COMPLETED' AND deleted = 0
                """, Integer.class));

        // 旧 token 立即 401；原手机号无法再登录
        HttpResponse<String> oldTokenMe = get("/api/v1/auth/me", tokenA);
        assertEquals(401, oldTokenMe.statusCode(), oldTokenMe.body());
        assertEquals("AUTH_401_001", parse(oldTokenMe.body()).path("code").asText());
        HttpResponse<String> oldLogin = postJson("/api/v1/auth/login",
                "{\"phone\":\"" + phoneA + "\",\"password\":\"" + RAW_PASSWORD + "\"}", null);
        assertEquals(401, oldLogin.statusCode(), oldLogin.body());

        // 不影响其他用户 B
        assertEquals(200, get("/api/v1/auth/me", tokenB).statusCode());
        assertEquals("ENABLED", jdbcTemplate.queryForObject(
                "SELECT status FROM sys_user WHERE id = 9182", String.class));
        assertEquals("ENABLED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_store_member WHERE store_id = 9302 AND user_id = 9182", String.class));
    }

    @Test
    void blocksActiveStoreOwnerUntilStoreDisabled() throws Exception {
        String token = seedOwner(9189L, "13900009189", 9301L);
        HttpResponse<String> blocked = deleteAccount(token, "DELETE");
        assertEquals(409, blocked.statusCode(), blocked.body());
        assertEquals("COMMON_409_001", parse(blocked.body()).path("code").asText());
        assertTrue(blocked.body().contains(OWNER_BLOCK_MESSAGE), blocked.body());
        assertEquals("ENABLED", jdbcTemplate.queryForObject(
                "SELECT status FROM sys_user WHERE id = 9189", String.class));

        jdbcTemplate.update("UPDATE biz_store SET status = 'DISABLED' WHERE id = 9301");
        assertEquals(200, deleteAccount(token, "DELETE").statusCode());
        assertEquals("DELETED", jdbcTemplate.queryForObject(
                "SELECT status FROM sys_user WHERE id = 9189", String.class));
    }

    @Test
    void blocksOwnerWithUnsettledCreditBillUntilSettled() throws Exception {
        String phone = "13900009183";
        String token = seedOwner(9183L, phone, 9301L);
        // 主账号 owner_user_id 已移交他人，但成员关系仍为 OWNER：继续验证账单阻断分支
        createUser(9681L, "13900009681", "门店主账号9681", null);
        jdbcTemplate.update("UPDATE biz_store SET owner_user_id = 9681 WHERE id = 9301");
        seedBill(9801L, 990001L, 9301L, "2027-01", LocalDate.now().plusDays(10),
                "100.00", "0.00", "100.00", "WAIT_REPAYMENT");

        HttpResponse<String> blocked = deleteAccount(token, "DELETE");
        assertEquals(409, blocked.statusCode(), blocked.body());
        assertEquals("COMMON_409_001", parse(blocked.body()).path("code").asText());
        assertTrue(blocked.body().contains("未结清赊销账单"), blocked.body());
        assertEquals("ENABLED", jdbcTemplate.queryForObject(
                "SELECT status FROM sys_user WHERE id = 9183", String.class));

        jdbcTemplate.update("UPDATE biz_credit_bill SET status = 'PART_PAID' WHERE id = 9801");
        assertEquals(409, deleteAccount(token, "DELETE").statusCode());

        jdbcTemplate.update("UPDATE biz_credit_bill SET status = 'SETTLED' WHERE id = 9801");
        assertEquals(200, deleteAccount(token, "DELETE").statusCode());
        assertEquals("DELETED", jdbcTemplate.queryForObject(
                "SELECT status FROM sys_user WHERE id = 9183", String.class));
    }

    @Test
    void blocksOwnerWithUnfinishedOrdersUntilAllTerminal() throws Exception {
        String token = seedOwner(9184L, "13900009184", 9301L);
        createUser(9681L, "13900009681", "门店主账号9681", null);
        jdbcTemplate.update("UPDATE biz_store SET owner_user_id = 9681 WHERE id = 9301");
        seedBizOrder(9702L, "ORD-DEL-OPEN", 9301L, "IT-店铺9301", 9184L, "WAIT_PAY", "CASH",
                "OFFLINE_TRANSFER", null, "李四", "13800002222", "10.00", "0.00", "10.00", "0.00", "0.00",
                "未完结订单", LocalDateTime.of(2027, 1, 1, 10, 0, 0), null);

        for (String status : new String[]{"WAIT_PAY", "WAIT_OWNER_CONFIRM", "PAID_WAIT_PICK",
                "PICKING", "SHIPPED", "REFUNDING"}) {
            jdbcTemplate.update("UPDATE biz_order SET status = ? WHERE id = 9702", status);
            HttpResponse<String> blocked = deleteAccount(token, "DELETE");
            assertEquals(409, blocked.statusCode(), status + " -> " + blocked.body());
            assertEquals("COMMON_409_001", parse(blocked.body()).path("code").asText());
            assertTrue(blocked.body().contains("未完结订单"), blocked.body());
        }
        assertEquals("ENABLED", jdbcTemplate.queryForObject(
                "SELECT status FROM sys_user WHERE id = 9184", String.class));

        jdbcTemplate.update("UPDATE biz_order SET status = 'COMPLETED' WHERE id = 9702");
        assertEquals(200, deleteAccount(token, "DELETE").statusCode());
    }

    @Test
    void blocksOwnerWithInflightReturnUntilCompleted() throws Exception {
        String token = seedOwner(9185L, "13900009185", 9301L);
        createUser(9681L, "13900009681", "门店主账号9681", null);
        jdbcTemplate.update("UPDATE biz_store SET owner_user_id = 9681 WHERE id = 9301");
        seedBizOrder(9703L, "ORD-DEL-RET", 9301L, "IT-店铺9301", 9185L, "COMPLETED", "CASH",
                "OFFLINE_TRANSFER", null, "王五", "13800003333", "10.00", "0.00", "10.00", "10.00", "0.00",
                "售后订单", LocalDateTime.of(2027, 1, 1, 10, 0, 0), LocalDateTime.of(2027, 1, 1, 12, 0, 0));
        jdbcTemplate.update("""
                INSERT INTO biz_return_order (id, return_no, order_id, store_id, user_id, return_type, status)
                VALUES (9601, 'RET-DEL-9601', 9703, 9301, 9185, 'RETURN_GOODS', 'PENDING')
                """);

        for (String status : new String[]{"PENDING", "APPROVED", "GOODS_RECEIVED"}) {
            jdbcTemplate.update("UPDATE biz_return_order SET status = ? WHERE id = 9601", status);
            HttpResponse<String> blocked = deleteAccount(token, "DELETE");
            assertEquals(409, blocked.statusCode(), status + " -> " + blocked.body());
            assertTrue(blocked.body().contains("在途售后单"), blocked.body());
        }
        jdbcTemplate.update("UPDATE biz_return_order SET status = 'COMPLETED' WHERE id = 9601");
        assertEquals(200, deleteAccount(token, "DELETE").statusCode());
    }

    @Test
    void blocksNegativeCommissionAndPendingWithdraw() throws Exception {
        String phone = "13900009186";
        createUser(9186L, phone, "佣金测试", null);
        seedCommissionAccount(9186L, "-5.00", "0.00", "0.00");
        String token = loginAndGetToken(phone);

        HttpResponse<String> negative = deleteAccount(token, "DELETE");
        assertEquals(409, negative.statusCode(), negative.body());
        assertEquals("COMMON_409_001", parse(negative.body()).path("code").asText());
        assertTrue(negative.body().contains("待追偿"));

        jdbcTemplate.update("UPDATE biz_commission_account SET available_balance = 0.00 WHERE user_id = 9186");
        jdbcTemplate.update("""
                INSERT INTO biz_commission_withdraw
                    (id, withdraw_no, user_id, amount, status, idempotent_key, version)
                VALUES (9661, 'WD-DEL-TEST-1', 9186, 10.00, 'PENDING_REVIEW', 'withdraw:9186:DEL-TEST-1', 0)
                """);
        HttpResponse<String> pending = deleteAccount(token, "DELETE");
        assertEquals(409, pending.statusCode(), pending.body());
        assertTrue(pending.body().contains("待审核提现"));
        assertEquals("ENABLED", jdbcTemplate.queryForObject(
                "SELECT status FROM sys_user WHERE id = 9186", String.class));

        jdbcTemplate.update("UPDATE biz_commission_withdraw SET status = 'REJECTED' WHERE id = 9661");
        assertEquals(200, deleteAccount(token, "DELETE").statusCode());
        assertEquals("DELETED", jdbcTemplate.queryForObject(
                "SELECT status FROM sys_user WHERE id = 9186", String.class));
    }

    @Test
    void activeOwnerBlockedAndDistRelationDisabledSoDeletedBeneficiaryGetsNoCommission() throws Exception {
        createAdminUser();
        String adminToken = adminToken();
        createGlobalRule(adminToken, "注销停用测试一级按单", 1, "FIXED_PER_ORDER", "10.00", null, "PROPORTIONAL");

        String phone = "13900009188";
        String token = seedOwner(9188L, phone, 9301L);
        seedRelation(7030L, 9188L, null, "/", 0, "ACTIVE");
        seedRelation(7031L, 9123L, 7030L, "/7030/", 1, "ACTIVE");

        // 在营门店 OWNER 注销被 409 拦截，分销节点保持 ACTIVE
        HttpResponse<String> blocked = deleteAccount(token, "DELETE");
        assertEquals(409, blocked.statusCode(), blocked.body());
        assertTrue(blocked.body().contains(OWNER_BLOCK_MESSAGE), blocked.body());
        assertEquals("ACTIVE", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_dist_relation WHERE id = 7030", String.class));

        // 停用门店后注销成功，分销节点原子置 DISABLED
        jdbcTemplate.update("UPDATE biz_store SET status = 'DISABLED' WHERE id = 9301");
        HttpResponse<String> deleted = deleteAccount(token, "DELETE");
        assertEquals(200, deleted.statusCode(), deleted.body());
        assertEquals("DELETED", jdbcTemplate.queryForObject(
                "SELECT status FROM sys_user WHERE id = 9188", String.class));
        assertEquals("DISABLED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_dist_relation WHERE id = 7030", String.class));

        OrderShippedCommissionItem mainItem = new OrderShippedCommissionItem("NORMAL", 8500L, "测试主品",
                1, bd("10.00"), bd("10.00"));
        LocalDateTime shippedAt = LocalDateTime.now();
        LocalDateTime expireAt = shippedAt.plusDays(15);
        // 下线（9123）出库：受益节点已 DISABLED，不得为已注销用户计提佣金
        commissionAccrualService.onOrderShipped(new OrderShippedCommissionEvent(73201L, "ORD-73201", 9301L, 9188L,
                9123L, 9680L, "CASH", "WECHAT_JSAPI", bd("10.00"), bd("0.00"), bd("10.00"),
                shippedAt, expireAt, List.of(mainItem)));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_dist_commission_ledger WHERE user_id = 9188 AND order_id = 73201"));

        // 即使节点被错误恢复 ACTIVE，用户 status=DELETED 仍必须跳过计提
        jdbcTemplate.update("UPDATE biz_dist_relation SET status = 'ACTIVE' WHERE id = 7030");
        commissionAccrualService.onOrderShipped(new OrderShippedCommissionEvent(73202L, "ORD-73202", 9301L, 9188L,
                9123L, 9680L, "CASH", "WECHAT_JSAPI", bd("10.00"), bd("0.00"), bd("10.00"),
                shippedAt, expireAt, List.of(mainItem)));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_dist_commission_ledger WHERE user_id = 9188 AND order_id = 73202"));
    }
}
