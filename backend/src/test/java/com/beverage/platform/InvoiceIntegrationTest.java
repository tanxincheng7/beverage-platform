package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.testsupport.PaymentTestEnvironment;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 2：发票抬头与开票申请——
 * 企业/专票校验；跨店 IDOR 403；后端按 total_amount - refunded_amount 重算；并发/重复包含同一订单 →
 * 恰 1 笔成功另 1 笔 409 INVOICE_409_001；驳回释放订单可重提；财务非法非 PDF 被拒、合法 %PDF- 置 ISSUED；非财务 403。
 */
class InvoiceIntegrationTest extends SfaInvoiceExportTestSupport {

    private static final long OWNER_A = 9110L;
    private static final String OWNER_A_PHONE = "13900009110";
    private static final long STAFF_A = 9111L;
    private static final String STAFF_A_PHONE = "13900009111";
    private static final long OWNER_B = 9112L;
    private static final String OWNER_B_PHONE = "13900009112";
    private static final long STORE_A = 9230L;
    private static final long STORE_B = 9231L;

    private void seedInvoiceBase() {
        seedCreditBase();
        createUser(OWNER_A, OWNER_A_PHONE, "门店老板A", null, "STORE_OWNER");
        createUser(STAFF_A, STAFF_A_PHONE, "门店店员A", null, "STORE_STAFF");
        createUser(OWNER_B, OWNER_B_PHONE, "门店老板B", null, "STORE_OWNER");
        createOwnedStore(STORE_A, OWNER_A, "APPROVED", "330000", "330100", "STANDARD", 1);
        createMember(STORE_A * 10 + 2, STORE_A, STAFF_A, "STAFF", "ENABLED", 0, "ORDER_VIEW");
        createOwnedStore(STORE_B, OWNER_B, "APPROVED", "310000", "310100", "STANDARD", 1);
    }

    private HttpResponse<String> createTitle(String token, String titleType, String name, String taxNo,
                                             boolean fullSpecial, int isDefault) throws Exception {
        StringBuilder body = new StringBuilder("{\"titleType\":\"").append(titleType)
                .append("\",\"titleName\":\"").append(name).append("\",\"isDefault\":").append(isDefault);
        if (taxNo != null) {
            body.append(",\"taxNo\":\"").append(taxNo).append("\"");
        }
        if (fullSpecial) {
            body.append(",\"bankName\":\"工商银行杭州分行\",\"bankAccount\":\"6222020202021234\","
                    + "\"address\":\"杭州市西湖区文三路1号\",\"phone\":\"0571-88888888\",\"email\":\"invoice@example.com\"");
        }
        body.append("}");
        return postJson("/api/v1/store/invoice-titles", body.toString(), token);
    }

    private long createSpecialTitle(String ownerToken) throws Exception {
        HttpResponse<String> resp = createTitle(ownerToken, "ENTERPRISE", "杭州饮料商贸有限公司",
                "91330100MA2XXXXX01", true, 0);
        assertEquals(200, resp.statusCode(), resp.body());
        return parse(resp.body()).path("data").path("id").asLong();
    }

    @Test
    void titleValidationOwnershipIsolationStaffPermissionsAndDefaultExclusive() throws Exception {
        seedInvoiceBase();
        String ownerAToken = loginAndGetToken(OWNER_A_PHONE);
        String staffAToken = loginAndGetToken(STAFF_A_PHONE);
        String ownerBToken = loginAndGetToken(OWNER_B_PHONE);

        HttpResponse<String> badEnterprise = createTitle(ownerAToken, "ENTERPRISE", "无税号企业", null, false, 0);
        assertEquals(422, badEnterprise.statusCode(), badEnterprise.body());
        assertEquals("INVOICE_422_001", parse(badEnterprise.body()).path("code").asText());
        HttpResponse<String> tooLongName = createTitle(ownerAToken, "PERSONAL", "A".repeat(129), null, false, 0);
        assertEquals(400, tooLongName.statusCode(), tooLongName.body());
        assertEquals("COMMON_400_001", parse(tooLongName.body()).path("code").asText());
        HttpResponse<String> tooLongBank = postJson("/api/v1/store/invoice-titles",
                "{\"titleType\":\"ENTERPRISE\",\"titleName\":\"超长开户行企业\",\"taxNo\":\"91330100MA2XXXXX01\","
                        + "\"bankName\":\"" + "B".repeat(65) + "\"}", ownerAToken);
        assertEquals(400, tooLongBank.statusCode(), tooLongBank.body());

        HttpResponse<String> personal1 = createTitle(ownerAToken, "PERSONAL", "个人抬头一", null, false, 1);
        assertEquals(200, personal1.statusCode(), personal1.body());
        long personal1Id = parse(personal1.body()).path("data").path("id").asLong();
        HttpResponse<String> enterprise = createTitle(ownerAToken, "ENTERPRISE", "杭州饮料商贸有限公司",
                "91330100MA2XXXXX01", true, 0);
        assertEquals(200, enterprise.statusCode(), enterprise.body());
        long enterpriseId = parse(enterprise.body()).path("data").path("id").asLong();
        HttpResponse<String> personal2 = createTitle(ownerAToken, "PERSONAL", "个人抬头二", null, false, 1);
        assertEquals(200, personal2.statusCode(), personal2.body());
        long personal2Id = parse(personal2.body()).path("data").path("id").asLong();

        // 门店成员可读，仅 OWNER 可写
        HttpResponse<String> staffList = get("/api/v1/store/invoice-titles", staffAToken);
        assertEquals(200, staffList.statusCode(), staffList.body());
        assertEquals(3, parse(staffList.body()).path("data").size());
        int defaults = 0;
        for (JsonNode n : parse(staffList.body()).path("data")) {
            if (n.path("isDefault").asInt() == 1) {
                defaults++;
                assertEquals(personal2Id, n.path("id").asLong(), "默认抬头应仅剩最新设置的一条");
            }
        }
        assertEquals(1, defaults);
        HttpResponse<String> staffCreate = createTitle(staffAToken, "PERSONAL", "店员无权新增", null, false, 0);
        assertEquals(403, staffCreate.statusCode(), staffCreate.body());
        assertEquals("AUTH_403_002", parse(staffCreate.body()).path("code").asText());

        // 跨门店 IDOR：列表互不可见，按 ID 读写删一律 403 AUTH_403_001
        HttpResponse<String> otherList = get("/api/v1/store/invoice-titles", ownerBToken);
        assertEquals(200, otherList.statusCode(), otherList.body());
        assertEquals(0, parse(otherList.body()).path("data").size());
        HttpResponse<String> crossUpdate = putJson("/api/v1/store/invoice-titles/" + personal1Id,
                "{\"titleType\":\"PERSONAL\",\"titleName\":\"篡改\"}", ownerBToken);
        assertEquals(403, crossUpdate.statusCode(), crossUpdate.body());
        assertEquals("AUTH_403_001", parse(crossUpdate.body()).path("code").asText());
        HttpResponse<String> crossDelete = deleteReq("/api/v1/store/invoice-titles/" + enterpriseId, ownerBToken);
        assertEquals(403, crossDelete.statusCode(), crossDelete.body());
        assertEquals("AUTH_403_001", parse(crossDelete.body()).path("code").asText());

        HttpResponse<String> deleted = deleteReq("/api/v1/store/invoice-titles/" + personal1Id, ownerAToken);
        assertEquals(200, deleted.statusCode(), deleted.body());
        HttpResponse<String> afterDelete = get("/api/v1/store/invoice-titles", ownerAToken);
        assertEquals(200, afterDelete.statusCode(), afterDelete.body());
        assertEquals(2, parse(afterDelete.body()).path("data").size());
        assertTrue(!afterDelete.body().contains("个人抬头一"), "逻辑删除后列表不应再出现已删抬头");
    }

