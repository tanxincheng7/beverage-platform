package com.beverage.platform.order.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.OrderRefundRequest;
import com.beverage.platform.common.spi.OrderRefundTriggerSpi;
import com.beverage.platform.common.spi.StoreContextProvider;
import com.beverage.platform.order.dto.ApproveReturnRequest;
import com.beverage.platform.order.dto.CreateReturnRequest;
import com.beverage.platform.order.dto.GiftDebtSettleRequest;
import com.beverage.platform.order.dto.GiftDebtVo;
import com.beverage.platform.order.dto.OfflineSettleRequest;
import com.beverage.platform.order.dto.ReceiveReturnRequest;
import com.beverage.platform.order.dto.RejectReturnRequest;
import com.beverage.platform.order.dto.ReturnOrderVo;
import com.beverage.platform.order.entity.ReturnOrder;

/**
 * 售后编排（非事务外层）：所有 DB 变更经 ReturnTxService 短事务提交；
 * 线上原路退款严格在事务提交后通过 OrderRefundTriggerSpi 调用（禁止事务内 HTTP）。
 */
@Service
public class ReturnService {

    private static final Logger log = LoggerFactory.getLogger(ReturnService.class);

    private final StoreContextProvider storeContextProvider;
    private final ReturnTxService returnTxService;
    private final ReturnQueryService returnQueryService;
    private final GiftDebtService giftDebtService;
    private final ObjectProvider<OrderRefundTriggerSpi> refundSpiProvider;

    public ReturnService(StoreContextProvider storeContextProvider, ReturnTxService returnTxService,
                         ReturnQueryService returnQueryService, GiftDebtService giftDebtService,
                         ObjectProvider<OrderRefundTriggerSpi> refundSpiProvider) {
        this.storeContextProvider = storeContextProvider;
        this.returnTxService = returnTxService;
        this.returnQueryService = returnQueryService;
        this.giftDebtService = giftDebtService;
        this.refundSpiProvider = refundSpiProvider;
    }

    public ReturnOrderVo submit(CreateReturnRequest request) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        ReturnOrder ro = returnTxService.submit(ctx.currentStoreId(), ctx.userId(), request);
        return returnQueryService.detail(ro.getId());
    }

    public List<ReturnOrderVo> listStore(String status) {
        return returnQueryService.listStore(status);
    }

    public ReturnOrderVo storeDetail(Long id) {
        return returnQueryService.storeDetail(id);
    }

    public ReturnOrderVo withdraw(Long id) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        returnTxService.withdraw(ctx.currentStoreId(), ctx.userId(), id);
        return returnQueryService.detail(id);
    }

    public List<ReturnOrderVo> listAdmin(String status, Long orderId, Long storeId) {
        return returnQueryService.listAdmin(status, orderId, storeId);
    }

    public ReturnOrderVo adminDetail(Long id) {
        return returnQueryService.detail(id);
    }

    public ReturnOrderVo approve(Long id, ApproveReturnRequest request, Long operatorId) {
        ReturnTxService.ReturnTxOutcome outcome = returnTxService.approve(id, operatorId,
                request == null ? null : request.remark());
        triggerOnlineIfNeeded(outcome);
        return returnQueryService.detail(id);
    }

    public ReturnOrderVo reject(Long id, RejectReturnRequest request, Long operatorId) {
        returnTxService.reject(id, request == null ? null : request.reason(), operatorId);
        return returnQueryService.detail(id);
    }

    public ReturnOrderVo receive(Long id, ReceiveReturnRequest request, Long operatorId) {
        ReturnTxService.ReturnTxOutcome outcome = returnTxService.confirmGoodsReceived(id, request, operatorId);
        triggerOnlineIfNeeded(outcome);
        return returnQueryService.detail(id);
    }

    /** 后台受控重试线上售后退款（仅 SUPER_ADMIN/FINANCE）：旧 FAILED 记录保留，由 payment 查单确认未退成功后派生新尝试 */
    public ReturnOrderVo retryRefund(Long id) {
        ReturnTxService.OnlineRefundTrigger trigger = returnTxService.prepareRetryOnlineRefund(id);
        if (trigger != null) {
            triggerOnlineOrThrow(trigger);
        }
        return returnQueryService.detail(id);
    }

    public ReturnOrderVo offlineSettle(Long id, OfflineSettleRequest request, Long operatorId) {
        returnTxService.offlineSettle(id, request, operatorId);
        return returnQueryService.detail(id);
    }

    public List<GiftDebtVo> listGiftDebts(String status, Long orderId, Long storeId) {
        return returnQueryService.listGiftDebts(status, orderId, storeId);
    }

    public GiftDebtVo settleGiftDebt(Long id, GiftDebtSettleRequest request, Long operatorId) {
        return giftDebtService.settle(id, request, operatorId);
    }

    private void triggerOnlineIfNeeded(ReturnTxService.ReturnTxOutcome outcome) {
        if (outcome == null || outcome.onlineRefundTrigger() == null) {
            return;
        }
        try {
            triggerOnlineOrThrow(outcome.onlineRefundTrigger());
        } catch (RuntimeException e) {
            // 触发失败：退货单保持就绪待退款（payment PENDING 退款单由补偿任务重试），绝不回滚业务已确认结果
            log.error("after-sale refund trigger failed returnId={} error={}", outcome.onlineRefundTrigger().returnId(),
                    e.getMessage(), e);
        }
    }

    private void triggerOnlineOrThrow(ReturnTxService.OnlineRefundTrigger t) {
        OrderRefundTriggerSpi spi = refundSpiProvider.getIfAvailable();
        if (spi == null) {
            log.error("OrderRefundTriggerSpi unavailable, after-sale refund pending returnId={}", t.returnId());
            throw new BizException(CommonErrorCode.UNSUPPORTED_OPERATION, "退款通道未实现");
        }
        Long paymentId = spi.resolvePaidPaymentId(t.orderId(), t.payChannel());
        if (paymentId == null) {
            log.error("after-sale refund payment resolve returned null returnId={}", t.returnId());
            throw new BizException(CommonErrorCode.CONFLICT, "未找到可退款的原支付单");
        }
        spi.triggerRefund(new OrderRefundRequest(t.orderId(), t.orderNo(), t.returnNo() + ":R", t.amount(),
                t.payChannel(), t.reason(), paymentId, t.returnId(), t.bizType(),
                "refund:" + t.returnId() + ":ORIGINAL"));
    }
}
