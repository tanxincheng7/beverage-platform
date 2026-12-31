package com.beverage.platform.sfa.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.sfa.dto.CoordinateRejectRequest;
import com.beverage.platform.sfa.dto.CoordinateSubmitVo;
import com.beverage.platform.sfa.dto.VisitAuditRequest;
import com.beverage.platform.sfa.dto.VisitVo;
import com.beverage.platform.sfa.service.StoreCoordinateService;
import com.beverage.platform.sfa.service.VisitService;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaMode;
import cn.dev33.satoken.stp.StpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "Admin SFA 拜访审批与门店首次坐标审核")
@RestController
@RequestMapping("/api/v1/admin/sfa")
@SaCheckRole(value = {"SALES_MANAGER", "SUPER_ADMIN"}, mode = SaMode.OR)
public class AdminSfaController {

    private final VisitService visitService;
    private final StoreCoordinateService coordinateService;

    public AdminSfaController(VisitService visitService, StoreCoordinateService coordinateService) {
        this.visitService = visitService;
        this.coordinateService = coordinateService;
    }

    @Operation(summary = "后台拜访记录列表（SALES_MANAGER/SUPER_ADMIN）")
    @GetMapping("/visits")
    public ApiResult<List<VisitVo>> listVisits(@RequestParam(required = false) String status,
                                               @RequestParam(required = false) Long salesmanId,
                                               @RequestParam(required = false) Long storeId) {
        return ApiResult.ok(visitService.listAdmin(status, salesmanId, storeId));
    }

    @Operation(summary = "后台审批拜访记录（PENDING_REVIEW -> APPROVED/REJECTED）")
    @PostMapping("/visits/{id}/audit")
    public ApiResult<VisitVo> auditVisit(@PathVariable Long id,
                                         @RequestBody(required = false) VisitAuditRequest request) {
        return ApiResult.ok(visitService.audit(StpUtil.getLoginIdAsLong(), id, request));
    }

    @Operation(summary = "门店首次坐标提报列表")
    @GetMapping("/store-coordinates")
    public ApiResult<List<CoordinateSubmitVo>> listCoordinates(@RequestParam(required = false) String status,
                                                               @RequestParam(required = false) Long storeId) {
        return ApiResult.ok(coordinateService.list(status, storeId));
    }

    @Operation(summary = "审核通过门店首次坐标并原子锁定（已锁坐标禁止覆盖）")
    @PostMapping("/store-coordinates/{id}/approve")
    public ApiResult<CoordinateSubmitVo> approveCoordinate(@PathVariable Long id) {
        return ApiResult.ok(coordinateService.approve(StpUtil.getLoginIdAsLong(), id));
    }

    @Operation(summary = "驳回门店首次坐标提报（原因必填）")
    @PostMapping("/store-coordinates/{id}/reject")
    public ApiResult<CoordinateSubmitVo> rejectCoordinate(@PathVariable Long id,
                                                          @RequestBody(required = false) CoordinateRejectRequest request) {
        return ApiResult.ok(coordinateService.reject(StpUtil.getLoginIdAsLong(), id,
                request == null ? null : request.auditRemark()));
    }
}
