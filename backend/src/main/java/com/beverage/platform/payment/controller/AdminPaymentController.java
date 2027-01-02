package com.beverage.platform.payment.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.common.api.PageResultVo;
import com.beverage.platform.payment.dto.OfflineApproveRequest;
import com.beverage.platform.payment.dto.OfflineRejectRequest;
import com.beverage.platform.payment.dto.PaymentRecordVo;
import com.beverage.platform.payment.service.OfflineTransferService;
import com.beverage.platform.payment.service.PaymentQueryService;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaMode;
import cn.dev33.satoken.stp.StpUtil;
import jakarta.validation.Valid;

/**
 * 后台财务对公转账回单审核接口：仅 SUPER_ADMIN / FINANCE 角色可操作（其他角色 403 AUTH_403_001）。
 */
@RestController
@RequestMapping("/api/v1/admin/payments")
public class AdminPaymentController {

    private final OfflineTransferService offlineTransferService;
    private final PaymentQueryService paymentQueryService;

    public AdminPaymentController(OfflineTransferService offlineTransferService,
                                  PaymentQueryService paymentQueryService) {
        this.offlineTransferService = offlineTransferService;
        this.paymentQueryService = paymentQueryService;
    }

    @GetMapping("/offline")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    public ApiResult<PageResultVo<PaymentRecordVo>> listOffline(
            @RequestParam(required = false) String offlineVerifyStatus,
            @RequestParam(required = false) String orderNo,
            @RequestParam(required = false) String payNo,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return ApiResult.ok(paymentQueryService.pageOfflinePayments(offlineVerifyStatus, orderNo, payNo,
                page, size));
    }

    @PostMapping("/{id}/offline-approve")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    public ApiResult<PaymentRecordVo> approve(@PathVariable("id") Long id,
                                              @Valid @RequestBody(required = false) OfflineApproveRequest request) {
        return ApiResult.ok(offlineTransferService.approve(id, request, StpUtil.getLoginIdAsLong()));
    }

    @PostMapping("/{id}/offline-reject")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    public ApiResult<PaymentRecordVo> reject(@PathVariable("id") Long id,
                                             @Valid @RequestBody OfflineRejectRequest request) {
        return ApiResult.ok(offlineTransferService.reject(id, request, StpUtil.getLoginIdAsLong()));
    }
}
