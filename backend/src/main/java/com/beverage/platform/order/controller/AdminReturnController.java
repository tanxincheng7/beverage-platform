package com.beverage.platform.order.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.order.dto.ApproveReturnRequest;
import com.beverage.platform.order.dto.GiftDebtSettleRequest;
import com.beverage.platform.order.dto.GiftDebtVo;
import com.beverage.platform.order.dto.OfflineSettleRequest;
import com.beverage.platform.order.dto.ReceiveReturnRequest;
import com.beverage.platform.order.dto.RejectReturnRequest;
import com.beverage.platform.order.dto.ReturnOrderVo;
import com.beverage.platform.order.service.ReturnService;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaMode;
import cn.dev33.satoken.stp.StpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Admin Return 后台售后审核/入库/结算/赠品欠款")
@RestController
@RequestMapping("/api/v1/admin/returns")
public class AdminReturnController {

    private final ReturnService returnService;

    public AdminReturnController(ReturnService returnService) {
        this.returnService = returnService;
    }

    @Operation(summary = "售后单列表")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE", "FINANCE"}, mode = SaMode.OR)
    @GetMapping
    public ApiResult<List<ReturnOrderVo>> list(@RequestParam(required = false) String status,
                                               @RequestParam(required = false) Long orderId,
                                               @RequestParam(required = false) Long storeId) {
        return ApiResult.ok(returnService.listAdmin(status, orderId, storeId));
    }

    @Operation(summary = "赠品欠款列表（SUPER_ADMIN / FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @GetMapping("/gift-debts")
    public ApiResult<List<GiftDebtVo>> listGiftDebts(@RequestParam(required = false) String status,
                                                     @RequestParam(required = false) Long orderId,
                                                     @RequestParam(required = false) Long storeId) {
        return ApiResult.ok(returnService.listGiftDebts(status, orderId, storeId));
    }

    @Operation(summary = "赠品欠款手动标记已收/已冲抵（SUPER_ADMIN / FINANCE）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @PostMapping("/gift-debts/{id}/settle")
    public ApiResult<GiftDebtVo> settleGiftDebt(@PathVariable Long id,
                                                @Valid @RequestBody GiftDebtSettleRequest request) {
        return ApiResult.ok(returnService.settleGiftDebt(id, request, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "售后单详情")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE", "FINANCE"}, mode = SaMode.OR)
    @GetMapping("/{id}")
    public ApiResult<ReturnOrderVo> detail(@PathVariable Long id) {
        return ApiResult.ok(returnService.adminDetail(id));
    }

    @Operation(summary = "审核通过（SUPER_ADMIN / ADMIN；后端重算金额与赠品累计差分）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @PostMapping("/{id}/approve")
    public ApiResult<ReturnOrderVo> approve(@PathVariable Long id,
                                            @Valid @RequestBody(required = false) ApproveReturnRequest request) {
        return ApiResult.ok(returnService.approve(id, request, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "审核驳回（SUPER_ADMIN / ADMIN；驳回原因必填）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @PostMapping("/{id}/reject")
    public ApiResult<ReturnOrderVo> reject(@PathVariable Long id,
                                           @Valid @RequestBody RejectReturnRequest request) {
        return ApiResult.ok(returnService.reject(id, request, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "仓库确认收货分流入库（SUPER_ADMIN / WAREHOUSE；逐项 GOOD_STOCK/SCRAP_STOCK）")
    @SaCheckRole(value = {"SUPER_ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @PostMapping("/{id}/receive")
    public ApiResult<ReturnOrderVo> receive(@PathVariable Long id,
                                            @Valid @RequestBody ReceiveReturnRequest request) {
        return ApiResult.ok(returnService.receive(id, request, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "对公已核销单财务结算（SUPER_ADMIN / FINANCE；PREPAY 或 MANUAL_REFUND）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @PostMapping("/{id}/offline-settle")
    public ApiResult<ReturnOrderVo> offlineSettle(@PathVariable Long id,
                                                  @Valid @RequestBody OfflineSettleRequest request) {
        return ApiResult.ok(returnService.offlineSettle(id, request, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "受控重试线上售后退款（SUPER_ADMIN / FINANCE；旧 FAILED 保留并查单防双退）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @PostMapping("/{id}/retry-refund")
    public ApiResult<ReturnOrderVo> retryRefund(@PathVariable Long id) {
        return ApiResult.ok(returnService.retryRefund(id));
    }
}