    @Test
    void invoiceRequestRecalculatesAmountRejectsInvalidOrdersAndFinanceWorkflow() throws Exception {
        seedInvoiceBase();
        String ownerAToken = loginAndGetToken(OWNER_A_PHONE);
        String ownerBToken = loginAndGetToken(OWNER_B_PHONE);
        String staffAToken = loginAndGetToken(STAFF_A_PHONE);
        String financeToken = financeToken();
        String warehouseToken = loginAndGetToken("13900009680");
        long titleId = createSpecialTitle(ownerAToken);
        long personalTitleId = parse(createTitle(ownerAToken, "PERSONAL", "个人抬头", null, false, 0).body())
                .path("data").path("id").asLong();

        LocalDateTime now = LocalDateTime.now();
        seedBizOrder(74401L, "ORD-74401", STORE_A, "IT-店铺9230", OWNER_A, "PAID_WAIT_PICK", "CASH",
                "WECHAT_JSAPI", null, "张三", "13800001111", "120.00", "0.00", "120.00", "120.00", "20.00", null,
                now, null);
        seedBizOrder(74402L, "ORD-74402", STORE_A, "IT-店铺9230", OWNER_A, "SHIPPED", "CASH",
                "WECHAT_JSAPI", null, "张三", "13800001111", "50.00", "0.00", "50.00", "50.00", "0.00", null,
                now, now);
        seedBizOrder(74403L, "ORD-74403", STORE_A, "IT-店铺9230", OWNER_A, "WAIT_PAY", "CASH",
                "WECHAT_JSAPI", null, "张三", "13800001111", "100.00", "0.00", "100.00", "0.00", "0.00", null,
                now, null);
        seedBizOrder(74404L, "ORD-74404", STORE_B, "IT-店铺9231", OWNER_B, "SHIPPED", "CASH",
                "WECHAT_JSAPI", null, "李四", "13800002222", "80.00", "0.00", "80.00", "80.00", "0.00", null,
                now, now);
        seedBizOrder(74405L, "ORD-74405", STORE_A, "IT-店铺9230", OWNER_A, "COMPLETED", "CASH",
                "WECHAT_JSAPI", null, "张三", "13800001111", "80.00", "0.00", "80.00", "80.00", "80.00", null,
                now, now);
        seedBizOrder(74406L, "ORD-74406", STORE_A, "IT-店铺9230", OWNER_A, "SHIPPED", "CASH",
                "WECHAT_JSAPI", null, "张三", "13800001111", "60.00", "0.00", "60.00", "60.00", "0.00", null,
                now, now);

        // 后端忽略前端 totalAmount=0.01，按 (120-20)+(50-0)=150.00 重算
        HttpResponse<String> submitted = postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + titleId + ",\"orderIds\":[74402,74401],\"invoiceType\":\"SPECIAL\","
                        + "\"remark\":\"专票申请\",\"totalAmount\":\"0.01\"}", ownerAToken);
        assertEquals(200, submitted.statusCode(), submitted.body());
        JsonNode data = parse(submitted.body()).path("data");
        long requestId = data.path("id").asLong();
        assertMoneyText("150.00", data.path("totalAmount").asText(), "后端重算开票金额");
        assertEquals("SUBMITTED", data.path("status").asText());
        assertEquals("SPECIAL", data.path("invoiceType").asText());
        assertEquals(2, data.path("orderIds").size());
        assertMoneyText("150.00", dec("SELECT total_amount FROM biz_invoice_request WHERE id = ?", requestId)
                .toPlainString(), "DB 落库金额");
        assertEquals(2, count("SELECT COUNT(*) FROM biz_invoice_request_order WHERE request_id = ?", requestId));

