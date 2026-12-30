package com.beverage.platform.product.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.product.dto.AreaRuleCreateRequest;
import com.beverage.platform.product.dto.AreaRuleVo;
import com.beverage.platform.product.dto.BatchDeleteVo;
import com.beverage.platform.product.dto.CategoryCreateRequest;
import com.beverage.platform.product.dto.CategoryUpdateRequest;
import com.beverage.platform.product.dto.CategoryVo;
import com.beverage.platform.product.dto.IdsRequest;
import com.beverage.platform.product.dto.PromoRuleSaveRequest;
import com.beverage.platform.product.dto.PromoRuleVo;
import com.beverage.platform.product.dto.SkuAdminVo;
import com.beverage.platform.product.dto.SkuSaveRequest;
import com.beverage.platform.product.dto.SpuSaveRequest;
import com.beverage.platform.product.dto.SpuVo;
import com.beverage.platform.product.service.AreaRuleAdminService;
import com.beverage.platform.product.service.ProductAdminService;
import com.beverage.platform.product.service.PromoRuleAdminService;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaMode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 后台商品管理接口：仅 SUPER_ADMIN / ADMIN。
 */
@Tag(name = "Admin Product 商品后台管理")
@SaCheckRole(value = {"SUPER_ADMIN", "ADMIN"}, mode = SaMode.OR)
@RestController
@RequestMapping("/api/v1/admin/products")
public class AdminProductController {

    private final ProductAdminService productAdminService;
    private final AreaRuleAdminService areaRuleAdminService;
    private final PromoRuleAdminService promoRuleAdminService;

    public AdminProductController(ProductAdminService productAdminService,
                                  AreaRuleAdminService areaRuleAdminService,
                                  PromoRuleAdminService promoRuleAdminService) {
        this.productAdminService = productAdminService;
        this.areaRuleAdminService = areaRuleAdminService;
        this.promoRuleAdminService = promoRuleAdminService;
    }

    // ---------- 分类 ----------

    @Operation(summary = "分类列表")
    @GetMapping("/categories")
    public ApiResult<List<CategoryVo>> listCategories() {
        return ApiResult.ok(productAdminService.listCategories());
    }

    @Operation(summary = "新增分类")
    @PostMapping("/categories")
    public ApiResult<CategoryVo> createCategory(@Valid @RequestBody CategoryCreateRequest request) {
        return ApiResult.ok(productAdminService.createCategory(request));
    }

    @Operation(summary = "更新分类")
    @PutMapping("/categories/{id}")
    public ApiResult<CategoryVo> updateCategory(@PathVariable Long id,
                                                @Valid @RequestBody CategoryUpdateRequest request) {
        return ApiResult.ok(productAdminService.updateCategory(id, request));
    }

    @Operation(summary = "批量删除分类（存在子分类或商品时拒绝）")
    @PostMapping("/categories/batch-delete")
    public ApiResult<BatchDeleteVo> batchDeleteCategories(@Valid @RequestBody IdsRequest request) {
        return ApiResult.ok(new BatchDeleteVo(productAdminService.batchDeleteCategories(request.ids())));
    }

    // ---------- SPU ----------

    @Operation(summary = "SPU 列表")
    @GetMapping("/spus")
    public ApiResult<List<SpuVo>> listSpus(@RequestParam(required = false) Long categoryId,
                                           @RequestParam(required = false) String status,
                                           @RequestParam(required = false) String keyword) {
        return ApiResult.ok(productAdminService.listSpus(categoryId, status, keyword));
    }

    @Operation(summary = "新增 SPU（默认 OFF_SHELF）")
    @PostMapping("/spus")
    public ApiResult<SpuVo> createSpu(@Valid @RequestBody SpuSaveRequest request) {
        return ApiResult.ok(productAdminService.createSpu(request));
    }

    @Operation(summary = "更新 SPU（含上下架 ON_SHELF/OFF_SHELF）")
    @PutMapping("/spus/{id}")
    public ApiResult<SpuVo> updateSpu(@PathVariable Long id, @Valid @RequestBody SpuSaveRequest request) {
        return ApiResult.ok(productAdminService.updateSpu(id, request));
    }

