package com.beverage.platform.customer.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.auth.facade.CurrentUserContextFacade;
import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.customer.dto.AssignSalesmanRequest;
import com.beverage.platform.customer.dto.HandoverRequest;
import com.beverage.platform.customer.dto.HandoverResultVo;
import com.beverage.platform.customer.dto.SalesmanOptionVo;
import com.beverage.platform.customer.dto.StoreAuditRequest;
import com.beverage.platform.customer.dto.StoreDetailVo;
import com.beverage.platform.customer.service.CustomerStoreService;
import com.beverage.platform.customer.service.HandoverService;
import com.beverage.platform.customer.service.SalesmanAssignService;
import com.beverage.platform.customer.service.SalesmanDirectoryService;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaMode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Admin Customer 门店管理")
@RestController
@RequestMapping("/api/v1/admin/customers")
public class AdminCustomerController {

    private final CustomerStoreService customerStoreService;
    private final SalesmanAssignService salesmanAssignService;
    private final HandoverService handoverService;
    private final SalesmanDirectoryService salesmanDirectoryService;
    private final CurrentUserContextFacade currentUserContextFacade;

    public AdminCustomerController(CustomerStoreService customerStoreService,
                                   SalesmanAssignService salesmanAssignService,
                                   HandoverService handoverService,
                                   SalesmanDirectoryService salesmanDirectoryService,
                                   CurrentUserContextFacade currentUserContextFacade) {
        this.customerStoreService = customerStoreService;
        this.salesmanAssignService = salesmanAssignService;
        this.handoverService = handoverService;
        this.salesmanDirectoryService = salesmanDirectoryService;
        this.currentUserContextFacade = currentUserContextFacade;
    }

    @Operation(summary = "启用业务员下拉选项（手机号脱敏）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "SALES_MANAGER"}, mode = SaMode.OR)
    @GetMapping("/salesmen")
    public ApiResult<List<SalesmanOptionVo>> listSalesmen() {
        return ApiResult.ok(salesmanDirectoryService.listEnabledSalesmen());
    }

    @Operation(summary = "后台门店列表（SUPER_ADMIN / ADMIN / SALES_MANAGER）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "SALES_MANAGER"}, mode = SaMode.OR)
    @GetMapping("/stores")
    public ApiResult<List<StoreDetailVo>> listStores(
            @RequestParam(required = false) String authStatus,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long salesmanId) {
        return ApiResult.ok(customerStoreService.adminListStores(authStatus, keyword, salesmanId));
    }

    @Operation(summary = "后台门店详情")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "SALES_MANAGER"}, mode = SaMode.OR)
    @GetMapping("/stores/{storeId}")
    public ApiResult<StoreDetailVo> getStore(@PathVariable Long storeId) {
        return ApiResult.ok(customerStoreService.adminGetStoreDetail(storeId));
    }

    @Operation(summary = "门店认证审核（仅 PENDING 可审核；SUPER_ADMIN / ADMIN）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
    @PostMapping("/stores/{storeId}/audit")
    public ApiResult<StoreDetailVo> auditStore(@PathVariable Long storeId,
                                               @Valid @RequestBody StoreAuditRequest request) {
        return ApiResult.ok(customerStoreService.auditStore(storeId, request, currentUserContextFacade.currentUserId()));
    }

    @Operation(summary = "后台分配业务员归属（校验区域覆盖，跨区 409 STORE_409_002）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "SALES_MANAGER"}, mode = SaMode.OR)
    @PostMapping("/stores/{storeId}/assign-salesman")
    public ApiResult<StoreDetailVo> assignSalesman(@PathVariable Long storeId,
                                                   @Valid @RequestBody AssignSalesmanRequest request) {
        return ApiResult.ok(salesmanAssignService.assignByAdmin(storeId, request.salesmanId(),
                currentUserContextFacade.currentUserId()));
    }

    @Operation(summary = "离职一键交接（门店域；仅 SUPER_ADMIN / SALES_MANAGER）")
    @SaCheckRole(value = {"SUPER_ADMIN", "SALES_MANAGER"}, mode = SaMode.OR)
    @PostMapping("/handover")
    public ApiResult<HandoverResultVo> handover(@Valid @RequestBody HandoverRequest request) {
        return ApiResult.ok(handoverService.handover(request, currentUserContextFacade.currentUserId()));
    }
}
