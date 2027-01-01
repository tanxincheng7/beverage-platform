package com.beverage.platform.invoice.controller;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.invoice.dto.InvoiceRedFlushRequest;
import com.beverage.platform.invoice.dto.InvoiceRequestVo;
import com.beverage.platform.invoice.service.InvoiceRequestService;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaMode;
import cn.dev33.satoken.stp.StpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Admin Invoice 红字发票红冲")
@RestController
@RequestMapping("/api/v1/admin/invoices")
@SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
public class AdminInvoiceRedFlushController {

    private final InvoiceRequestService requestService;

    public AdminInvoiceRedFlushController(InvoiceRequestService requestService) {
        this.requestService = requestService;
    }

    @Operation(summary = "录入红字发票并红冲已开票申请（ISSUED -> RED_FLUSHED，释放订单占用）")
    @PostMapping("/{id}/red-flush")
    public ApiResult<InvoiceRequestVo> redFlush(@PathVariable Long id,
                                                @Valid @RequestBody(required = false) InvoiceRedFlushRequest request) {
        return ApiResult.ok(requestService.redFlush(StpUtil.getLoginIdAsLong(), id,
                request == null ? null : request.redInvoiceNo(), request == null ? null : request.reason()));
    }
}