        // 重复提交包含同一订单 → 409 INVOICE_409_001
        HttpResponse<String> duplicate = postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + titleId + ",\"orderIds\":[74401,74402],\"invoiceType\":\"SPECIAL\"}", ownerAToken);
        assertEquals(409, duplicate.statusCode(), duplicate.body());
        assertEquals("INVOICE_409_001", parse(duplicate.body()).path("code").asText());
        HttpResponse<String> overlap = postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + titleId + ",\"orderIds\":[74402],\"invoiceType\":\"NORMAL\"}", ownerAToken);
        assertEquals(409, overlap.statusCode(), overlap.body());
        assertEquals("INVOICE_409_001", parse(overlap.body()).path("code").asText());

        // 跨店选单 403；未支付/全额退款 422；专票个人抬头 422；STAFF 提交 403 AUTH_403_002
        HttpResponse<String> crossOrder = postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + titleId + ",\"orderIds\":[74404],\"invoiceType\":\"NORMAL\"}", ownerAToken);
        assertEquals(403, crossOrder.statusCode(), crossOrder.body());
        assertEquals("AUTH_403_001", parse(crossOrder.body()).path("code").asText());
        HttpResponse<String> unpaid = postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + titleId + ",\"orderIds\":[74403],\"invoiceType\":\"NORMAL\"}", ownerAToken);
        assertEquals(422, unpaid.statusCode(), unpaid.body());
        assertEquals("INVOICE_422_001", parse(unpaid.body()).path("code").asText());
        HttpResponse<String> fullRefund = postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + titleId + ",\"orderIds\":[74405],\"invoiceType\":\"NORMAL\"}", ownerAToken);
        assertEquals(422, fullRefund.statusCode(), fullRefund.body());
        HttpResponse<String> personalSpecial = postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + personalTitleId + ",\"orderIds\":[74406],\"invoiceType\":\"SPECIAL\"}",
                ownerAToken);
        assertEquals(422, personalSpecial.statusCode(), personalSpecial.body());
        assertEquals("INVOICE_422_001", parse(personalSpecial.body()).path("code").asText());
        HttpResponse<String> staffSubmit = postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + titleId + ",\"orderIds\":[74406],\"invoiceType\":\"NORMAL\"}", staffAToken);
        assertEquals(403, staffSubmit.statusCode(), staffSubmit.body());
        assertEquals("AUTH_403_002", parse(staffSubmit.body()).path("code").asText());

        // 跨店查单 403
        HttpResponse<String> crossGet = get("/api/v1/store/invoice-requests/" + requestId, ownerBToken);
        assertEquals(403, crossGet.statusCode(), crossGet.body());
        assertEquals("AUTH_403_001", parse(crossGet.body()).path("code").asText());
        HttpResponse<String> ownGet = get("/api/v1/store/invoice-requests/" + requestId, ownerAToken);
        assertEquals(200, ownGet.statusCode(), ownGet.body());

        // 非财务审批 403 AUTH_403_001
        HttpResponse<String> warehouseDenied = postJson("/api/v1/admin/invoice-requests/" + requestId + "/process",
                "{}", warehouseToken);
        assertEquals(403, warehouseDenied.statusCode(), warehouseDenied.body());
        assertEquals("AUTH_403_001", parse(warehouseDenied.body()).path("code").asText());

        // 财务受理 PROCESSING（幂等）
        HttpResponse<String> processed = postJson("/api/v1/admin/invoice-requests/" + requestId + "/process",
                "{}", financeToken);
        assertEquals(200, processed.statusCode(), processed.body());
        assertEquals("PROCESSING", parse(processed.body()).path("data").path("status").asText());
        HttpResponse<String> processedAgain = postJson("/api/v1/admin/invoice-requests/" + requestId + "/process",
                "{}", financeToken);
        assertEquals(200, processedAgain.statusCode(), processedAgain.body());
        assertEquals("PROCESSING", parse(processedAgain.body()).path("data").path("status").asText());

        // 非法非 PDF 被拒，状态仍 PROCESSING
        HttpResponse<String> badPdf = postMultipart("/api/v1/admin/invoice-requests/" + requestId + "/issue",
                financeToken, Map.of("invoiceNo", "FP20261231001"), "file", "bad.pdf", "application/pdf",
                "not a pdf at all".getBytes(StandardCharsets.UTF_8));
        assertEquals(400, badPdf.statusCode(), badPdf.body());
        assertEquals("PROCESSING", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_invoice_request WHERE id = ?", String.class, requestId));
        // 缺发票号
        byte[] pdfBytes = "%PDF-1.4\n% test invoice\n%%EOF\n".getBytes(StandardCharsets.UTF_8);
        HttpResponse<String> missingNo = postMultipart("/api/v1/admin/invoice-requests/" + requestId + "/issue",
                financeToken, Map.of(), "file", "invoice.pdf", "application/pdf", pdfBytes);
        assertEquals(400, missingNo.statusCode(), missingNo.body());

        // 合法 %PDF- 置 ISSUED 并经对象存储落盘
        HttpResponse<String> issued = postMultipart("/api/v1/admin/invoice-requests/" + requestId + "/issue",
                financeToken, Map.of("invoiceNo", "FP20261231001"), "file", "invoice.pdf", "application/pdf",
                pdfBytes);
        assertEquals(200, issued.statusCode(), issued.body());
        JsonNode issuedData = parse(issued.body()).path("data");
        assertEquals("ISSUED", issuedData.path("status").asText());
        assertEquals("FP20261231001", issuedData.path("invoiceNo").asText());
        assertEquals(FINANCE_USER, issuedData.path("handleBy").asLong());
        String pdfKey = issuedData.path("invoicePdfUrl").asText();
        assertTrue(pdfKey.startsWith("invoice/" + requestId + "/") && pdfKey.endsWith(".pdf"));
        assertEquals(pdfBytes.length, objectStorage.getObject(pdfKey).length);
        HttpResponse<String> rejectIssued = postJson("/api/v1/admin/invoice-requests/" + requestId + "/reject",
                "{\"reason\":\"已开票不可驳回\"}", financeToken);
        assertEquals(409, rejectIssued.statusCode(), rejectIssued.body());
        assertEquals("INVOICE_409_001", parse(rejectIssued.body()).path("code").asText());
        HttpResponse<String> reissue = postMultipart("/api/v1/admin/invoice-requests/" + requestId + "/issue",
                financeToken, Map.of("invoiceNo", "FP20261231002"), "file", "invoice2.pdf", "application/pdf",
                pdfBytes);
        assertEquals(409, reissue.statusCode(), reissue.body());
        assertEquals("INVOICE_409_001", parse(reissue.body()).path("code").asText());

        // 驳回释放订单：空白原因 400；合法驳回删除关联；同订单可重新申请；PROCESSING 也可驳回
        HttpResponse<String> rejectReq = postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + titleId + ",\"orderIds\":[74406],\"invoiceType\":\"NORMAL\"}", ownerAToken);
        assertEquals(200, rejectReq.statusCode(), rejectReq.body());
        long rejectRequestId = parse(rejectReq.body()).path("data").path("id").asLong();
        HttpResponse<String> blankReason = postJson("/api/v1/admin/invoice-requests/" + rejectRequestId + "/reject",
                "{\"reason\":\"  \"}", financeToken);
        assertEquals(400, blankReason.statusCode(), blankReason.body());
        HttpResponse<String> rejected = postJson("/api/v1/admin/invoice-requests/" + rejectRequestId + "/reject",
                "{\"reason\":\"抬头有误\"}", financeToken);
        assertEquals(200, rejected.statusCode(), rejected.body());
        assertEquals("REJECTED", parse(rejected.body()).path("data").path("status").asText());
        assertEquals("抬头有误", parse(rejected.body()).path("data").path("rejectReason").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM biz_invoice_request_order WHERE request_id = ?", rejectRequestId));
        HttpResponse<String> resubmit = postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + titleId + ",\"orderIds\":[74406],\"invoiceType\":\"NORMAL\"}", ownerAToken);
        assertEquals(200, resubmit.statusCode(), resubmit.body());
        long resubmittedId = parse(resubmit.body()).path("data").path("id").asLong();
        postJson("/api/v1/admin/invoice-requests/" + resubmittedId + "/process", "{}", financeToken);
        HttpResponse<String> rejectProcessing = postJson("/api/v1/admin/invoice-requests/" + resubmittedId + "/reject",
                "{\"reason\":\"受理后驳回\"}", financeToken);
        assertEquals(200, rejectProcessing.statusCode(), rejectProcessing.body());
        assertEquals("REJECTED", parse(rejectProcessing.body()).path("data").path("status").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM biz_invoice_request_order WHERE order_id = 74406"));
        HttpResponse<String> rejectReplay = postJson("/api/v1/admin/invoice-requests/" + resubmittedId + "/reject",
                "{\"reason\":\"再次驳回\"}", financeToken);
        assertEquals(409, rejectReplay.statusCode(), rejectReplay.body());
        assertEquals("INVOICE_409_001", parse(rejectReplay.body()).path("code").asText());
    }

    @Test
    void returnBlockedByActiveInvoiceAndInvoiceProcessIssueRejectWhenNetAmountDrops() throws Exception {
        seedInvoiceBase();
        createAdminUser();
        String ownerAToken = loginAndGetToken(OWNER_A_PHONE);
        String financeToken = financeToken();
        String adminToken = adminToken();
        long titleId = createSpecialTitle(ownerAToken);
        LocalDateTime now = LocalDateTime.now();

        seedBizOrder(74420L, "ORD-74420", STORE_A, "IT-店铺9230", OWNER_A, "SHIPPED", "CASH",
                "WECHAT_JSAPI", null, "张三", "13800001111", "100.00", "0.00", "100.00", "100.00", "0.00", null,
                now, now);
        seedOrderItem(74620L, 74420L, "NORMAL", 8500L, "开票测试饮料", 10, "10.00", "100.00");
        seedBizOrder(74421L, "ORD-74421", STORE_A, "IT-店铺9230", OWNER_A, "SHIPPED", "CASH",
                "WECHAT_JSAPI", null, "张三", "13800001111", "100.00", "0.00", "100.00", "100.00", "0.00", null,
                now, now);
        seedOrderItem(74621L, 74421L, "NORMAL", 8500L, "开票测试饮料2", 10, "10.00", "100.00");

        HttpResponse<String> submitted = postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + titleId + ",\"orderIds\":[74420],\"invoiceType\":\"NORMAL\"}", ownerAToken);
        assertEquals(200, submitted.statusCode(), submitted.body());
        long requestId = parse(submitted.body()).path("data").path("id").asLong();

        // 存在有效开票申请时退货提交被拦截 409 RETURN_409_001
        HttpResponse<String> returnBlocked = postJson("/api/v1/store/returns",
                "{\"orderId\":74420,\"returnType\":\"DAMAGE_REFUND\",\"reason\":\"破损\",\"description\":\"破损\","
                        + "\"evidenceImages\":[\"https://example.com/invoice-block.jpg\"],"
                        + "\"items\":[{\"orderItemId\":74620,\"qty\":1}]}", ownerAToken);
        assertEquals(409, returnBlocked.statusCode(), returnBlocked.body());
        assertEquals("RETURN_409_001", parse(returnBlocked.body()).path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM biz_return_order WHERE order_id = 74420"));

        // 售后退款导致订单净可开票额由 100 降至 20：财务 process 被拦截 409 INVOICE_409_001
        jdbcTemplate.update("UPDATE biz_order SET refunded_amount = 80.00 WHERE id = 74420");
        HttpResponse<String> processBlocked = postJson("/api/v1/admin/invoice-requests/" + requestId + "/process",
                "{}", financeToken);
        assertEquals(409, processBlocked.statusCode(), processBlocked.body());
        assertEquals("INVOICE_409_001", parse(processBlocked.body()).path("code").asText());
        assertEquals("SUBMITTED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_invoice_request WHERE id = ?", String.class, requestId));

        // 恢复正常后 process 成功；出票前再次发生退款 → markIssued 同样拦截 409
        jdbcTemplate.update("UPDATE biz_order SET refunded_amount = 0.00 WHERE id = 74420");
        HttpResponse<String> processed = postJson("/api/v1/admin/invoice-requests/" + requestId + "/process",
                "{}", financeToken);
        assertEquals(200, processed.statusCode(), processed.body());
        jdbcTemplate.update("UPDATE biz_order SET refunded_amount = 80.00 WHERE id = 74420");
        HttpResponse<String> issueBlocked = postMultipart("/api/v1/admin/invoice-requests/" + requestId + "/issue",
                financeToken, Map.of("invoiceNo", "FP-DROP-001"), "file", "invoice.pdf", "application/pdf",
                "%PDF-1.4\n%%EOF\n".getBytes(StandardCharsets.UTF_8));
        assertEquals(409, issueBlocked.statusCode(), issueBlocked.body());
        assertEquals("INVOICE_409_001", parse(issueBlocked.body()).path("code").asText());
        assertEquals("PROCESSING", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_invoice_request WHERE id = ?", String.class, requestId));

        // 反向：存在在途退货时不得提交开票申请；已存在有效开票申请时审核通过退货同样被拦截
        HttpResponse<String> pendingReturn = postJson("/api/v1/store/returns",
                "{\"orderId\":74421,\"returnType\":\"DAMAGE_REFUND\",\"reason\":\"破损\",\"description\":\"破损\","
                        + "\"evidenceImages\":[\"https://example.com/invoice-block2.jpg\"],"
                        + "\"items\":[{\"orderItemId\":74621,\"qty\":1}]}", ownerAToken);
        assertEquals(200, pendingReturn.statusCode(), pendingReturn.body());
        long pendingReturnId = parse(pendingReturn.body()).path("data").path("id").asLong();
        HttpResponse<String> invoiceBlockedByReturn = postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + titleId + ",\"orderIds\":[74421],\"invoiceType\":\"NORMAL\"}", ownerAToken);
        assertEquals(409, invoiceBlockedByReturn.statusCode(), invoiceBlockedByReturn.body());
        assertEquals("INVOICE_409_001", parse(invoiceBlockedByReturn.body()).path("code").asText());
        // 模拟并发/历史遗留的有效开票申请已存在，退货审核通过入口必须再次拦截
        jdbcTemplate.update("""
                INSERT INTO biz_invoice_request
                    (id, request_no, user_id, store_id, title_id, order_ids, total_amount, invoice_type,
                     status, idempotent_key)
                VALUES (97001, 'INV97001', ?, ?, ?, '[74421]', 100.00, 'NORMAL', 'SUBMITTED', 'invoice:race-97001')
                """, OWNER_A, STORE_A, titleId);
        jdbcTemplate.update("""
                INSERT INTO biz_invoice_request_order
                    (id, request_id, order_id, store_id, invoiced_amount)
                VALUES (97002, 97001, 74421, ?, 100.00)
                """, STORE_A);
        HttpResponse<String> approveBlocked = postJson("/api/v1/admin/returns/" + pendingReturnId + "/approve",
                "{\"remark\":\"ok\"}", adminToken);
        assertEquals(409, approveBlocked.statusCode(), approveBlocked.body());
        assertEquals("RETURN_409_001", parse(approveBlocked.body()).path("code").asText());
        assertEquals("PENDING", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_return_order WHERE id = ?", String.class, pendingReturnId));

        // RETURN_GOODS 已审核通过但仓库尚未确认收货（refunded_amount 仍为 0）时间窗内也禁止开票
        seedBizOrder(74422L, "ORD-74422", STORE_A, "IT-店铺9230", OWNER_A, "SHIPPED", "CASH",
                "WECHAT_JSAPI", null, "张三", "13800001111", "100.00", "0.00", "100.00", "100.00", "0.00", null,
                now, now);
        seedOrderItem(74622L, 74422L, "NORMAL", 8500L, "开票测试饮料3", 10, "10.00", "100.00");
        HttpResponse<String> returnGoods = postJson("/api/v1/store/returns",
                "{\"orderId\":74422,\"returnType\":\"RETURN_GOODS\",\"reason\":\"滞销\",\"description\":\"整箱\","
                        + "\"items\":[{\"orderItemId\":74622,\"qty\":1}]}", ownerAToken);
        assertEquals(200, returnGoods.statusCode(), returnGoods.body());
        long returnGoodsId = parse(returnGoods.body()).path("data").path("id").asLong();
        HttpResponse<String> approvedGoods = postJson("/api/v1/admin/returns/" + returnGoodsId + "/approve",
                "{\"remark\":\"同意\"}", adminToken);
        assertEquals(200, approvedGoods.statusCode(), approvedGoods.body());
        assertEquals("APPROVED", parse(approvedGoods.body()).path("data").path("status").asText());
        assertMoneyText("0.00", dec("SELECT refunded_amount FROM biz_order WHERE id = 74422").toPlainString(),
                "RETURN_GOODS 未收货前 refunded_amount 仍为 0");
        HttpResponse<String> blockedAfterApprovedReturn = postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + titleId + ",\"orderIds\":[74422],\"invoiceType\":\"NORMAL\"}", ownerAToken);
        assertEquals(409, blockedAfterApprovedReturn.statusCode(), blockedAfterApprovedReturn.body());
        assertEquals("INVOICE_409_001", parse(blockedAfterApprovedReturn.body()).path("code").asText());
    }

    @Test
    void concurrentRequestsContainingSameOrderOnlyOneSucceeds() throws Exception {
        seedInvoiceBase();
        String ownerAToken = loginAndGetToken(OWNER_A_PHONE);
        long titleId = createSpecialTitle(ownerAToken);
        LocalDateTime now = LocalDateTime.now();
        seedBizOrder(74410L, "ORD-74410", STORE_A, "IT-店铺9230", OWNER_A, "SHIPPED", "CASH",
                "WECHAT_JSAPI", null, "张三", "13800001111", "40.00", "0.00", "40.00", "40.00", "0.00", null,
                now, now);
        seedBizOrder(74411L, "ORD-74411", STORE_A, "IT-店铺9230", OWNER_A, "SHIPPED", "CASH",
                "WECHAT_JSAPI", null, "张三", "13800001111", "25.00", "0.00", "25.00", "25.00", "0.00", null,
                now, now);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<HttpResponse<String>> first = pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return postJson("/api/v1/store/invoice-requests",
                        "{\"titleId\":" + titleId + ",\"orderIds\":[74410],\"invoiceType\":\"NORMAL\"}", ownerAToken);
            });
            Future<HttpResponse<String>> second = pool.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return postJson("/api/v1/store/invoice-requests",
                        "{\"titleId\":" + titleId + ",\"orderIds\":[74410,74411],\"invoiceType\":\"NORMAL\"}",
                        ownerAToken);
            });
            start.countDown();
            HttpResponse<String> r1 = first.get(30, TimeUnit.SECONDS);
            HttpResponse<String> r2 = second.get(30, TimeUnit.SECONDS);
            int successes = (r1.statusCode() == 200 ? 1 : 0) + (r2.statusCode() == 200 ? 1 : 0);
            int conflicts = (r1.statusCode() == 409 ? 1 : 0) + (r2.statusCode() == 409 ? 1 : 0);
            assertEquals(1, successes, "并发包含同一订单的申请恰 1 笔成功: r1=" + r1.body() + " r2=" + r2.body());
            assertEquals(1, conflicts, "另 1 笔必须 409: r1=" + r1.body() + " r2=" + r2.body());
            HttpResponse<String> loser = r1.statusCode() == 409 ? r1 : r2;
            assertEquals("INVOICE_409_001", parse(loser.body()).path("code").asText());
            assertEquals(1, count("SELECT COUNT(*) FROM biz_invoice_request_order WHERE order_id = 74410"));
        } finally {
            pool.shutdownNow();
        }
        assertTrue(!parse(get("/api/v1/store/invoice-requests", ownerAToken).body()).path("data").isEmpty());
    }

    @Test
    void issuedInvoiceReturnStaysBlockedUntilFinanceRedFlushReleasesOrder() throws Exception {
        seedCreditBase();
        createAdminUser();
        String ownerToken = loginAndGetToken("13900009681");
        String financeToken = financeToken();
        String adminToken = adminToken();
        String warehouseToken = loginAndGetToken("13900009680");

        HttpResponse<String> titleResp = createTitle(ownerToken, "PERSONAL", "红冲测试抬头", null, false, 1);
        assertEquals(200, titleResp.statusCode(), titleResp.body());
        long titleId = parse(titleResp.body()).path("data").path("id").asLong();

        long orderId = createPaidOrderViaWechat(ownerToken, 2, "WECHAT_JSAPI");
        assertEquals(200, postEmpty("/api/v1/admin/orders/" + orderId + "/start-picking", warehouseToken).statusCode());
        assertEquals(200, postJson("/api/v1/admin/orders/" + orderId + "/ship", "{}", warehouseToken).statusCode());
        long itemId = jdbcTemplate.queryForObject(
                "SELECT id FROM biz_order_item WHERE order_id = ? AND item_type = 'NORMAL' LIMIT 1", Long.class, orderId);
        String returnBody = "{\"orderId\":" + orderId + ",\"returnType\":\"RETURN_GOODS\",\"reason\":\"滞销\","
                + "\"description\":\"整箱退货\",\"items\":[{\"orderItemId\":" + itemId + ",\"qty\":1}]}";

        // 正常提交 → 财务受理 → 出票 ISSUED
        HttpResponse<String> submitted = postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + titleId + ",\"orderIds\":[" + orderId + "],\"invoiceType\":\"NORMAL\"}", ownerToken);
        assertEquals(200, submitted.statusCode(), submitted.body());
        long requestId = parse(submitted.body()).path("data").path("id").asLong();
        assertEquals(200, postJson("/api/v1/admin/invoice-requests/" + requestId + "/process", "{}", financeToken)
                .statusCode());
        HttpResponse<String> issued = postMultipart("/api/v1/admin/invoice-requests/" + requestId + "/issue",
                financeToken, Map.of("invoiceNo", "FP-BLUE-R2-001"), "file", "invoice.pdf", "application/pdf",
                "%PDF-1.4\n%%EOF\n".getBytes(StandardCharsets.UTF_8));
        assertEquals(200, issued.statusCode(), issued.body());
        assertEquals("ISSUED", parse(issued.body()).path("data").path("status").asText());

        // 已开蓝票未红冲：退货被拦 409 RETURN_409_001，财务驳回同样被拒 409 INVOICE_409_001
        HttpResponse<String> blocked = postJson("/api/v1/store/returns", returnBody, ownerToken);
        assertEquals(409, blocked.statusCode(), blocked.body());
        assertEquals("RETURN_409_001", parse(blocked.body()).path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM biz_return_order WHERE order_id = ?", orderId));
        HttpResponse<String> rejectIssued = postJson("/api/v1/admin/invoice-requests/" + requestId + "/reject",
                "{\"reason\":\"尝试驳回已开票申请\"}", financeToken);
        assertEquals(409, rejectIssued.statusCode(), rejectIssued.body());
        assertEquals("INVOICE_409_001", parse(rejectIssued.body()).path("code").asText());

        // 非财务调用红冲 403；缺红字票号/原因 400
        String redFlushUrl = "/api/v1/admin/invoices/" + requestId + "/red-flush";
        HttpResponse<String> forbidden = postJson(redFlushUrl,
                "{\"redInvoiceNo\":\"RED-R2-001\",\"reason\":\"客户退货红冲\"}", warehouseToken);
        assertEquals(403, forbidden.statusCode(), forbidden.body());
        assertEquals("AUTH_403_001", parse(forbidden.body()).path("code").asText());
        assertEquals(400, postJson(redFlushUrl, "{\"reason\":\"缺少红字票号\"}", financeToken).statusCode());
        assertEquals(400, postJson(redFlushUrl, "{\"redInvoiceNo\":\"RED-R2-001\"}", financeToken).statusCode());
        assertEquals("ISSUED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_invoice_request WHERE id = ?", String.class, requestId));

        // 财务录入红字发票红冲成功：RED_FLUSHED、结构化审计、关联释放、幂等键释放
        HttpResponse<String> flushed = postJson(redFlushUrl,
                "{\"redInvoiceNo\":\"RED-R2-001\",\"reason\":\"客户退货红冲\"}", financeToken);
        assertEquals(200, flushed.statusCode(), flushed.body());
        JsonNode flushedData = parse(flushed.body()).path("data");
        assertEquals("RED_FLUSHED", flushedData.path("status").asText());
        assertEquals(FINANCE_USER, flushedData.path("handleBy").asLong());
        assertTrue(flushedData.path("rejectReason").asText().contains("RED_FLUSH redInvoiceNo=RED-R2-001"));
        assertEquals("RED_FLUSHED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_invoice_request WHERE id = ?", String.class, requestId));
        assertTrue(jdbcTemplate.queryForObject(
                "SELECT idempotent_key FROM biz_invoice_request WHERE id = ?", String.class, requestId)
                .endsWith(":RED" + requestId));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_invoice_request_order WHERE request_id = ?", requestId));

        // 重复红冲 409
        HttpResponse<String> replay = postJson(redFlushUrl,
                "{\"redInvoiceNo\":\"RED-R2-002\",\"reason\":\"重复红冲\"}", financeToken);
        assertEquals(409, replay.statusCode(), replay.body());
        assertEquals("INVOICE_409_001", parse(replay.body()).path("code").asText());

        // 订单占用释放后门店重新发起售后退货成功并走完（审核 → 仓库良品入库 → 线上退款完成）
        HttpResponse<String> resubmitted = postJson("/api/v1/store/returns", returnBody, ownerToken);
        assertEquals(200, resubmitted.statusCode(), resubmitted.body());
        long returnId = parse(resubmitted.body()).path("data").path("id").asLong();
        HttpResponse<String> approved = postJson("/api/v1/admin/returns/" + returnId + "/approve",
                "{\"remark\":\"红冲后同意退货\"}", adminToken);
        assertEquals(200, approved.statusCode(), approved.body());
        assertEquals("APPROVED", parse(approved.body()).path("data").path("status").asText());
        PaymentTestEnvironment.stubWechatPost("/v3/refund/domestic/refunds", 200,
                "{\"refund_id\":\"RF-REDFLUSH-1\",\"status\":\"SUCCESS\","
                        + "\"success_time\":\"2027-01-01T10:00:00+08:00\","
                        + "\"amount\":{\"total\":2000,\"refund\":1000}}");
        long returnItemId = jdbcTemplate.queryForObject(
                "SELECT id FROM biz_return_item WHERE return_id = ? AND item_type = 'NORMAL' LIMIT 1",
                Long.class, returnId);
        HttpResponse<String> received = postJson("/api/v1/admin/returns/" + returnId + "/receive",
                "{\"items\":[{\"returnItemId\":" + returnItemId + ",\"disposeType\":\"GOOD_STOCK\"}]}",
                warehouseToken);
        assertEquals(200, received.statusCode(), received.body());
        assertEquals("COMPLETED", parse(received.body()).path("data").path("status").asText());
        assertEquals("COMPLETED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_return_order WHERE id = ?", String.class, returnId));
    }

    @Test
    void duplicateBlueAndRedInvoiceNumbersAreRejectedWith409() throws Exception {
        seedInvoiceBase();
        String ownerAToken = loginAndGetToken(OWNER_A_PHONE);
        String financeToken = financeToken();
        long titleId = createSpecialTitle(ownerAToken);
        LocalDateTime now = LocalDateTime.now();
        seedBizOrder(74440L, "ORD-74440", STORE_A, "IT-店铺9230", OWNER_A, "SHIPPED", "CASH",
                "WECHAT_JSAPI", null, "张三", "13800001111", "100.00", "0.00", "100.00", "100.00", "0.00", null,
                now, now);
        seedOrderItem(74640L, 74440L, "NORMAL", 8500L, "发票唯一号饮料1", 10, "10.00", "100.00");
        seedBizOrder(74441L, "ORD-74441", STORE_A, "IT-店铺9230", OWNER_A, "SHIPPED", "CASH",
                "WECHAT_JSAPI", null, "张三", "13800001111", "100.00", "0.00", "100.00", "100.00", "0.00", null,
                now, now);
        seedOrderItem(74641L, 74441L, "NORMAL", 8500L, "发票唯一号饮料2", 10, "10.00", "100.00");

        long request1 = parse(postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + titleId + ",\"orderIds\":[74440],\"invoiceType\":\"NORMAL\"}", ownerAToken)
                .body()).path("data").path("id").asLong();
        long request2 = parse(postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + titleId + ",\"orderIds\":[74441],\"invoiceType\":\"NORMAL\"}", ownerAToken)
                .body()).path("data").path("id").asLong();
        assertEquals(200, postJson("/api/v1/admin/invoice-requests/" + request1 + "/process", "{}", financeToken)
                .statusCode());
        assertEquals(200, postJson("/api/v1/admin/invoice-requests/" + request2 + "/process", "{}", financeToken)
                .statusCode());
        byte[] pdf = "%PDF-1.4\n%%EOF\n".getBytes(StandardCharsets.UTF_8);

        // 两张不同申请使用同一蓝字发票号：第 2 张 409 且保持 PROCESSING
        HttpResponse<String> issued1 = postMultipart("/api/v1/admin/invoice-requests/" + request1 + "/issue",
                financeToken, Map.of("invoiceNo", "FP-R2-UNIQ-001"), "file", "i1.pdf", "application/pdf", pdf);
        assertEquals(200, issued1.statusCode(), issued1.body());
        HttpResponse<String> dupBlue = postMultipart("/api/v1/admin/invoice-requests/" + request2 + "/issue",
                financeToken, Map.of("invoiceNo", "FP-R2-UNIQ-001"), "file", "i2.pdf", "application/pdf", pdf);
        assertEquals(409, dupBlue.statusCode(), dupBlue.body());
        assertEquals("INVOICE_409_001", parse(dupBlue.body()).path("code").asText());
        assertEquals("PROCESSING", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_invoice_request WHERE id = ?", String.class, request2));
        HttpResponse<String> issued2 = postMultipart("/api/v1/admin/invoice-requests/" + request2 + "/issue",
                financeToken, Map.of("invoiceNo", "FP-R2-UNIQ-002"), "file", "i2.pdf", "application/pdf", pdf);
        assertEquals(200, issued2.statusCode(), issued2.body());
        assertEquals("FP-R2-UNIQ-001", jdbcTemplate.queryForObject(
                "SELECT invoice_no FROM biz_invoice_request WHERE id = ?", String.class, request1));

        // 两张不同已开票申请使用同一红字发票号：第 2 张 409 且保持 ISSUED
        HttpResponse<String> flush1 = postJson("/api/v1/admin/invoices/" + request1 + "/red-flush",
                "{\"redInvoiceNo\":\"RED-R2-UNIQ-001\",\"reason\":\"退货红冲\"}", financeToken);
        assertEquals(200, flush1.statusCode(), flush1.body());
        assertEquals("RED-R2-UNIQ-001", parse(flush1.body()).path("data").path("redInvoiceNo").asText());
        assertEquals("RED-R2-UNIQ-001", jdbcTemplate.queryForObject(
                "SELECT red_invoice_no FROM biz_invoice_request WHERE id = ?", String.class, request1));
        HttpResponse<String> dupRed = postJson("/api/v1/admin/invoices/" + request2 + "/red-flush",
                "{\"redInvoiceNo\":\"RED-R2-UNIQ-001\",\"reason\":\"重复红字号\"}", financeToken);
        assertEquals(409, dupRed.statusCode(), dupRed.body());
        assertEquals("INVOICE_409_001", parse(dupRed.body()).path("code").asText());
        assertEquals("ISSUED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_invoice_request WHERE id = ?", String.class, request2));
        assertEquals(null, jdbcTemplate.queryForObject(
                "SELECT red_invoice_no FROM biz_invoice_request WHERE id = ?", String.class, request2));
        HttpResponse<String> flush2 = postJson("/api/v1/admin/invoices/" + request2 + "/red-flush",
                "{\"redInvoiceNo\":\"RED-R2-UNIQ-002\",\"reason\":\"退货红冲\"}", financeToken);
        assertEquals(200, flush2.statusCode(), flush2.body());
        assertEquals("RED_FLUSHED", parse(flush2.body()).path("data").path("status").asText());

        // 红冲释放订单占用后可重新申请开票：已用过的蓝字发票号仍拒 409，新发票号成功
        HttpResponse<String> reapply = postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + titleId + ",\"orderIds\":[74440],\"invoiceType\":\"NORMAL\"}", ownerAToken);
        assertEquals(200, reapply.statusCode(), reapply.body());
        long reapplyId = parse(reapply.body()).path("data").path("id").asLong();
        assertEquals(200, postJson("/api/v1/admin/invoice-requests/" + reapplyId + "/process", "{}", financeToken)
                .statusCode());
        HttpResponse<String> reusedBlue = postMultipart("/api/v1/admin/invoice-requests/" + reapplyId + "/issue",
                financeToken, Map.of("invoiceNo", "FP-R2-UNIQ-001"), "file", "i3.pdf", "application/pdf", pdf);
        assertEquals(409, reusedBlue.statusCode(), reusedBlue.body());
        assertEquals("PROCESSING", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_invoice_request WHERE id = ?", String.class, reapplyId));
        HttpResponse<String> reissueNew = postMultipart("/api/v1/admin/invoice-requests/" + reapplyId + "/issue",
                financeToken, Map.of("invoiceNo", "FP-R2-UNIQ-003"), "file", "i3.pdf", "application/pdf", pdf);
        assertEquals(200, reissueNew.statusCode(), reissueNew.body());
        assertEquals("ISSUED", parse(reissueNew.body()).path("data").path("status").asText());
    }

    @Test
    void titleSnapshotCapturedAndActiveTitleModifyDeleteBlocked() throws Exception {
        seedInvoiceBase();
        String ownerAToken = loginAndGetToken(OWNER_A_PHONE);
        String financeToken = financeToken();
        long titleId = createSpecialTitle(ownerAToken);
        HttpResponse<String> otherTitle = createTitle(ownerAToken, "PERSONAL", "未引用抬头", null, false, 0);
        assertEquals(200, otherTitle.statusCode(), otherTitle.body());
        long otherTitleId = parse(otherTitle.body()).path("data").path("id").asLong();
        LocalDateTime now = LocalDateTime.now();
        seedBizOrder(74450L, "ORD-74450", STORE_A, "IT-店铺9230", OWNER_A, "SHIPPED", "CASH",
                "WECHAT_JSAPI", null, "张三", "13800001111", "100.00", "0.00", "100.00", "100.00", "0.00", null,
                now, now);
        seedOrderItem(74650L, 74450L, "NORMAL", 8500L, "抬头快照饮料", 10, "10.00", "100.00");

        HttpResponse<String> submitted = postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + titleId + ",\"orderIds\":[74450],\"invoiceType\":\"SPECIAL\"}", ownerAToken);
        assertEquals(200, submitted.statusCode(), submitted.body());
        long requestId = parse(submitted.body()).path("data").path("id").asLong();

        // 财务端查询透出提交时抬头完整快照
        HttpResponse<String> adminView = get("/api/v1/admin/invoice-requests/" + requestId, financeToken);
        assertEquals(200, adminView.statusCode(), adminView.body());
        JsonNode snapshot = parse(adminView.body()).path("data").path("titleSnapshot");
        assertEquals("ENTERPRISE", snapshot.path("titleType").asText());
        assertEquals("杭州饮料商贸有限公司", snapshot.path("titleName").asText());
        assertEquals("91330100MA2XXXXX01", snapshot.path("taxNo").asText());
        assertEquals("工商银行杭州分行", snapshot.path("bankName").asText());
        assertEquals("6222020202021234", snapshot.path("bankAccount").asText());
        assertEquals("杭州市西湖区文三路1号", snapshot.path("address").asText());
        assertEquals("0571-88888888", snapshot.path("phone").asText());
        assertEquals("invoice@example.com", snapshot.path("email").asText());
        JsonNode storeView = parse(get("/api/v1/store/invoice-requests/" + requestId, ownerAToken).body()).path("data");
        assertEquals("杭州饮料商贸有限公司", storeView.path("titleSnapshot").path("titleName").asText());

        String updateTitleBody = "{\"titleType\":\"ENTERPRISE\",\"titleName\":\"改名后的企业\","
                + "\"taxNo\":\"91330100MA2XXXXX01\",\"bankName\":\"工商银行杭州分行\","
                + "\"bankAccount\":\"6222020202021234\",\"address\":\"杭州市西湖区文三路1号\","
                + "\"phone\":\"0571-88888888\",\"email\":\"invoice@example.com\",\"isDefault\":0}";
        // SUBMITTED 期间修改/删除引用抬头 → 409
        HttpResponse<String> updateSubmitted = putJson("/api/v1/store/invoice-titles/" + titleId,
                updateTitleBody, ownerAToken);
        assertEquals(409, updateSubmitted.statusCode(), updateSubmitted.body());
        assertEquals("INVOICE_409_001", parse(updateSubmitted.body()).path("code").asText());
        HttpResponse<String> deleteSubmitted = deleteReq("/api/v1/store/invoice-titles/" + titleId, ownerAToken);
        assertEquals(409, deleteSubmitted.statusCode(), deleteSubmitted.body());
        assertEquals("INVOICE_409_001", parse(deleteSubmitted.body()).path("code").asText());

        // PROCESSING 期间仍禁止修改/删除
        assertEquals(200, postJson("/api/v1/admin/invoice-requests/" + requestId + "/process", "{}", financeToken)
                .statusCode());
        assertEquals(409, putJson("/api/v1/store/invoice-titles/" + titleId, updateTitleBody, ownerAToken)
                .statusCode());
        assertEquals(409, deleteReq("/api/v1/store/invoice-titles/" + titleId, ownerAToken).statusCode());

        // 未被在途申请引用的另一抬头可正常修改
        HttpResponse<String> updateOther = putJson("/api/v1/store/invoice-titles/" + otherTitleId,
                "{\"titleType\":\"PERSONAL\",\"titleName\":\"未引用抬头改名\",\"isDefault\":0}", ownerAToken);
        assertEquals(200, updateOther.statusCode(), updateOther.body());
        assertEquals("未引用抬头改名", parse(updateOther.body()).path("data").path("titleName").asText());

        // 驳回后原抬头可修改，但已提交申请仍保留提交时快照
        HttpResponse<String> rejected = postJson("/api/v1/admin/invoice-requests/" + requestId + "/reject",
                "{\"reason\":\"重新提交\"}", financeToken);
        assertEquals(200, rejected.statusCode(), rejected.body());
        HttpResponse<String> updateAfterReject = putJson("/api/v1/store/invoice-titles/" + titleId,
                updateTitleBody, ownerAToken);
        assertEquals(200, updateAfterReject.statusCode(), updateAfterReject.body());
        assertEquals("改名后的企业", parse(updateAfterReject.body()).path("data").path("titleName").asText());
        JsonNode snapshotAfterChange = parse(get("/api/v1/admin/invoice-requests/" + requestId, financeToken)
                .body()).path("data").path("titleSnapshot");
        assertEquals("杭州饮料商贸有限公司", snapshotAfterChange.path("titleName").asText());
        assertEquals("91330100MA2XXXXX01", snapshotAfterChange.path("taxNo").asText());
    }

    @Test
    void issueFailureCleansOrphanPdfAndStorageDeleteIsIdempotent() throws Exception {
        seedCreditBase();
        String ownerToken = loginAndGetToken("13900009681");
        String financeToken = financeToken();
        HttpResponse<String> titleResp = createTitle(ownerToken, "PERSONAL", "孤儿清理抬头", null, false, 0);
        assertEquals(200, titleResp.statusCode(), titleResp.body());
        long titleId = parse(titleResp.body()).path("data").path("id").asLong();
        LocalDateTime now = LocalDateTime.now();
        seedBizOrder(74460L, "ORD-74460", STORE, "IT-店铺9301", OWNER, "SHIPPED", "CASH",
                "WECHAT_JSAPI", null, "张三", "13800001111", "100.00", "0.00", "100.00", "100.00", "0.00", null,
                now, now);
        seedOrderItem(74660L, 74460L, "NORMAL", 8500L, "孤儿测试饮料", 10, "10.00", "100.00");
        HttpResponse<String> submitted = postJson("/api/v1/store/invoice-requests",
                "{\"titleId\":" + titleId + ",\"orderIds\":[74460],\"invoiceType\":\"NORMAL\"}", ownerToken);
        assertEquals(200, submitted.statusCode(), submitted.body());
        long requestId = parse(submitted.body()).path("data").path("id").asLong();
        assertEquals(200, postJson("/api/v1/admin/invoice-requests/" + requestId + "/process", "{}", financeToken)
                .statusCode());

        // PROCESSING 期间订单发生退款 → markIssued 抛 409；已上传的孤儿 PDF 必须被补偿删除
        jdbcTemplate.update("UPDATE biz_order SET refunded_amount = 80.00 WHERE id = 74460");
        HttpResponse<String> blocked = postMultipart("/api/v1/admin/invoice-requests/" + requestId + "/issue",
                financeToken, Map.of("invoiceNo", "FP-R2-ORPHAN-1"), "file", "orphan.pdf", "application/pdf",
                "%PDF-1.4\n%%EOF\n".getBytes(StandardCharsets.UTF_8));
        assertEquals(409, blocked.statusCode(), blocked.body());
        assertEquals("INVOICE_409_001", parse(blocked.body()).path("code").asText());
        assertEquals("PROCESSING", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_invoice_request WHERE id = ?", String.class, requestId));
        Path orphanDir = Paths.get(System.getProperty("java.io.tmpdir"), "beverage-platform-objects", "invoice",
                String.valueOf(requestId));
        assertTrue(Files.isDirectory(orphanDir), "issue 应已上传 PDF 并创建请求目录: " + orphanDir);
        try (var files = Files.list(orphanDir)) {
            assertEquals(0, files.count(), "markIssued 失败后孤儿 PDF 必须已删除");
        }

        // ObjectStorageSpi.deleteObject：幂等删除 + 路径穿越防护
        objectStorage.putObject("invoice/manual-orphan/r2.pdf", "pdf".getBytes(StandardCharsets.UTF_8),
                "application/pdf");
        assertEquals(3, objectStorage.getObject("invoice/manual-orphan/r2.pdf").length);
        objectStorage.deleteObject("invoice/manual-orphan/r2.pdf");
        BizException notFound = assertThrows(BizException.class,
                () -> objectStorage.getObject("invoice/manual-orphan/r2.pdf"));
        assertEquals("COMMON_404_001", notFound.getErrorCode().code());
        objectStorage.deleteObject("invoice/manual-orphan/r2.pdf");
        BizException traversal = assertThrows(BizException.class, () -> objectStorage.deleteObject("../evil.pdf"));
        assertEquals("COMMON_400_001", traversal.getErrorCode().code());
    }
}
