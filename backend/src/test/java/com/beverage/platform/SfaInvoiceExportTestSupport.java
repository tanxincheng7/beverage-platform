package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.spi.ObjectStorageSpi;

import tools.jackson.databind.JsonNode;

/**
 * Sprint 2 Task 2.4 集成测试支撑：SFA 拜访、发票抬头/申请、Excel 导出共用（真实 MySQL/Redis/本地对象存储）。
 */
public abstract class SfaInvoiceExportTestSupport extends DistIntegrationTestSupport {

    @Autowired
    protected ObjectStorageSpi objectStorage;

    @BeforeEach
    @AfterEach
    void resetTask24Config() {
        jdbcTemplate.update("UPDATE sys_config SET config_value = '500' WHERE config_key = 'visit_distance_threshold_m'");
        jdbcTemplate.update("DELETE FROM sys_config WHERE config_key = 'sfa_mp_location_mode'");
    }

    protected void setSysConfig(String key, String value) {
        jdbcTemplate.update("""
                INSERT INTO sys_config (id, config_key, config_value, description, editable)
                VALUES (?, ?, ?, 'test', 1)
                ON DUPLICATE KEY UPDATE config_value = VALUES(config_value)
                """, IdWorker.getId(), key, value);
    }

    protected HttpResponse<String> postMultipart(String path, String token, Map<String, String> fields,
                                                 String fileField, String filename, String contentType,
                                                 byte[] fileBytes) throws Exception {
        String boundary = "----BeverageBoundary" + System.nanoTime();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + entry.getKey()
                    + "\"\r\n\r\n" + entry.getValue() + "\r\n").getBytes(StandardCharsets.UTF_8));
        }
        if (fileBytes != null) {
            out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + fileField
                    + "\"; filename=\"" + filename + "\"\r\nContent-Type: " + contentType + "\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8));
            out.write(fileBytes);
            out.write("\r\n".getBytes(StandardCharsets.UTF_8));
        }
        out.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url(path)))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray()));
        if (token != null) {
            builder.header("satoken", token);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    protected HttpResponse<byte[]> getBytes(String path, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url(path))).GET();
        if (token != null) {
            builder.header("satoken", token);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    protected HttpResponse<String> deleteReq(String path, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url(path))).DELETE();
        if (token != null) {
            builder.header("satoken", token);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    protected byte[] makeImage(String format, int width, int height, int baseRgb) throws Exception {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(new Color(baseRgb));
            g.fillRect(0, 0, width, height);
            g.setColor(new Color(0x33, 0x66, 0x99));
            for (int x = 0; x < width; x += 24) {
                g.fillRect(x, 0, 10, height);
            }
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, format, out);
        return out.toByteArray();
    }

    protected BufferedImage decodeImage(byte[] bytes) throws Exception {
        return ImageIO.read(new ByteArrayInputStream(bytes));
    }

    protected long seedBizOrder(long id, String orderNo, long storeId, String storeName, long userId, String status,
                                String settlementType, String payChannel, Long warehouseId, String receiverName,
                                String receiverPhone, String goodsAmount, String freightAmount, String totalAmount,
                                String paidAmount, String refundedAmount, String remark,
                                LocalDateTime createTime, LocalDateTime shippedTime) {
        jdbcTemplate.update("""
                INSERT INTO biz_order
                    (id, order_no, source, store_id, store_name, user_id, status, settlement_type, pay_channel,
                     warehouse_id, receiver_name, receiver_phone, goods_amount, freight_amount, total_amount,
                     paid_amount, refunded_amount, remark, version, deleted, create_time, shipped_time)
                VALUES (?, ?, 'SELF', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 0, ?, ?)
                """, id, orderNo, storeId, storeName, userId, status, settlementType, payChannel, warehouseId,
                receiverName, receiverPhone, bd(goodsAmount), bd(freightAmount), bd(totalAmount), bd(paidAmount),
                bd(refundedAmount), remark, createTime, shippedTime);
        return id;
    }

    protected void seedOrderItem(long id, long orderId, String itemType, long skuId, String skuName, int qty,
                                 String unitPrice, String lineAmount) {
        jdbcTemplate.update("""
                INSERT INTO biz_order_item
                    (id, order_id, item_type, sku_id, sku_name, box_qty, qty, unit_price, line_amount)
                VALUES (?, ?, ?, ?, ?, 1, ?, ?, ?)
                """, id, orderId, itemType, skuId, skuName, qty, bd(unitPrice), bd(lineAmount));
    }

    protected long seedCreditBillForExport(long id, long storeId, String billNo, String billMonth, LocalDate dueDate,
                                           String total, String unpaid, LocalDateTime createTime) {
        jdbcTemplate.update("""
                INSERT INTO biz_credit_bill
                    (id, bill_no, account_id, store_id, bill_month, due_date, total_amount, paid_amount,
                     unpaid_amount, status, overdue_flag, version, deleted, create_time)
                VALUES (?, ?, ?, ?, ?, ?, ?, 0.00, ?, 'WAIT_REPAYMENT', 0, 0, 0, ?)
                """, id, billNo, id, storeId, billMonth, dueDate, bd(total), bd(unpaid), createTime);
        return id;
    }

    protected void seedPaidWithdraw(long id, String withdrawNo, long userId, String amount, String bankCardNo,
                                    LocalDateTime paidTime) {        jdbcTemplate.update("""
                INSERT INTO biz_commission_withdraw
                    (id, withdraw_no, user_id, amount, bank_account_name, bank_name, bank_card_no, status,
                     request_no, idempotent_key, review_by, review_time, paid_by, paid_time, payout_voucher_no,
                     version, create_time)
                VALUES (?, ?, ?, ?, '张三', '工商银行', ?, 'PAID', ?, ?, 9686, ?, 9686, ?, 'V-EXP-001', 0, ?)
                """, id, withdrawNo, userId, bd(amount), bankCardNo, "REQ-" + withdrawNo,
                "withdraw:" + userId + ":REQ-" + withdrawNo, paidTime, paidTime, paidTime);
    }

    protected List<Map<String, String>> parseXlsxFirstSheet(byte[] bytes) throws Exception {
        List<Map<String, String>> rows = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Sheet sheet = workbook.getSheetAt(0);
            Row headerRow = sheet.getRow(0);
            List<String> headers = new ArrayList<>();
            for (int i = 0; i < headerRow.getLastCellNum(); i++) {
                Cell cell = headerRow.getCell(i);
                headers.add(cell == null ? "" : formatter.formatCellValue(cell));
            }
            for (int r = 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    continue;
                }
                Map<String, String> map = new LinkedHashMap<>();
                for (int c = 0; c < headers.size(); c++) {
                    Cell cell = row.getCell(c);
                    map.put(headers.get(c), cell == null ? "" : formatter.formatCellValue(cell));
                }
                rows.add(map);
            }
        }
        return rows;
    }

    protected List<String> parseXlsxHeaders(byte[] bytes) throws Exception {
        List<String> headers = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Row headerRow = workbook.getSheetAt(0).getRow(0);
            for (int i = 0; i < headerRow.getLastCellNum(); i++) {
                Cell cell = headerRow.getCell(i);
                headers.add(cell == null ? "" : formatter.formatCellValue(cell));
            }
        }
        return headers;
    }

    protected String todayText() {
        return LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).toString();
    }

    protected static String jsonString(JsonNode node, String field) {
        return node.path(field).asText();
    }

    protected static void assertMoneyText(String expected, String actual, String message) {
        assertEquals(0, new BigDecimal(expected).compareTo(new BigDecimal(actual)),
                message + " expected " + expected + " but was " + actual);
    }
}
