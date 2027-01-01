package com.beverage.platform.export.support;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Component;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;

/**
 * SXSSF 流式 Excel 写出：行数上限 50,000；字符串公式注入字符（= + - @ TAB CR）前置单引号转义。
 */
@Component
public class ExportExcelWriter {

    public static final int MAX_ROWS = 50_000;

    @FunctionalInterface
    public interface RowConsumer {
        void accept(Object... cells);
    }

    @FunctionalInterface
    public interface RowSource {
        void forEachRow(RowConsumer consumer);
    }

    public byte[] write(String sheetName, List<String> headers, RowSource source) {
        SXSSFWorkbook workbook = new SXSSFWorkbook(100);
        workbook.setCompressTempFiles(true);
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet(sheetName);
            CellStyle headerStyle = workbook.createCellStyle();
            Font font = workbook.createFont();
            font.setBold(true);
            headerStyle.setFont(font);
            Row headerRow = sheet.createRow(0);
            for (int i = 0; i < headers.size(); i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(headers.get(i));
                cell.setCellStyle(headerStyle);
            }
            int[] rowIndex = {1};
            source.forEachRow(cells -> {
                if (rowIndex[0] > MAX_ROWS) {
                    throw new BizException(CommonErrorCode.BAD_REQUEST, "导出数据超过 50000 行上限");
                }
                Row row = sheet.createRow(rowIndex[0]++);
                for (int i = 0; i < cells.length; i++) {
                    writeCell(row.createCell(i), cells[i]);
                }
            });
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new BizException(CommonErrorCode.INTERNAL_ERROR, "Excel 导出失败");
        } finally {
            try {
                workbook.close();
            } catch (IOException ignored) {
                // ignore close failure
            } finally {
                workbook.dispose();
            }
        }
    }

    private static void writeCell(Cell cell, Object value) {
        if (value == null) {
            cell.setBlank();
            return;
        }
        if (value instanceof Integer) {
            // 仅小整数（箱数/订单数/逾期天数）写数值单元格；Long 型 Snowflake ID 按字符串输出避免 double 精度丢失
            cell.setCellValue(((Number) value).doubleValue());
            return;
        }
        cell.setCellValue(escapeFormula(String.valueOf(value)));
    }

    /** Excel/CSV 公式注入防护：跳过前导空白/控制字符后，首字符为 = + - @ 时前置单引号 */
    public static String escapeFormula(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        int i = 0;
        while (i < value.length()) {
            char c = value.charAt(i);
            if (!Character.isWhitespace(c) && !Character.isSpaceChar(c) && !Character.isISOControl(c)) {
                break;
            }
            i++;
        }
        if (i < value.length()) {
            char first = value.charAt(i);
            if (first == '=' || first == '+' || first == '-' || first == '@') {
                return "'" + value;
            }
        }
        return value;
    }
}
