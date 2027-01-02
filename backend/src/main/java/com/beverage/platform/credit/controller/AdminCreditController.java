package com.beverage.platform.credit.controller;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.common.api.PageResultVo;
import com.beverage.platform.credit.dto.AdjustCreditLimitRequest;
import com.beverage.platform.credit.dto.ApproveRepaymentRequest;
import com.beverage.platform.credit.dto.CreditAccountVo;
import com.beverage.platform.credit.dto.CreditBillDetailVo;
import com.beverage.platform.credit.dto.CreditBillVo;
import com.beverage.platform.credit.dto.CreditLedgerVo;
import com.beverage.platform.credit.dto.CreditRepaymentVo;
import com.beverage.platform.credit.dto.CreditStatusReasonRequest;
import com.beverage.platform.credit.dto.OpenCreditAccountRequest;
import com.beverage.platform.credit.dto.PrepayLedgerVo;
import com.beverage.platform.credit.dto.RejectRepaymentRequest;
import com.beverage.platform.credit.service.CreditAccountAdminService;
import com.beverage.platform.credit.service.CreditQueryService;
import com.beverage.platform.credit.service.CreditRepaymentService;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaMode;
import cn.dev33.satoken.stp.StpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Admin Credit 授信与还款管理")
@RestController
@RequestMapping("/api/v1/admin/credit")
public class AdminCreditController {

    private final CreditAccountAdminService accountAdminService;
    private final CreditQueryService creditQueryService;
    private final CreditRepaymentService repaymentService;

    public AdminCreditController(CreditAccountAdminService accountAdminService,
                                 CreditQueryService creditQueryService,
                                 CreditRepaymentService repaymentService) {
        this.accountAdminService = accountAdminService;
        this.creditQueryService = creditQueryService;
        this.repaymentService = repaymentService;
    }

    @Operation(summary = "开立授信账户（SUPER_ADMIN / FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @PostMapping("/accounts")
    public ApiResult<CreditAccountVo> openAccount(@Valid @RequestBody OpenCreditAccountRequest request) {
        return ApiResult.ok(accountAdminService.openAccount(request.storeId(), request.totalCredit(),
                request.remark(), StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "授信账户列表（SUPER_ADMIN / FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @GetMapping("/accounts")
    public ApiResult<List<CreditAccountVo>> listAccounts(@RequestParam(required = false) String status) {
        return ApiResult.ok(accountAdminService.list(status));
    }

    @Operation(summary = "按门店查询授信账户（SUPER_ADMIN / FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @GetMapping("/accounts/{storeId}")
    public ApiResult<CreditAccountVo> getAccount(@PathVariable Long storeId) {
        return ApiResult.ok(accountAdminService.getByStoreId(storeId));
    }

    @Operation(summary = "调整授信总额度（写只增账本，SUPER_ADMIN / FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @PostMapping("/accounts/{storeId}/adjust-limit")
    public ApiResult<CreditAccountVo> adjustLimit(@PathVariable Long storeId,
                                                  @Valid @RequestBody AdjustCreditLimitRequest request) {
        return ApiResult.ok(accountAdminService.adjustLimit(storeId, request.totalCredit(), request.requestNo(),
                request.remark(), StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "人工冻结授信账户（SUPER_ADMIN / FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @PostMapping("/accounts/{storeId}/freeze")
    public ApiResult<CreditAccountVo> freeze(@PathVariable Long storeId,
                                             @Valid @RequestBody(required = false) CreditStatusReasonRequest request) {
        return ApiResult.ok(accountAdminService.manualFreeze(storeId,
                request == null ? null : request.reason(), StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "人工解冻授信账户（不解除逾期锁定，SUPER_ADMIN / FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @PostMapping("/accounts/{storeId}/unfreeze")
    public ApiResult<CreditAccountVo> unfreeze(@PathVariable Long storeId,
                                               @Valid @RequestBody(required = false) CreditStatusReasonRequest request) {
        return ApiResult.ok(accountAdminService.manualUnfreeze(storeId,
                request == null ? null : request.reason(), StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "后台授信流水分页（SUPER_ADMIN / FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @GetMapping("/ledgers")
    public ApiResult<PageResultVo<CreditLedgerVo>> pageLedgers(
            @RequestParam(required = false) Long storeId,
            @RequestParam(required = false) String bizType,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime startTime,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endTime,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return ApiResult.ok(creditQueryService.pageAdminLedgers(storeId, bizType, startTime, endTime, page, size));
    }

    @Operation(summary = "后台预存款流水分页（SUPER_ADMIN / FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @GetMapping("/prepay-ledgers")
    public ApiResult<PageResultVo<PrepayLedgerVo>> pagePrepayLedgers(
            @RequestParam(required = false) Long storeId,
            @RequestParam(required = false) String bizType,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime startTime,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endTime,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return ApiResult.ok(creditQueryService.pageAdminPrepayLedgers(storeId, bizType, startTime, endTime,
                page, size));
    }

    @Operation(summary = "月结账单列表（SUPER_ADMIN / FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @GetMapping("/bills")
    public ApiResult<List<CreditBillVo>> listBills(@RequestParam(required = false) Long storeId,
                                                   @RequestParam(required = false) String status) {
        return ApiResult.ok(creditQueryService.listAdminBills(storeId, status));
    }

    @Operation(summary = "月结账单详情（SUPER_ADMIN / FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @GetMapping("/bills/{id}")
    public ApiResult<CreditBillDetailVo> getBill(@PathVariable Long id) {
        return ApiResult.ok(creditQueryService.getAdminBill(id));
    }

    @Operation(summary = "还款单列表（SUPER_ADMIN / FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @GetMapping("/repayments")
    public ApiResult<List<CreditRepaymentVo>> listRepayments(@RequestParam(required = false) Long storeId,
                                                             @RequestParam(required = false) String status,
                                                             @RequestParam(required = false) String channel) {
        return ApiResult.ok(repaymentService.listAdmin(storeId, status, channel));
    }

    @Operation(summary = "线下对公还款回单财务核销（重复审批幂等，SUPER_ADMIN / FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @PostMapping("/repayments/{id}/approve")
    public ApiResult<CreditRepaymentVo> approve(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ApproveRepaymentRequest request) {
        return ApiResult.ok(repaymentService.approveOffline(id, request, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "线下对公还款回单财务驳回（原因必填，SUPER_ADMIN / FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @PostMapping("/repayments/{id}/reject")
    public ApiResult<CreditRepaymentVo> reject(@PathVariable Long id,
                                               @Valid @RequestBody RejectRepaymentRequest request) {
        return ApiResult.ok(repaymentService.rejectOffline(id, request, StpUtil.getLoginIdAsLong()));
    }
}
