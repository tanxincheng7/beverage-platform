package com.beverage.platform.job.reconcile;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.job.scheduler.PlatformMaintenanceScheduler;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaMode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "Admin Ops 资金/库存守恒巡检")
@RestController
@RequestMapping("/api/v1/admin/ops")
public class AdminOpsReconcileController {

    private final PlatformMaintenanceScheduler scheduler;

    public AdminOpsReconcileController(PlatformMaintenanceScheduler scheduler) {
        this.scheduler = scheduler;
    }

    @Operation(summary = "手动触发只读资金/库存守恒巡检（仅 SUPER_ADMIN / FINANCE；不修改任何账本数据）")
    @SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)
    @PostMapping("/reconcile")
    public ApiResult<ReconcileReportVo> reconcile() {
        return ApiResult.ok(scheduler.reconcileNow());
    }
}
