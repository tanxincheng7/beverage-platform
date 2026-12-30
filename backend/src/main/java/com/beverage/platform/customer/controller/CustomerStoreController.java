package com.beverage.platform.customer.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.annotation.RequireStoreOwner;
import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.customer.dto.AddMemberRequest;
import com.beverage.platform.customer.dto.MemberVo;
import com.beverage.platform.customer.dto.StoreApplyRequest;
import com.beverage.platform.customer.dto.StoreDetailVo;
import com.beverage.platform.customer.dto.StoreSummaryVo;
import com.beverage.platform.customer.dto.StoreUpdateRequest;
import com.beverage.platform.customer.dto.UpdateMemberRequest;
import com.beverage.platform.customer.service.CustomerStoreService;
import com.beverage.platform.customer.service.SalesmanAssignService;
import com.beverage.platform.customer.service.StoreMemberService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Customer 门店域")
@RestController
@RequestMapping("/api/v1/customer")
public class CustomerStoreController {

    private final CustomerStoreService customerStoreService;
    private final StoreMemberService storeMemberService;
    private final SalesmanAssignService salesmanAssignService;

    public CustomerStoreController(CustomerStoreService customerStoreService,
                                   StoreMemberService storeMemberService,
                                   SalesmanAssignService salesmanAssignService) {
        this.customerStoreService = customerStoreService;
        this.storeMemberService = storeMemberService;
        this.salesmanAssignService = salesmanAssignService;
    }

    @Operation(summary = "门店入驻提交（默认 PENDING，提交人自动成为 OWNER，坐标统一 gcj02）")
    @PostMapping("/stores/apply")
    public ApiResult<StoreDetailVo> applyStore(@Valid @RequestBody StoreApplyRequest request) {
        return ApiResult.ok(customerStoreService.applyStore(request));
    }

    @Operation(summary = "门店详情（防 IDOR：管理员/本店启用成员/归属业务员可见）")
    @GetMapping("/stores/{storeId}")
    public ApiResult<StoreDetailVo> getStoreDetail(@PathVariable Long storeId) {
        return ApiResult.ok(customerStoreService.getStoreDetail(storeId));
    }

    @Operation(summary = "更新门店资料（仅本店 OWNER，按路径 storeId 归属校验防 IDOR）")
    @RequireStoreOwner
    @PutMapping("/stores/{storeId}")
    public ApiResult<StoreDetailVo> updateStore(@PathVariable Long storeId,
                                                @Valid @RequestBody StoreUpdateRequest request) {
        return ApiResult.ok(customerStoreService.updateStore(storeId, request));
    }

    @Operation(summary = "我关联的全部门店（老板账号多店切换用）")
    @GetMapping("/my/stores")
    public ApiResult<List<StoreSummaryVo>> myStores() {
        return ApiResult.ok(customerStoreService.listMyStores());
    }

    @Operation(summary = "门店成员列表（仅本店 OWNER）")
    @RequireStoreOwner
    @GetMapping("/stores/{storeId}/members")
    public ApiResult<List<MemberVo>> listMembers(@PathVariable Long storeId) {
        return ApiResult.ok(storeMemberService.listMembers(storeId));
    }

    @Operation(summary = "新增/绑定 STAFF 子账号（仅本店 OWNER）")
    @RequireStoreOwner
    @PostMapping("/stores/{storeId}/members")
    public ApiResult<MemberVo> addMember(@PathVariable Long storeId,
                                         @Valid @RequestBody AddMemberRequest request) {
        return ApiResult.ok(storeMemberService.addStaff(storeId, request));
    }

    @Operation(summary = "启用/禁用 STAFF 或设置权限位（仅本店 OWNER）")
    @RequireStoreOwner
    @PutMapping("/stores/{storeId}/members/{memberId}")
    public ApiResult<MemberVo> updateMember(@PathVariable Long storeId,
                                            @PathVariable Long memberId,
                                            @RequestBody UpdateMemberRequest request) {
        return ApiResult.ok(storeMemberService.updateMember(storeId, memberId, request));
    }

    @Operation(summary = "业务员认领公海门店（需 SALESMAN 角色且区域覆盖）")
    @PostMapping("/stores/{storeId}/claim")
    public ApiResult<StoreDetailVo> claimStore(@PathVariable Long storeId) {
        return ApiResult.ok(salesmanAssignService.claimStore(storeId));
    }
}
