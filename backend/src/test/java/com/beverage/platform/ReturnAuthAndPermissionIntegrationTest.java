package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.net.http.HttpResponse;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 6（部分）：门店跨店 IDOR 403、驳回原因必填、PENDING 撤回释放、后台角色矩阵（普通 ADMIN 不可仓库收货/财务打款）、
 * 赠品欠款接口财务专属 + 退货完成钩子触发。
 */
class ReturnAuthAndPermissionIntegrationTest extends ReturnIntegrationTestSupport {

    @Test
    void storeIdorProtectionRejectFlowAndWithdraw() throws Exception {
        seedCreditBase();
        createAdminUser();
        createUser(OTHER_OWNER, OTHER_OWNER_PHONE, "他店老板", null);
        createOwnedStore(OTHER_STORE, OTHER_OWNER, "APPROVED", "330000", "330100", "STANDARD", 1);
        createUser(9683, "13900009683", "门店店员", null);
        createMember(STORE * 10 + 2, STORE, 9683, "STAFF", "ENABLED", 0, "ORDER_VIEW");
        String ownerToken = loginAndGetToken("13900009681");
        String otherOwnerToken = loginAndGetToken(OTHER_OWNER_PHONE);
        String staffToken = loginAndGetToken("13900009683");
        String adminToken = adminToken();
        String financeToken = financeToken();
        String whToken = loginAndGetToken("13900009680");

        long orderId = createOfflineVerifiedOrder(ownerToken, financeToken, SKU, 2);
        shipOrder(orderId, whToken);
        long itemId = orderItemId(orderId, "NORMAL");
        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "RETURN_GOODS", null, "[]",
                returnItemsJson(itemId, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        long returnId = parse(submitted.body()).path("data").path("id").asLong();

        // 门店 B 对门店 A 订单提交售后 / 查询 / 撤回 → IDOR 403
        HttpResponse<String> crossSubmit = submitReturn(otherOwnerToken, orderId, "RETURN_GOODS", null, "[]",
                returnItemsJson(itemId, 1));
        assertEquals(403, crossSubmit.statusCode(), crossSubmit.body());
        assertEquals("ORDER_403_001", parse(crossSubmit.body()).path("code").asText());
        HttpResponse<String> crossDetail = get("/api/v1/store/returns/" + returnId, otherOwnerToken);
        assertEquals(403, crossDetail.statusCode(), crossDetail.body());
        assertEquals("RETURN_403_001", parse(crossDetail.body()).path("code").asText());
        HttpResponse<String> crossCancel = postEmpty("/api/v1/store/returns/" + returnId + "/cancel",
                otherOwnerToken);
        assertEquals(403, crossCancel.statusCode(), crossCancel.body());
        assertEquals("RETURN_403_001", parse(crossCancel.body()).path("code").asText());
        // 本店 OWNER / STAFF（@RequireStoreMember）可查询本店退货
        assertEquals(200, get("/api/v1/store/returns/" + returnId, ownerToken).statusCode());
        assertEquals(200, get("/api/v1/store/returns/" + returnId, staffToken).statusCode());

        // 驳回：原因必填；驳回后不可再审核/撤回
        HttpResponse<String> blankReason = rejectReturn(adminToken, returnId, "   ");
        assertEquals(400, blankReason.statusCode(), blankReason.body());
        assertEquals("COMMON_400_001", parse(blankReason.body()).path("code").asText());
        HttpResponse<String> rejected = rejectReturn(adminToken, returnId, "超出售后期");
        assertEquals(200, rejected.statusCode(), rejected.body());
        JsonNode rejectedData = parse(rejected.body()).path("data");
        assertEquals("REJECTED", rejectedData.path("status").asText());
        assertEquals("超出售后期", rejectedData.path("auditRemark").asText());
        assertEquals(ADMIN_USER, rejectedData.path("auditBy").asLong());
        assertNotNull(rejectedData.path("auditTime").asText());
        HttpResponse<String> approveRejected = approveReturn(adminToken, returnId);
        assertEquals(409, approveRejected.statusCode(), approveRejected.body());
        assertEquals("RETURN_409_001", parse(approveRejected.body()).path("code").asText());
        HttpResponse<String> cancelRejected = postEmpty("/api/v1/store/returns/" + returnId + "/cancel",
                ownerToken);
        assertEquals(409, cancelRejected.statusCode(), cancelRejected.body());
        assertEquals("RETURN_409_001", parse(cancelRejected.body()).path("code").asText());

        // 驳回释放占用后可重新提交；STAFF 作为门店成员可提交；OWNER 撤回 PENDING 释放占用
        HttpResponse<String> staffSubmitted = submitReturn(staffToken, orderId, "RETURN_GOODS", null, "[]",
                returnItemsJson(itemId, 2));
        assertEquals(200, staffSubmitted.statusCode(), staffSubmitted.body());
        long staffReturnId = parse(staffSubmitted.body()).path("data").path("id").asLong();
        assertEquals(9683L, jdbcTemplate.queryForObject(
                "SELECT user_id FROM biz_return_order WHERE id = ?", Long.class, staffReturnId));
        HttpResponse<String> withdrawn = postEmpty("/api/v1/store/returns/" + staffReturnId + "/cancel",
                ownerToken);
        assertEquals(200, withdrawn.statusCode(), withdrawn.body());
        assertEquals("CANCELLED", parse(withdrawn.body()).path("data").path("status").asText());
        // 撤回后 2 箱释放，可重新申请全部 2 箱
        HttpResponse<String> resubmit = submitReturn(ownerToken, orderId, "RETURN_GOODS", null, "[]",
                returnItemsJson(itemId, 2));
        assertEquals(200, resubmit.statusCode(), resubmit.body());
    }

    @Test
    void adminRoleMatrixSeparatesWarehouseAndFinanceDuties() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        String whToken = loginAndGetToken("13900009680");
        String financeToken = financeToken();

        long orderId = createOfflineVerifiedOrder(ownerToken, financeToken, SKU, 2);
        shipOrder(orderId, whToken);
        long itemId = orderItemId(orderId, "NORMAL");
        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "RETURN_GOODS", null, "[]",
                returnItemsJson(itemId, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        long returnId = parse(submitted.body()).path("data").path("id").asLong();

        // 审核通过仅 SUPER_ADMIN / ADMIN：WAREHOUSE、FINANCE 403
        for (String token : new String[] {whToken, financeToken}) {
            HttpResponse<String> resp = approveReturn(token, returnId);
            assertEquals(403, resp.statusCode(), resp.body());
            assertEquals("AUTH_403_001", parse(resp.body()).path("code").asText());
        }
        HttpResponse<String> approved = approveReturn(adminToken, returnId);
        assertEquals(200, approved.statusCode(), approved.body());
        long returnItemId = parse(approved.body()).path("data").path("items").get(0).path("id").asLong();

        // 仓库收货仅 SUPER_ADMIN / WAREHOUSE：FINANCE 403
        HttpResponse<String> financeReceive = receiveReturn(financeToken, returnId,
                Map.of(returnItemId, "GOOD_STOCK"));
        assertEquals(403, financeReceive.statusCode(), financeReceive.body());
        assertEquals("AUTH_403_001", parse(financeReceive.body()).path("code").asText());
        HttpResponse<String> received = receiveReturn(whToken, returnId, Map.of(returnItemId, "GOOD_STOCK"));
        assertEquals(200, received.statusCode(), received.body());

        // 财务结算仅 SUPER_ADMIN / FINANCE：WAREHOUSE 403
        HttpResponse<String> whSettle = offlineSettle(whToken, returnId, "PREPAY", null);
        assertEquals(403, whSettle.statusCode(), whSettle.body());
        assertEquals("AUTH_403_001", parse(whSettle.body()).path("code").asText());
        // 赠品欠款列表/标记仅 SUPER_ADMIN / FINANCE：ADMIN、WAREHOUSE 403
        for (String token : new String[] {adminToken, whToken}) {
            HttpResponse<String> list = get("/api/v1/admin/returns/gift-debts", token);
            assertEquals(403, list.statusCode(), list.body());
            assertEquals("AUTH_403_001", parse(list.body()).path("code").asText());
            HttpResponse<String> settle = postJson("/api/v1/admin/returns/gift-debts/1/settle",
                    "{\"status\":\"PAID\"}", token);
            assertEquals(403, settle.statusCode(), settle.body());
            assertEquals("AUTH_403_001", parse(settle.body()).path("code").asText());
        }
        assertEquals(200, get("/api/v1/admin/returns/gift-debts", financeToken).statusCode());
        HttpResponse<String> missingDebt = postJson("/api/v1/admin/returns/gift-debts/999999/settle",
                "{\"status\":\"PAID\"}", financeToken);
        assertEquals(404, missingDebt.statusCode(), missingDebt.body());
        assertEquals("RETURN_404_001", parse(missingDebt.body()).path("code").asText());
        // 财务结算成功并触发钩子一次
        HttpResponse<String> settled = offlineSettle(financeToken, returnId, "PREPAY", null);
        assertEquals(200, settled.statusCode(), settled.body());
        assertEquals("COMPLETED", parse(settled.body()).path("data").path("status").asText());
        assertEquals(1, com.beverage.platform.testsupport.TestOrderReturnCompletedHookRecorder.events().size());
        // 普通 ADMIN 不能执行财务打款
        HttpResponse<String> adminSettle = offlineSettle(adminToken, returnId, "PREPAY", null);
        // 已 COMPLETED 幂等返回前先过角色拦截仍应 403（注解在 Controller 方法上拦截）
        assertEquals(403, adminSettle.statusCode(), adminSettle.body());
        assertEquals("AUTH_403_001", parse(adminSettle.body()).path("code").asText());
    }

    @Test
    void inFlightReturnBlocksSelfCancelAndCancelledOrderRejectsApproval() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();

        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        long itemId = orderItemId(orderId, "NORMAL");
        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/damage-cancel.jpg"), returnItemsJson(itemId, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        long returnId = parse(submitted.body()).path("data").path("id").asLong();

        // 存在 PENDING 在途退货：禁止 PAID_WAIT_PICK 订单自助秒退
        HttpResponse<String> blocked = postEmpty("/api/v1/store/orders/" + orderId + "/cancel", ownerToken);
        assertEquals(409, blocked.statusCode(), blocked.body());
        assertEquals("ORDER_409_001", parse(blocked.body()).path("code").asText());
        assertEquals("PAID_WAIT_PICK", orderStatus(orderId));

        // 撤回退货后释放占用，可正常自助秒退（原路退款）
        HttpResponse<String> withdrawn = postEmpty("/api/v1/store/returns/" + returnId + "/cancel", ownerToken);
        assertEquals(200, withdrawn.statusCode(), withdrawn.body());
        stubWechatRefundProcessing("RF-CANCEL-1", 2000, 2000);
        HttpResponse<String> cancelled = postEmpty("/api/v1/store/orders/" + orderId + "/cancel", ownerToken);
        assertEquals(200, cancelled.statusCode(), cancelled.body());
        assertEquals("REFUNDING", orderStatus(orderId));
        assertEquals("SELF_INSTANT_REFUND", jdbcTemplate.queryForObject(
                "SELECT cancel_type FROM biz_order WHERE id = ?", String.class, orderId));

        // 退货 PENDING 期间订单被置为 CANCELLED（模拟异常/外部状态）：审核通过入口重新校验订单状态 → 409 RETURN_409_001
        long orderId2 = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        long itemId2 = orderItemId(orderId2, "NORMAL");
        HttpResponse<String> submitted2 = submitReturn(ownerToken, orderId2, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/damage-cancel2.jpg"), returnItemsJson(itemId2, 1));
        assertEquals(200, submitted2.statusCode(), submitted2.body());
        long returnId2 = parse(submitted2.body()).path("data").path("id").asLong();
        jdbcTemplate.update("UPDATE biz_order SET status = 'CANCELLED' WHERE id = ?", orderId2);
        HttpResponse<String> approveCancelled = approveReturn(adminToken, returnId2);
        assertEquals(409, approveCancelled.statusCode(), approveCancelled.body());
        assertEquals("RETURN_409_001", parse(approveCancelled.body()).path("code").asText());
        assertEquals("PENDING", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_return_order WHERE id = ?", String.class, returnId2));
    }

    @Test
    void hookExceptionIsNotSwallowedAndRollsBackCompletion() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String adminToken = adminToken();
        long orderId = 76099L;
        seedReturnOrder(orderId, "ORD-HOOK-76099", "PAID_WAIT_PICK", "CASH", "WECHAT_JSAPI", "NOT_REQUIRED",
                "0.00", "0.00", "0.00", "0.00");
        jdbcTemplate.update("UPDATE biz_order SET warehouse_id = NULL WHERE id = ?", orderId);
        seedReturnOrderItem(82099L, orderId, "NORMAL", SKU, "0元测试饮料", 1, "0.00", "0.00", null, null);
        HttpResponse<String> submitted = submitReturn(ownerToken, orderId, "DAMAGE_REFUND", null,
                evidenceJson("https://example.com/hook.jpg"), returnItemsJson(82099L, 1));
        assertEquals(200, submitted.statusCode(), submitted.body());
        long returnId = parse(submitted.body()).path("data").path("id").asLong();
        assertEquals(0, bd("0.00").compareTo(bd(parse(submitted.body()).path("data")
                .path("actualRefundAmount").asText())));

        com.beverage.platform.testsupport.TestOrderReturnCompletedHookRecorder.failNext();
        HttpResponse<String> failed = approveReturn(adminToken, returnId);
        assertEquals(500, failed.statusCode(), failed.body());
        assertEquals("PENDING", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_return_order WHERE id = ?", String.class, returnId),
                "钩子异常必须向上传播并回滚审核通过事务");
        assertEquals(0, com.beverage.platform.testsupport.TestOrderReturnCompletedHookRecorder.events().size());

        HttpResponse<String> retry = approveReturn(adminToken, returnId);
        assertEquals(200, retry.statusCode(), retry.body());
        assertEquals("COMPLETED", parse(retry.body()).path("data").path("status").asText());
        assertEquals(1, com.beverage.platform.testsupport.TestOrderReturnCompletedHookRecorder.events().size());
    }
}