    @Operation(summary = "批量删除 SPU")
    @PostMapping("/spus/batch-delete")
    public ApiResult<BatchDeleteVo> batchDeleteSpus(@Valid @RequestBody IdsRequest request) {
        return ApiResult.ok(new BatchDeleteVo(productAdminService.batchDeleteSpus(request.ids())));
    }

    // ---------- SKU ----------

    @Operation(summary = "SKU 列表")
    @GetMapping("/skus")
    public ApiResult<List<SkuAdminVo>> listSkus(@RequestParam(required = false) Long spuId,
                                                @RequestParam(required = false) String status,
                                                @RequestParam(required = false) String keyword) {
        return ApiResult.ok(productAdminService.listSkus(spuId, status, keyword));
    }

    @Operation(summary = "新增整箱 SKU（默认 OFF_SHELF）")
    @PostMapping("/skus")
    public ApiResult<SkuAdminVo> createSku(@Valid @RequestBody SkuSaveRequest request) {
        return ApiResult.ok(productAdminService.createSku(request));
    }

    @Operation(summary = "更新 SKU（含上下架）")
    @PutMapping("/skus/{id}")
    public ApiResult<SkuAdminVo> updateSku(@PathVariable Long id, @Valid @RequestBody SkuSaveRequest request) {
        return ApiResult.ok(productAdminService.updateSku(id, request));
    }

    @Operation(summary = "批量删除 SKU")
    @PostMapping("/skus/batch-delete")
    public ApiResult<BatchDeleteVo> batchDeleteSkus(@Valid @RequestBody IdsRequest request) {
        return ApiResult.ok(new BatchDeleteVo(productAdminService.batchDeleteSkus(request.ids())));
    }

    // ---------- 区域限售规则 ----------

    @Operation(summary = "区域限售规则列表")
    @GetMapping("/area-rules")
    public ApiResult<List<AreaRuleVo>> listAreaRules(@RequestParam(required = false) String targetType,
                                                     @RequestParam(required = false) Long targetId) {
        return ApiResult.ok(areaRuleAdminService.list(targetType, targetId));
    }

    @Operation(summary = "新增区域限售规则（ALLOW/DENY）")
    @PostMapping("/area-rules")
    public ApiResult<AreaRuleVo> createAreaRule(@Valid @RequestBody AreaRuleCreateRequest request) {
        return ApiResult.ok(areaRuleAdminService.create(request));
    }

    @Operation(summary = "批量删除区域限售规则")
    @PostMapping("/area-rules/batch-delete")
    public ApiResult<BatchDeleteVo> batchDeleteAreaRules(@Valid @RequestBody IdsRequest request) {
        return ApiResult.ok(new BatchDeleteVo(areaRuleAdminService.batchDelete(request.ids())));
    }

    // ---------- 买赠/满赠规则 ----------

    @Operation(summary = "买赠/满赠规则列表")
    @GetMapping("/promo-rules")
    public ApiResult<List<PromoRuleVo>> listPromoRules() {
        return ApiResult.ok(promoRuleAdminService.list());
    }

    @Operation(summary = "新增买赠/满赠规则")
    @PostMapping("/promo-rules")
    public ApiResult<PromoRuleVo> createPromoRule(@Valid @RequestBody PromoRuleSaveRequest request) {
        return ApiResult.ok(promoRuleAdminService.create(request));
    }

    @Operation(summary = "更新买赠/满赠规则")
    @PutMapping("/promo-rules/{id}")
    public ApiResult<PromoRuleVo> updatePromoRule(@PathVariable Long id, @Valid @RequestBody PromoRuleSaveRequest request) {
        return ApiResult.ok(promoRuleAdminService.update(id, request));
    }

    @Operation(summary = "批量删除买赠/满赠规则")
    @PostMapping("/promo-rules/batch-delete")
    public ApiResult<BatchDeleteVo> batchDeletePromoRules(@Valid @RequestBody IdsRequest request) {
        return ApiResult.ok(new BatchDeleteVo(promoRuleAdminService.batchDelete(request.ids())));
    }
}
