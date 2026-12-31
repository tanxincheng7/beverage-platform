package com.beverage.platform.order.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.order.dto.AssistedOrderCreateRequest;
import com.beverage.platform.order.dto.AssistedOrderVo;
import com.beverage.platform.order.service.OrderCreateService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "SFA Order 业务员代下单（模式 A）")
@RestController
@RequestMapping("/api/v1/sfa/orders")
public class SfaOrderController {

    private final OrderCreateService orderCreateService;

    public SfaOrderController(OrderCreateService orderCreateService) {
        this.orderCreateService = orderCreateService;
    }

    @Operation(summary = "业务员代下单（仅门店归属 SALESMAN；现结 WAIT_PAY / 赊销 WAIT_OWNER_CONFIRM 并生成分享令牌）")
    @PostMapping("/assisted")
    public ApiResult<AssistedOrderVo> createAssistedOrder(@Valid @RequestBody AssistedOrderCreateRequest request) {
        return ApiResult.ok(orderCreateService.createAssistedOrder(request));
    }
}
