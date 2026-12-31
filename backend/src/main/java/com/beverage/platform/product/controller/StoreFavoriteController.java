package com.beverage.platform.product.controller;

import java.util.List;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.annotation.RequireStoreMember;
import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.product.dto.AddFavoriteRequest;
import com.beverage.platform.product.dto.FavoriteDeleteVo;
import com.beverage.platform.product.dto.StoreFavoriteVo;
import com.beverage.platform.product.service.StoreFavoriteService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Store Favorite 门店常购清单")
@RequireStoreMember
@RestController
@RequestMapping("/api/v1/store/favorites")
public class StoreFavoriteController {

    private final StoreFavoriteService storeFavoriteService;

    public StoreFavoriteController(StoreFavoriteService storeFavoriteService) {
        this.storeFavoriteService = storeFavoriteService;
    }

    @Operation(summary = "当前门店常购清单（区域过滤 + 防扒价脱敏；忽略请求里的 storeId）")
    @GetMapping
    public ApiResult<List<StoreFavoriteVo>> list() {
        return ApiResult.ok(storeFavoriteService.listFavorites());
    }

    @Operation(summary = "收藏商品（重复收藏幂等）")
    @PostMapping
    public ApiResult<StoreFavoriteVo> add(@Valid @RequestBody AddFavoriteRequest request) {
        return ApiResult.ok(storeFavoriteService.addFavorite(request.skuId()));
    }

    @Operation(summary = "删除常购项（归属校验：跨门店 403 PRODUCT_403_001）")
    @DeleteMapping("/{favoriteId}")
    public ApiResult<FavoriteDeleteVo> delete(@PathVariable Long favoriteId) {
        return ApiResult.ok(new FavoriteDeleteVo(storeFavoriteService.deleteFavorite(favoriteId)));
    }
}
