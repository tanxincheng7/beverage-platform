package com.beverage.platform.credit.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.annotation.RequireStoreOwner;
import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.credit.dto.CreditAccountVo;
import com.beverage.platform.credit.dto.CreditBillDetailVo;
import com.beverage.platform.credit.dto.CreditBillVo;
import com.beverage.platform.credit.dto.CreditLedgerVo;
import com.beverage.platform.credit.dto.CreditRepaymentVo;
import com.beverage.platform.credit.dto.OfflineRepaymentRequest;
import com.beverage.platform.credit.dto.OnlineRepaymentRequest;
import com.beverage.platform.credit.dto.OnlineRepaymentVo;
import com.beverage.platform.credit.dto.PrepayAccountVo;
import com.beverage.platform.credit.dto.PrepayLedgerVo;
import com.beverage.platform.credit.service.CreditQueryService;
import com.beverage.platform.credit.service.CreditRepaymentService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Store Credit 门店赊销账单与还款")
@RestController
@RequestMapping("/api/v1/store/credit")
@RequireStoreOwner
public class StoreCreditController {

    private final CreditQueryService creditQueryService;
    private final CreditRepaymentService repaymentService;

    public StoreCreditController(CreditQueryService creditQueryService,
                                 CreditRepaymentService repaymentService) {
        this.creditQueryService = creditQueryService;
        this.repaymentService = repaymentService;
    }

    @Operation(summary = "本店授信账户（仅 OWNER）")
    @GetMapping("/account")
    public ApiResult<CreditAccountVo> getAccount() {
        return ApiResult.ok(creditQueryService.getStoreAccount());
    }

    @Operation(summary = "本店月结账单列表（仅 OWNER）")
    @GetMapping("/bills")
    public ApiResult<List<CreditBillVo>> listBills(@RequestParam(required = false) String status) {
        return ApiResult.ok(creditQueryService.listStoreBills(status));
    }

    @Operation(summary = "本店月结账单详情（仅 OWNER，按 ID 校验归属防 IDOR）")
    @GetMapping("/bills/{id}")
    public ApiResult<CreditBillDetailVo> getBill(@PathVariable Long id) {
        return ApiResult.ok(creditQueryService.getStoreBill(id));
    }

    @Operation(summary = "本店授信流水（仅 OWNER）")
    @GetMapping("/ledger")
    public ApiResult<List<CreditLedgerVo>> listLedger() {
        return ApiResult.ok(creditQueryService.listStoreLedger());
    }

    @Operation(summary = "本店预存款账户（仅 OWNER）")
    @GetMapping("/prepay")
    public ApiResult<PrepayAccountVo> getPrepay() {
        return ApiResult.ok(creditQueryService.getStorePrepay());
    }

    @Operation(summary = "本店预存款流水（仅 OWNER）")
    @GetMapping("/prepay/ledger")
    public ApiResult<List<PrepayLedgerVo>> listPrepayLedger() {
        return ApiResult.ok(creditQueryService.listStorePrepayLedger());
    }

    @Operation(summary = "本店还款单列表（仅 OWNER）")
    @GetMapping("/repayments")
    public ApiResult<List<CreditRepaymentVo>> listRepayments(@RequestParam(required = false) String status) {
        return ApiResult.ok(repaymentService.listStore(status));
    }

    @Operation(summary = "本店还款单详情（仅 OWNER，按 ID 校验归属防 IDOR）")
    @GetMapping("/repayments/{id}")
    public ApiResult<CreditRepaymentVo> getRepayment(@PathVariable Long id) {
        return ApiResult.ok(repaymentService.getStore(id));
    }

    @Operation(summary = "发起线上还款（微信/支付宝，仅 OWNER）")
    @PostMapping("/repayments/online")
    public ApiResult<OnlineRepaymentVo> createOnlineRepayment(@Valid @RequestBody OnlineRepaymentRequest request) {
        return ApiResult.ok(repaymentService.createOnline(request));
    }

    @Operation(summary = "提交线下对公还款回单（仅 OWNER）")
    @PostMapping("/repayments/offline")
    public ApiResult<CreditRepaymentVo> submitOfflineRepayment(@Valid @RequestBody OfflineRepaymentRequest request) {
        return ApiResult.ok(repaymentService.submitOffline(request));
    }
}
