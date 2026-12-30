package com.beverage.platform.product.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.annotation.RequireStoreMember;
import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.product.dto.QuoteRequest;
import com.beverage.platform.product.dto.QuoteResultVo;
import com.beverage.platform.product.dto.StoreSkuDetailVo;
import com.beverage.platform.product.dto.StoreSkuVo;
import com.beverage.platform.product.service.StoreProductService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Store Product 门店端商品")
@RequireStoreMember
@RestController
@RequestMapping("/api/v1/store/products")
public class StoreProductController {

    private final StoreProductService storeProductService;

    public StoreProductController(StoreProductService storeProductService) {
        this.storeProductService = storeProductService;
    }

    @Operation(summary = "门店端商品列表（ON_SHELF + 区域限售过滤 + 防扒价脱敏）")
    @GetMapping
    public ApiResult<List<StoreSkuVo>> list(@RequestParam(required = false) Long categoryId,
                                            @RequestParam(required = false) String keyword) {
        return ApiResult.ok(storeProductService.listStoreProducts(categoryId, keyword));
    }

    @Operation(summary = "门店端商品详情（下架/区域不可售分别 409/422；防扒价脱敏）")
    @GetMapping("/{skuId}")
    public ApiResult<StoreSkuDetailVo> detail(@PathVariable Long skuId) {
        return ApiResult.ok(storeProductService.getStoreProductDetail(skuId));
    }

    @Operation(summary = "报价预览（后端重算 4 级价格 + MOQ/混批校验 + 赠品明细；未认证门店 400 STORE_400_001）")
    @PostMapping("/quote")
    public ApiResult<QuoteResultVo> quote(@Valid @RequestBody QuoteRequest request) {
        return ApiResult.ok(storeProductService.quote(request));
    }
}
