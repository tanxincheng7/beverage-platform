package com.beverage.platform.payment.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.annotation.RequireStoreMember;
import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.payment.dto.OfflineTransferRequest;
import com.beverage.platform.payment.dto.PaymentCreateRequest;
import com.beverage.platform.payment.dto.PaymentCreateVo;
import com.beverage.platform.payment.dto.PaymentRecordVo;
import com.beverage.platform.payment.service.OfflineTransferService;
import com.beverage.platform.payment.service.PaymentService;

import jakarta.validation.Valid;

/**
 * 门店端支付接口：发起线上支付、提交对公转账回单。门店归属一律取服务端 StoreContext。
 */
@RestController
@RequestMapping("/api/v1/store/payments")
@RequireStoreMember
public class StorePaymentController {

    private final PaymentService paymentService;
    private final OfflineTransferService offlineTransferService;

    public StorePaymentController(PaymentService paymentService, OfflineTransferService offlineTransferService) {
        this.paymentService = paymentService;
        this.offlineTransferService = offlineTransferService;
    }

    @PostMapping
    public ApiResult<PaymentCreateVo> createPayment(@Valid @RequestBody PaymentCreateRequest request) {
        return ApiResult.ok(paymentService.createPayment(request));
    }

    @PostMapping("/offline-transfer")
    public ApiResult<PaymentRecordVo> submitOfflineTransfer(@Valid @RequestBody OfflineTransferRequest request) {
        return ApiResult.ok(offlineTransferService.submitOfflineTransfer(request));
    }
}
