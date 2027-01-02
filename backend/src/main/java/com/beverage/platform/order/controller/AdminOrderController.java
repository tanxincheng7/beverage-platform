package com.beverage.platform.order.controller;

import java.time.LocalDateTime;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.common.api.PageResultVo;
import com.beverage.platform.order.dto.AdminOrderSummaryVo;
import com.beverage.platform.order.dto.ConfirmDeliveryRequest;
import com.beverage.platform.order.dto.DeliverySlipVo;
import com.beverage.platform.order.dto.OrderDetailVo;
import com.beverage.platform.order.dto.ReassignWarehouseRequest;
import com.beverage.platform.order.dto.ShipRequest;
import com.beverage.platform.order.service.OrderFulfillmentService;
import com.beverage.platform.order.service.OrderQueryService;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaMode;
import cn.dev33.satoken.stp.StpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "Admin Order 后台订单履约")
@RestController
@RequestMapping("/api/v1/admin/orders")
public class AdminOrderController {

    private final OrderQueryService orderQueryService;
    private final OrderFulfillmentService orderFulfillmentService;

    public AdminOrderController(OrderQueryService orderQueryService,
                                OrderFulfillmentService orderFulfillmentService) {
        this.orderQueryService = orderQueryService;
        this.orderFulfillmentService = orderFulfillmentService;
    }

    @Operation(summary = "后台订单分页列表（手机号脱敏，支持多条件筛选）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE", "FINANCE"}, mode = SaMode.OR)
    @GetMapping
    public ApiResult<PageResultVo<AdminOrderSummaryVo>> list(
            @RequestParam(required = false) String orderNo,
            @RequestParam(required = false) Long storeId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String deliveryType,
            @RequestParam(required = false) String settlementType,
            @RequestParam(required = false) Boolean isProxyOrder,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime startTime,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endTime,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return ApiResult.ok(orderQueryService.pageAdminOrders(orderNo, storeId, status, deliveryType,
                settlementType, isProxyOrder, startTime, endTime, page, size));
    }

    @Operation(summary = "订单详情（后台角色可看全部）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @GetMapping("/{id}")
    public ApiResult<OrderDetailVo> detail(@PathVariable Long id) {
        return ApiResult.ok(orderQueryService.detailById(id));
    }

    @Operation(summary = "开始配货/锁单（PAID_WAIT_PICK -> PICKING，与自助秒退并发互斥；同操作人重复点击幂等）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @PostMapping("/{id}/start-picking")
    public ApiResult<OrderDetailVo> startPicking(@PathVariable Long id) {
        return ApiResult.ok(orderFulfillmentService.startPicking(id, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "人工改派换仓（仅 PAID_WAIT_PICK；原子释放原仓+锁新仓，失败整体回滚）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @PostMapping("/{id}/reassign-warehouse")
    public ApiResult<OrderDetailVo> reassignWarehouse(@PathVariable Long id,
                                                      @Valid @RequestBody ReassignWarehouseRequest request) {
        return ApiResult.ok(orderFulfillmentService.reassignWarehouse(id, request.warehouseId(),
                StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "出库发货（PICKING -> SHIPPED；实扣锁定库存、写 auto_receive_at、赊销出库通知）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @PostMapping("/{id}/ship")
    public ApiResult<OrderDetailVo> ship(@PathVariable Long id, @Valid @RequestBody ShipRequest request) {
        return ApiResult.ok(orderFulfillmentService.ship(id, request, StpUtil.getLoginIdAsLong()));
    }

    @Operation(summary = "三联送货单数据（PICKING/SHIPPED 可打印，原子递增 print_count）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @GetMapping("/{id}/delivery-slip")
    public ApiResult<DeliverySlipVo> deliverySlip(@PathVariable Long id) {
        return ApiResult.ok(orderFulfillmentService.deliverySlip(id));
    }

    @Operation(summary = "自有货车签收单回传确认送达（SHIPPED -> RECEIVED）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "WAREHOUSE"}, mode = SaMode.OR)
    @PostMapping("/{id}/confirm-delivery")
    public ApiResult<OrderDetailVo> confirmDelivery(@PathVariable Long id,
                                                    @Valid @RequestBody ConfirmDeliveryRequest request) {
        return ApiResult.ok(orderFulfillmentService.confirmDelivery(id, request, StpUtil.getLoginIdAsLong()));
    }
}
