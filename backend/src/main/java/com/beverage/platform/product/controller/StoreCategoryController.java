package com.beverage.platform.product.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.annotation.RequireStoreMember;
import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.product.dto.CategoryVo;
import com.beverage.platform.product.service.StoreProductService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "Store Category 门店端商品分类")
@RequireStoreMember
@RestController
@RequestMapping("/api/v1/store/categories")
public class StoreCategoryController {

    private final StoreProductService storeProductService;

    public StoreCategoryController(StoreProductService storeProductService) {
        this.storeProductService = storeProductService;
    }

    @Operation(summary = "门店端启用分类列表（仅 ENABLED，按 sort ASC, id ASC）")
    @GetMapping
    public ApiResult<List<CategoryVo>> list() {
        return ApiResult.ok(storeProductService.listStoreCategories());
    }
}
