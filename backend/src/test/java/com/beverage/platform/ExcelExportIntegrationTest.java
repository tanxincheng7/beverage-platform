package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * 验收场景 3：5 张标准 Excel 导出——真实解析 .xlsx 字节流校验表头/数据/数值/账龄分桶/银行卡掩码/
 * 公式注入转义/时间跨度 >93 天拒绝/越权角色 403。
 */
class ExcelExportIntegrationTest extends SfaInvoiceExportTestSupport {

    private static final long STORE = 9301L;
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private LocalDate today() {
        return LocalDate.now(ZONE);
    }

    private void seedExportData(LocalDate today) {
        seedCreditBase();
        createUser(9684L, "13900009684", "超级管理员", null, "SUPER_ADMIN");
        LocalDateTime day = today.atStartOfDay();
        seedBizOrder(74501L, "ORD-74501", STORE, "IT-导出测试门店", 9681L, "SHIPPED", "CASH", "WECHAT_JSAPI",
                7001L, "张三", "13812345678", "100.00", "10.00", "110.00", "110.00", "0.00",
                "=cmd|'/C calc'!A0", day.plusHours(8), day.plusHours(10));
        seedBizOrder(74502L, "ORD-74502", STORE, "IT-导出测试门店", 9681L, "PAID_WAIT_PICK", "CASH",
                "WECHAT_JSAPI", null, "李四", "13987654321", "50.00", "0.00", "50.00", "50.00", "0.00",
                null, day.plusHours(9), null);
        seedOrderItem(74601L, 74501L, "NORMAL", 8500L, "导出饮料", 2, "50.00", "100.00");
        seedOrderItem(74602L, 74501L, "GIFT", 8501L, "导出赠品", 1, "0.00", "0.00");

        seedCreditBillForExport(8111L, STORE, "BILL-AGING-10", "2026-08", today.minusDays(10),
                "100.00", "100.00", day.plusHours(7));
        seedCreditBillForExport(8112L, STORE, "BILL-AGING-45", "2026-09", today.minusDays(45),
                "200.00", "200.00", day.plusHours(7));
        seedCreditBillForExport(8113L, STORE, "BILL-AGING-75", "2026-10", today.minusDays(75),
                "300.00", "300.00", day.plusHours(7));
        seedCreditBillForExport(8114L, STORE, "BILL-AGING-120", "2026-11", today.minusDays(120),
                "400.00", "400.00", day.plusHours(7));
        seedCreditBillForExport(8115L, STORE, "BILL-NOT-OVERDUE", "2026-12", today,
                "50.00", "50.00", day.plusHours(7));

        seedPaidWithdraw(8801L, "WD8801", 1912345678901234567L, "66.00", "6222020202021234",
                day.plusHours(11));
    }

    private String rangeQuery(LocalDate today) {
        return "?startDate=" + today.minusDays(5) + "&endDate=" + today;
    }

