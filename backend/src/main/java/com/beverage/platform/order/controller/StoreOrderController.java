package com.beverage.platform.order.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.annotation.RequireStoreMember;
import com.beverage.platform.common.annotation.RequireStoreOwner;
import com.beverage.platform.common.api.ApiResult;
import com.beverage.platform.common.api.PageResultVo;
import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.spi.StoreContextProvider;
import com.beverage.platform.order.dto.ConfirmCreditRequest;
import com.beverage.platform.order.dto.FreightPreviewRequest;
import com.beverage.platform.order.dto.FreightPreviewVo;
import com.beverage.platform.order.dto.OrderCreateRequest;
import com.beverage.platform.order.dto.OrderDetailVo;
import com.beverage.platform.order.dto.OrderSummaryVo;
import com.beverage.platform.order.dto.ReorderResultVo;
import com.beverage.platform.order.service.OrderCancelService;
import com.beverage.platform.order.service.OrderCreateService;
import com.beverage.platform.order.service.OrderFulfillmentService;
import com.beverage.platform.order.service.OrderQueryService;
import com.beverage.platform.order.service.OrderReorderService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@Tag(name = "Store Order 门店订单")
@RequireStoreMember
@RestController
@RequestMapping("/api/v1/store/orders")
public class StoreOrderController {

    private final OrderCreateService orderCreateService;
    private final OrderQueryService orderQueryService;
    private final OrderCancelService orderCancelService;
    private final OrderFulfillmentService orderFulfillmentService;
    private final OrderReorderService orderReorderService;
    private final StoreContextProvider storeContextProvider;

    public StoreOrderController(OrderCreateService orderCreateService,
                                OrderQueryService orderQueryService,
                                OrderCancelService orderCancelService,
                                OrderFulfillmentService orderFulfillmentService,
                                OrderReorderService orderReorderService,
                                StoreContextProvider storeContextProvider) {
        this.orderCreateService = orderCreateService;
        this.orderQueryService = orderQueryService;
        this.orderCancelService = orderCancelService;
        this.orderFulfillmentService = orderFulfillmentService;
        this.orderReorderService = orderReorderService;
        this.storeContextProvider = storeContextProvider;
    }

    @Operation(summary = "自助下单（现结；后端重算价格/赠品/运费并原子锁库；结算方式 CREDIT 仅门店 OWNER 可用）")
    @PostMapping
    public ApiResult<OrderDetailVo> createOrder(@Valid @RequestBody OrderCreateRequest request,
                                                HttpServletRequest httpRequest) {
        return ApiResult.ok(orderCreateService.createSelfOrder(request, clientIp(httpRequest)));
    }

    @Operation(summary = "运费试算预览（后端重算商品金额 + FreightFacade 按门店地址计算，STORE_PICKUP 固定 0.00）")
    @PostMapping("/preview-freight")
    public ApiResult<FreightPreviewVo> previewFreight(@Valid @RequestBody FreightPreviewRequest request) {
        return ApiResult.ok(orderCreateService.previewFreight(request));
    }

    @Operation(summary = "当前门店订单分页列表（严格按 currentStoreId 隔离防 IDOR）")
    @GetMapping("/page")
    public ApiResult<PageResultVo<OrderSummaryVo>> pageOrders(@RequestParam(required = false) String status,
                                                              @RequestParam(required = false) Integer page,
                                                              @RequestParam(required = false) Integer size) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        return ApiResult.ok(orderQueryService.pageStoreOrders(ctx.currentStoreId(), status, page, size));
    }

    @Operation(summary = "当前门店订单列表")
    @GetMapping
    public ApiResult<List<OrderSummaryVo>> listOrders(@RequestParam(required = false) String status) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        return ApiResult.ok(orderQueryService.listStoreOrders(ctx.currentStoreId(), status));
    }

    @Operation(summary = "订单详情（跨门店 IDOR 403 ORDER_403_001）")
    @GetMapping("/{id}")
    public ApiResult<OrderDetailVo> getOrder(@PathVariable Long id) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        return ApiResult.ok(orderQueryService.storeDetail(id, ctx.currentStoreId()));
    }

    @Operation(summary = "老板取消/自助秒退（仅 OWNER；对公已核销 409 ORDER_409_003；PICKING 后 409 ORDER_409_002）")
    @RequireStoreOwner
    @PostMapping("/{id}/cancel")
    public ApiResult<OrderDetailVo> cancelOrder(@PathVariable Long id) {
        return ApiResult.ok(orderCancelService.cancelByOwner(id));
    }

    @Operation(summary = "门店确认收货（SHIPPED -> RECEIVED）")
    @PostMapping("/{id}/confirm-receive")
    public ApiResult<OrderDetailVo> confirmReceive(@PathVariable Long id) {
        return ApiResult.ok(orderFulfillmentService.confirmReceive(id));
    }

    @Operation(summary = "老板确认赊销代下单（仅 OWNER；二次校验授信 NORMAL 且足额后直达 PAID_WAIT_PICK）")
    @RequireStoreOwner
    @PostMapping("/{id}/confirm-credit")
    public ApiResult<OrderDetailVo> confirmCredit(@PathVariable Long id,
                                                  @Valid @RequestBody ConfirmCreditRequest request,
                                                  HttpServletRequest httpRequest) {
        return ApiResult.ok(orderFulfillmentService.confirmCredit(id, request.shareToken(), clientIp(httpRequest)));
    }

    @Operation(summary = "一键再来一单（按当前价格/上架/区域/买赠重算并回填购物车）")
    @PostMapping("/{id}/reorder")
    public ApiResult<ReorderResultVo> reorder(@PathVariable Long id) {
        return ApiResult.ok(orderReorderService.reorder(id));
    }

    private String clientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
