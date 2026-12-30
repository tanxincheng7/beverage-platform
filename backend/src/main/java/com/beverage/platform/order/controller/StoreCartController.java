package com.beverage.platform.order.controller;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.annotation.RequireStoreMember;
import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.order.dto.CartAddRequest;
import com.beverage.platform.order.dto.CartUpdateRequest;
import com.beverage.platform.order.dto.CartVo;
import com.beverage.platform.order.service.CartService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Store Cart 门店购物车")
@RequireStoreMember
@RestController
@RequestMapping("/api/v1/store/cart")
public class StoreCartController {

    private final CartService cartService;

    public StoreCartController(CartService cartService) {
        this.cartService = cartService;
    }

    @Operation(summary = "购物车列表（实时重算价格、区域过滤、防扒价脱敏；门店取上下文忽略 storeId）")
    @GetMapping
    public ApiResult<CartVo> getCart() {
        return ApiResult.ok(cartService.getCart());
    }

    @Operation(summary = "加购（同 SKU 数量累加；校验上架/区域）")
    @PostMapping("/items")
    public ApiResult<CartVo> addItem(@Valid @RequestBody CartAddRequest request) {
        return ApiResult.ok(cartService.addItem(request.skuId(), request.qty()));
    }

    @Operation(summary = "修改箱数")
    @PutMapping("/items/{skuId}")
    public ApiResult<CartVo> updateItem(@PathVariable Long skuId, @Valid @RequestBody CartUpdateRequest request) {
        return ApiResult.ok(cartService.updateItem(skuId, request.qty()));
    }

    @Operation(summary = "删除购物车单项")
    @DeleteMapping("/items/{skuId}")
    public ApiResult<CartVo> removeItem(@PathVariable Long skuId) {
        return ApiResult.ok(cartService.removeItem(skuId));
    }

    @Operation(summary = "清空购物车")
    @DeleteMapping
    public ApiResult<Void> clearCart() {
        cartService.clearCart();
        return ApiResult.ok();
    }
}
