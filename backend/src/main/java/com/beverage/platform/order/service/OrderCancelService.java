package com.beverage.platform.order.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.enums.StoreMemberRole;
import com.beverage.platform.common.exception.AuthErrorCode;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.spi.OrderRefundRequest;
import com.beverage.platform.common.spi.OrderRefundTriggerSpi;
import com.beverage.platform.common.spi.StoreContextProvider;
import com.beverage.platform.order.dto.OrderDetailVo;
import com.beverage.platform.order.entity.Order;
import com.beverage.platform.order.error.OrderErrorCode;

/**
 * 老板取消 / 自助秒退编排（非事务外层）：事务提交后再调用 OrderRefundTriggerSpi（禁止事务内 HTTP）。
 */
@Service
public class OrderCancelService {

    private static final Logger log = LoggerFactory.getLogger(OrderCancelService.class);

    private final StoreContextProvider storeContextProvider;
    private final OrderQueryService orderQueryService;
    private final OrderCancelTxProcessor txProcessor;
    private final ObjectProvider<OrderRefundTriggerSpi> refundSpiProvider;

    public OrderCancelService(StoreContextProvider storeContextProvider,
                              OrderQueryService orderQueryService,
                              OrderCancelTxProcessor txProcessor,
                              ObjectProvider<OrderRefundTriggerSpi> refundSpiProvider) {
        this.storeContextProvider = storeContextProvider;
        this.orderQueryService = orderQueryService;
        this.txProcessor = txProcessor;
        this.refundSpiProvider = refundSpiProvider;
    }

    public OrderDetailVo cancelByOwner(Long orderId) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        if (!StoreMemberRole.OWNER.name().equals(ctx.memberRole())) {
            throw new BizException(AuthErrorCode.OWNER_ONLY);
        }
        Order order = orderQueryService.requireOrder(orderId);
        if (!order.getStoreId().equals(ctx.currentStoreId())) {
            throw new BizException(OrderErrorCode.ACCESS_DENIED);
        }
        OrderCancelOutcome outcome = txProcessor.cancelByOwner(orderId, ctx.currentStoreId(), ctx.userId());
        if (outcome.refunding() && outcome.refundRequest() != null) {
            OrderRefundRequest request = outcome.refundRequest();
            OrderRefundTriggerSpi refundSpi = refundSpiProvider.getIfAvailable();
            if (refundSpi != null) {
                try {
                    refundSpi.triggerRefund(request);
                } catch (RuntimeException e) {
                    // 原路退款触发失败：订单保持 REFUNDING 待退款重试（禁止回滚为 PAID_WAIT_PICK/PICKING）
                    log.error("triggerRefund failed orderNo={} bizNo={} error={}", request.orderNo(),
                            request.refundBizNo(), e.getMessage());
                }
            }
        }
        return orderQueryService.detailById(orderId);
    }
}
