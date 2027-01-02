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
import com.beverage.platform.common.api.PageResultVo;
import com.beverage.platform.common.enums.RoleCode;
import com.beverage.platform.product.dto.QuoteRequest;
import com.beverage.platform.product.dto.QuoteResultVo;
import com.beverage.platform.product.dto.StoreSkuVo;
import com.beverage.platform.sfa.dto.SfaStoreVo;
import com.beverage.platform.sfa.service.SfaStoreService;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaMode;
import cn.dev33.satoken.stp.StpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "SFA Store 业务员名下门店与代下单选品报价")
@RestController
@RequestMapping("/api/v1/sfa")
@SaCheckRole(value = {"SALESMAN", "SALES_MANAGER", "SUPER_ADMIN"}, mode = SaMode.OR)
public class SfaStoreController {

    private final SfaStoreService sfaStoreService;

    public SfaStoreController(SfaStoreService sfaStoreService) {
        this.sfaStoreService = sfaStoreService;
    }

    @Operation(summary = "名下门店分页列表（SALESMAN 强制仅本人名下；SALES_MANAGER/SUPER_ADMIN 可查全部）")
    @GetMapping("/stores")
    public ApiResult<PageResultVo<SfaStoreVo>> listStores(@RequestParam(required = false) String keyword,
                                                          @RequestParam(required = false) Integer page,
                                                          @RequestParam(required = false) Integer size) {
        long currentUserId = StpUtil.getLoginIdAsLong();
        boolean managerView = isManagerView();
        Long salesmanFilter = managerView ? null : currentUserId;
        return ApiResult.ok(sfaStoreService.listStores(salesmanFilter, keyword, page, size));
    }

    @Operation(summary = "代下单选品列表（强校验门店归属业务员；复用门店区域限售与未认证防扒价）")
    @GetMapping("/stores/{storeId}/products")
    public ApiResult<List<StoreSkuVo>> listProducts(@PathVariable Long storeId,
                                                    @RequestParam(required = false) Long categoryId,
                                                    @RequestParam(required = false) String keyword) {
        long currentUserId = StpUtil.getLoginIdAsLong();
        return ApiResult.ok(sfaStoreService.listProducts(currentUserId, isManagerView(), storeId, categoryId,
                keyword));
    }

    @Operation(summary = "代下单报价预览（强校验门店归属业务员；后端重算 4 级价/赠品，未认证门店 400 STORE_400_001）")
    @PostMapping("/stores/{storeId}/quote")
    public ApiResult<QuoteResultVo> quote(@PathVariable Long storeId,
                                         @Valid @RequestBody QuoteRequest request) {
        long currentUserId = StpUtil.getLoginIdAsLong();
        return ApiResult.ok(sfaStoreService.quote(currentUserId, isManagerView(), storeId, request.items()));
    }

    private static boolean isManagerView() {
        return StpUtil.hasRole(RoleCode.SUPER_ADMIN.name()) || StpUtil.hasRole(RoleCode.SALES_MANAGER.name());
    }
}