    @Test
    void ordersAndWarehouseOutboundExportsParseWithMaskAndFormulaEscape() throws Exception {
        LocalDate today = today();
        seedExportData(today);
        String finance = financeToken();
        String warehouse = loginAndGetToken("13900009680");
        String superAdmin = loginAndGetToken("13900009684");

        HttpResponse<byte[]> ordersResp = getBytes("/api/v1/admin/exports/orders" + rangeQuery(today), finance);
        assertEquals(200, ordersResp.statusCode(), new String(ordersResp.body(), StandardCharsets.UTF_8));
        assertTrue(ordersResp.headers().firstValue("Content-Type").orElse("")
                .contains("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        List<String> headers = parseXlsxHeaders(ordersResp.body());
        assertEquals(List.of("订单号", "门店名称", "收货人", "收货电话", "订单状态", "结算方式", "支付渠道",
                "商品金额", "运费", "应付总额", "已付金额", "已退金额", "下单时间", "出库时间", "备注"), headers);
        List<Map<String, String>> rows = parseXlsxFirstSheet(ordersResp.body());
        assertEquals(2, rows.size());
        Map<String, String> row1 = rows.stream().filter(r -> "ORD-74501".equals(r.get("订单号"))).findFirst()
                .orElseThrow();
        assertEquals("138****5678", row1.get("收货电话"), "非 SUPER_ADMIN 手机号必须脱敏");
        assertMoneyText("110.00", row1.get("应付总额"), "应付总额");
        assertMoneyText("100.00", row1.get("商品金额"), "商品金额");
        assertMoneyText("10.00", row1.get("运费"), "运费");
        assertEquals("'=cmd|'/C calc'!A0", row1.get("备注"), "公式注入字符串必须前置单引号转义");
        assertEquals("SHIPPED", row1.get("订单状态"));
        assertNotNull(row1.get("出库时间"));

        // SUPER_ADMIN 可见完整手机号，但公式转义仍生效
        HttpResponse<byte[]> adminOrders = getBytes("/api/v1/admin/exports/orders" + rangeQuery(today), superAdmin);
        assertEquals(200, adminOrders.statusCode());
        Map<String, String> adminRow1 = parseXlsxFirstSheet(adminOrders.body()).stream()
                .filter(r -> "ORD-74501".equals(r.get("订单号"))).findFirst().orElseThrow();
        assertEquals("13812345678", adminRow1.get("收货电话"));
        assertEquals("'=cmd|'/C calc'!A0", adminRow1.get("备注"));

        // 分仓出库单（WAREHOUSE 角色）：仅已出库订单明细
        HttpResponse<byte[]> outbound = getBytes("/api/v1/admin/exports/warehouse-outbound" + rangeQuery(today),
                warehouse);
        assertEquals(200, outbound.statusCode(), new String(outbound.body(), StandardCharsets.UTF_8));
        assertEquals(List.of("仓库名称", "订单号", "门店名称", "出库时间", "商品名称", "明细类型", "箱数", "单价",
                "行金额", "收货人", "收货电话"), parseXlsxHeaders(outbound.body()));
        List<Map<String, String>> outRows = parseXlsxFirstSheet(outbound.body());
        assertEquals(2, outRows.size());
        Map<String, String> normalRow = outRows.stream().filter(r -> "导出饮料".equals(r.get("商品名称"))).findFirst()
                .orElseThrow();
        assertEquals("默认总厂仓", normalRow.get("仓库名称"));
        assertEquals("NORMAL", normalRow.get("明细类型"));
        assertEquals("2", normalRow.get("箱数"));
        assertMoneyText("100.00", normalRow.get("行金额"), "行金额");
        assertEquals("138****5678", normalRow.get("收货电话"));

        // 角色越权 403
        HttpResponse<byte[]> financeOutboundDenied = getBytes("/api/v1/admin/exports/warehouse-outbound"
                + rangeQuery(today), finance);
        assertEquals(403, financeOutboundDenied.statusCode());
        assertEquals("AUTH_403_001", parse(new String(financeOutboundDenied.body(), StandardCharsets.UTF_8))
                .path("code").asText());
    }

    @Test
    void monthlyStatementOverdueAgingAndCommissionPayoutExportsAreAccurate() throws Exception {
        LocalDate today = today();
        seedExportData(today);
        String finance = financeToken();

        // 门店月度对账单
        HttpResponse<byte[]> statement = getBytes("/api/v1/admin/exports/store-monthly-statement" + rangeQuery(today),
                finance);
        assertEquals(200, statement.statusCode(), new String(statement.body(), StandardCharsets.UTF_8));
        assertEquals(List.of("门店名称", "账期月", "订单数", "商品金额合计", "运费合计", "应付总额合计",
                "已付金额合计", "已退金额合计", "净额合计"), parseXlsxHeaders(statement.body()));
        List<Map<String, String>> stRows = parseXlsxFirstSheet(statement.body());
        assertEquals(1, stRows.size());
        Map<String, String> stRow = stRows.get(0);
        assertEquals(YearMonth.from(today).toString(), stRow.get("账期月"));
        assertEquals("2", stRow.get("订单数"));
        assertMoneyText("150.00", stRow.get("商品金额合计"), "商品金额合计");
        assertMoneyText("10.00", stRow.get("运费合计"), "运费合计");
        assertMoneyText("160.00", stRow.get("应付总额合计"), "应付总额合计");
        assertMoneyText("160.00", stRow.get("已付金额合计"), "已付金额合计");
        assertMoneyText("0.00", stRow.get("已退金额合计"), "已退金额合计");
        assertMoneyText("160.00", stRow.get("净额合计"), "净额合计");

        // 逾期应收账龄表：精确分桶 + 未到期账单排除
        HttpResponse<byte[]> aging = getBytes("/api/v1/admin/exports/credit-overdue-aging" + rangeQuery(today),
                finance);
        assertEquals(200, aging.statusCode(), new String(aging.body(), StandardCharsets.UTF_8));
        assertEquals(List.of("门店名称", "账单号", "账期月", "到期日", "逾期天数", "账龄分桶", "未还金额", "账单状态"),
                parseXlsxHeaders(aging.body()));
        List<Map<String, String>> agingRows = parseXlsxFirstSheet(aging.body());
        assertEquals(4, agingRows.size());
        Map<String, Map<String, String>> byBill = new java.util.HashMap<>();
        for (Map<String, String> r : agingRows) {
            byBill.put(r.get("账单号"), r);
        }
        assertEquals("1-30天", byBill.get("BILL-AGING-10").get("账龄分桶"));
        assertEquals("10", byBill.get("BILL-AGING-10").get("逾期天数"));
        assertMoneyText("100.00", byBill.get("BILL-AGING-10").get("未还金额"), "1-30");
        assertEquals("31-60天", byBill.get("BILL-AGING-45").get("账龄分桶"));
        assertEquals("45", byBill.get("BILL-AGING-45").get("逾期天数"));
        assertEquals("61-90天", byBill.get("BILL-AGING-75").get("账龄分桶"));
        assertEquals("75", byBill.get("BILL-AGING-75").get("逾期天数"));
        assertEquals(">90天", byBill.get("BILL-AGING-120").get("账龄分桶"));
        assertEquals("120", byBill.get("BILL-AGING-120").get("逾期天数"));
        assertFalse(byBill.containsKey("BILL-NOT-OVERDUE"));

        // 佣金打款明细：银行卡掩码
        HttpResponse<byte[]> payout = getBytes("/api/v1/admin/exports/commission-payouts" + rangeQuery(today),
                finance);
        assertEquals(200, payout.statusCode(), new String(payout.body(), StandardCharsets.UTF_8));
        String payoutText = new String(payout.body(), StandardCharsets.ISO_8859_1);
        assertFalse(payoutText.contains("6222020202021234"), "导出文件不得含完整银行卡号");
        List<Map<String, String>> payoutRows = parseXlsxFirstSheet(payout.body());
        assertEquals(1, payoutRows.size());
        Map<String, String> pRow = payoutRows.get(0);
        assertEquals("WD8801", pRow.get("提现单号"));
        assertEquals("1912345678901234567", pRow.get("推广员用户ID"), "19 位 Snowflake Long ID 必须以字符串无损输出");
        assertMoneyText("66.00", pRow.get("金额"), "打款金额");
        assertEquals("6222********1234", pRow.get("银行卡号"));
        assertEquals("V-EXP-001", pRow.get("打款凭证号"));

        // 越权角色与跨度上限校验
        String warehouse = loginAndGetToken("13900009680");
        HttpResponse<byte[]> denied = getBytes("/api/v1/admin/exports/store-monthly-statement" + rangeQuery(today),
                warehouse);
        assertEquals(403, denied.statusCode());
        assertEquals("AUTH_403_001", parse(new String(denied.body(), StandardCharsets.UTF_8)).path("code").asText());
        HttpResponse<byte[]> tooLong = getBytes("/api/v1/admin/exports/orders?startDate=" + today.minusDays(94)
                + "&endDate=" + today, finance);
        assertEquals(400, tooLong.statusCode());
        assertEquals("COMMON_400_001", parse(new String(tooLong.body(), StandardCharsets.UTF_8)).path("code").asText());
        HttpResponse<byte[]> reversed = getBytes("/api/v1/admin/exports/orders?startDate=" + today
                + "&endDate=" + today.minusDays(1), finance);
        assertEquals(400, reversed.statusCode());
        HttpResponse<byte[]> missingParam = getBytes("/api/v1/admin/exports/orders?startDate=" + today, finance);
        assertEquals(400, missingParam.statusCode());
    }
}
