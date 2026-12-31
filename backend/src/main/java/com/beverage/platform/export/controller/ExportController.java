package com.beverage.platform.export.controller;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.export.service.ExportService;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaMode;
import cn.dev33.satoken.stp.StpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "Admin Export 5 张标准 Excel 导出")
@RestController
@RequestMapping("/api/v1/admin/exports")
public class ExportController {

    private static final MediaType XLSX = MediaType
            .parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final ExportService exportService;

    public ExportController(ExportService exportService) {
        this.exportService = exportService;
    }

    @Operation(summary = "订单明细表导出（SUPER_ADMIN/ADMIN/FINANCE/WAREHOUSE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "FINANCE", "WAREHOUSE"}, mode = SaMode.OR)
    @GetMapping("/orders")
    public ResponseEntity<byte[]> exportOrders(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        boolean maskPhone = !StpUtil.hasRole("SUPER_ADMIN");
        return xlsx("orders.xlsx", exportService.exportOrders(startDate, endDate, maskPhone));
    }

    @Operation(summary = "分仓出库单导出（SUPER_ADMIN/ADMIN/WAREHOUSE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @GetMapping("/warehouse-outbound")
    public ResponseEntity<byte[]> exportWarehouseOutbound(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        boolean maskPhone = !StpUtil.hasRole("SUPER_ADMIN");
        return xlsx("warehouse-outbound.xlsx", exportService.exportWarehouseOutbound(startDate, endDate, maskPhone));
    }

    @Operation(summary = "门店月度对账单导出（SUPER_ADMIN/FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @GetMapping("/store-monthly-statement")
    public ResponseEntity<byte[]> exportStoreMonthlyStatement(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return xlsx("store-monthly-statement.xlsx",
                exportService.exportStoreMonthlyStatement(startDate, endDate));
    }

    @Operation(summary = "逾期应收账龄表导出（SUPER_ADMIN/FINANCE，1-30/31-60/61-90/>90 分桶）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @GetMapping("/credit-overdue-aging")
    public ResponseEntity<byte[]> exportCreditOverdueAging(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return xlsx("credit-overdue-aging.xlsx", exportService.exportCreditOverdueAging(startDate, endDate));
    }

    @Operation(summary = "佣金打款明细表导出（SUPER_ADMIN/FINANCE，银行卡掩码）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @GetMapping("/commission-payouts")
    public ResponseEntity<byte[]> exportCommissionPayouts(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return xlsx("commission-payouts.xlsx", exportService.exportCommissionPayouts(startDate, endDate));
    }

    private ResponseEntity<byte[]> xlsx(String fileName, byte[] bytes) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(XLSX);
        headers.setContentDisposition(ContentDisposition.attachment().filename(fileName).build());
        return new ResponseEntity<>(bytes, headers, HttpStatus.OK);
    }
}
