package com.beverage.platform.invoice.controller;

import java.io.IOException;
import java.util.List;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.invoice.dto.InvoiceRejectRequest;
import com.beverage.platform.invoice.dto.InvoiceRequestVo;
import com.beverage.platform.invoice.service.InvoiceRequestService;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaMode;
import cn.dev33.satoken.stp.StpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Admin Invoice 开票申请财务审核")
@RestController
@RequestMapping("/api/v1/admin/invoice-requests")
@SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
public class AdminInvoiceController {

    private final InvoiceRequestService requestService;

    public AdminInvoiceController(InvoiceRequestService requestService) {
        this.requestService = requestService;
    }

    @Operation(summary = "开票申请列表（SUPER_ADMIN/FINANCE）")
    @GetMapping
    public ApiResult<List<InvoiceRequestVo>> list(@RequestParam(required = false) String status,
                                                  @RequestParam(required = false) Long storeId) {
        return ApiResult.ok(requestService.listAdmin(status, storeId));
    }

    @Operation(summary = "开票申请详情")
    @GetMapping("/{id}")
    public ApiResult<InvoiceRequestVo> detail(@PathVariable Long id) {
        return ApiResult.ok(requestService.getAdmin(id));
    }

    @Operation(summary = "受理开票申请（SUBMITTED -> PROCESSING）")
    @PostMapping("/{id}/process")
    public ApiResult<InvoiceRequestVo> process(@PathVariable Long id) {
        return ApiResult.ok(requestService.process(StpUtil.getLoginIdAsLong(), id));
    }

    @Operation(summary = "上传电子发票 PDF 并置 ISSUED（multipart：invoiceNo + file）")
    @PostMapping(value = "/{id}/issue", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResult<InvoiceRequestVo> issue(@PathVariable Long id,
                                             @RequestParam(required = false) String invoiceNo,
                                             @RequestPart(value = "file", required = false) MultipartFile file) {
        byte[] bytes = null;
        String contentType = null;
        String fileName = null;
        if (file != null) {
            contentType = file.getContentType();
            fileName = file.getOriginalFilename();
            try {
                bytes = file.getBytes();
            } catch (IOException e) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "发票文件读取失败");
            }
        }
        return ApiResult.ok(requestService.issue(StpUtil.getLoginIdAsLong(), id, invoiceNo, fileName,
                contentType, bytes));
    }

    @Operation(summary = "驳回开票申请并释放订单（原因必填）")
    @PostMapping("/{id}/reject")
    public ApiResult<InvoiceRequestVo> reject(@PathVariable Long id,
                                              @Valid @RequestBody(required = false) InvoiceRejectRequest request) {
        return ApiResult.ok(requestService.reject(StpUtil.getLoginIdAsLong(), id,
                request == null ? null : request.reason()));
    }
}
