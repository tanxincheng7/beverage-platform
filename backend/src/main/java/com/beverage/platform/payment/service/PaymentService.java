package com.beverage.platform.payment.service;

import java.util.Map;

import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;

import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.enums.PaymentStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.spi.StoreContextProvider;
import com.beverage.platform.payment.dto.PaymentCreateRequest;
import com.beverage.platform.payment.dto.PaymentCreateVo;
import com.beverage.platform.payment.entity.PaymentRecord;
import com.beverage.platform.payment.error.PaymentErrorCode;
import com.beverage.platform.payment.gateway.PayCreateCommand;
import com.beverage.platform.payment.gateway.PayCreateResult;
import com.beverage.platform.payment.gateway.PayGateway;
import com.beverage.platform.payment.gateway.PaymentGatewayRouter;
import com.beverage.platform.payment.support.PaymentAmounts;

/**
 * 发起线上支付编排（非事务外层）：短事务内锁订单行校验并在全局仅一条 PAYING 支付单前提下落/复用支付单 →
 * 事务外调用渠道网关 → 短事务回写 prepay_id / 置 FAILED。严禁在事务内发起远程 HTTP。
 */
@Service
public class PaymentService {

    private final StoreContextProvider storeContextProvider;
    private final PaymentRecordTxService paymentRecordTxService;
    private final PaymentGatewayRouter gatewayRouter;

    public PaymentService(StoreContextProvider storeContextProvider, PaymentRecordTxService paymentRecordTxService,
                          PaymentGatewayRouter gatewayRouter) {
        this.storeContextProvider = storeContextProvider;
        this.paymentRecordTxService = paymentRecordTxService;
        this.gatewayRouter = gatewayRouter;
    }

    public PaymentCreateVo createPayment(PaymentCreateRequest request) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        PaymentChannel channel = parseOnlineChannel(request.channel());
        // 金额只取后端订单快照应付总额（锁定读取），请求体不接收金额字段
        PaymentRecordTxService.PaymentAttempt attempt = prepareOnlinePaymentWithRetry(
                request.orderId(), ctx.currentStoreId(), channel);
        PaymentRecord record = attempt.record();
        String openid = request.openid() == null || request.openid().isBlank()
                ? "o_sim_openid" : request.openid().trim();
        PayCreateCommand command = new PayCreateCommand(channel, record.getOutTradeNo(),
                PaymentAmounts.scale(record.getAmount()), "订单支付-" + record.getOrderNo(), openid);
        PayGateway gateway = gatewayRouter.gatewayFor(channel);
        PayCreateResult result;
        try {
            result = gateway.createPay(command);
        } catch (RuntimeException e) {
            // CAS 内置保护 WHERE status='PAYING' AND prepay_id IS NULL：并发已回写 prepay_id 的支付单保持 PAYING
            paymentRecordTxService.markPayFailed(record.getId());
            throw e;
        }
        boolean stored = paymentRecordTxService.updatePrepayId(record.getId(), result.prepayId());
        if (!stored) {
            // CAS 未命中（并发已终态或已有不同 prepay_id）：不得把失效的 prepay 返回客户端
            PaymentRecord latest = paymentRecordTxService.findPayment(record.getId());
            if (latest == null || !PaymentStatus.PAYING.name().equals(latest.getStatus())) {
                throw new BizException(PaymentErrorCode.STATUS_INVALID, "支付单状态已变更，请刷新后重试");
            }
            if (!java.util.Objects.equals(latest.getPrepayId(), result.prepayId())) {
                throw new BizException(PaymentErrorCode.STATUS_INVALID, "支付预下单信息已更新，请重新发起支付");
            }
        }
        return new PaymentCreateVo(record.getId(), record.getPaymentNo(), record.getOrderId(), record.getOrderNo(),
                channel.name(), PaymentAmounts.scale(record.getAmount()), PaymentStatus.PAYING.name(),
                result.prepayId(), result.payParams() == null ? Map.of() : result.payParams());
    }

    /** 并发插入支付单撞唯一键/瞬时死锁时，在新事务中短重试（幂等回落到复用既有 PAYING 单） */
    private PaymentRecordTxService.PaymentAttempt prepareOnlinePaymentWithRetry(Long orderId, Long currentStoreId,
                                                                                PaymentChannel channel) {
        TransientDataAccessException last = null;
        for (int attempt = 1; attempt <= 5; attempt++) {
            try {
                return paymentRecordTxService.prepareOnlinePayment(orderId, currentStoreId, channel);
            } catch (TransientDataAccessException e) {
                last = e;
                try {
                    Thread.sleep(20L * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw last;
                }
            }
        }
        throw last;
    }

    /** 仅允许真实线上资金渠道；显式拒绝 OFFLINE_TRANSFER（走回单接口）与 CREDIT（严禁写入支付表） */
    public static PaymentChannel parseOnlineChannel(String raw) {
        PaymentChannel channel;
        try {
            channel = PaymentChannel.valueOf(raw == null ? "" : raw.trim());
        } catch (RuntimeException e) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "不支持的支付渠道");
        }
        if (channel == PaymentChannel.OFFLINE_TRANSFER) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "线下对公转账请使用回单上传接口");
        }
        return channel;
    }
}
