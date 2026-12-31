package com.beverage.platform.payment.service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Objects;

import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;

import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.enums.PaymentStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.payment.entity.PaymentRecord;
import com.beverage.platform.payment.error.PaymentErrorCode;
import com.beverage.platform.payment.facade.CreditRepayPaymentCommand;
import com.beverage.platform.payment.facade.CreditRepayPaymentFacade;
import com.beverage.platform.payment.facade.CreditRepayPaymentResult;
import com.beverage.platform.payment.gateway.PayCreateCommand;
import com.beverage.platform.payment.gateway.PayCreateResult;
import com.beverage.platform.payment.gateway.PayGateway;
import com.beverage.platform.payment.gateway.PaymentGatewayRouter;
import com.beverage.platform.payment.support.PaymentAmounts;

/**
 * 赊销还款线上支付编排（非事务外层）：短事务落/复用 CREDIT_REPAY PAYING 支付单 →
 * 事务外调用渠道网关 → 短事务 CAS 回写 prepay_id / markPayFailed。严禁在事务内发起远程 HTTP。
 */
@Service
public class CreditRepayPaymentService implements CreditRepayPaymentFacade {

    private final PaymentRecordTxService paymentRecordTxService;
    private final PaymentGatewayRouter gatewayRouter;

    public CreditRepayPaymentService(PaymentRecordTxService paymentRecordTxService,
                                     PaymentGatewayRouter gatewayRouter) {
        this.paymentRecordTxService = paymentRecordTxService;
        this.gatewayRouter = gatewayRouter;
    }

    @Override
    public CreditRepayPaymentResult createPayment(CreditRepayPaymentCommand command) {
        if (command == null) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "还款支付参数缺失");
        }
        PaymentChannel channel = PaymentService.parseOnlineChannel(command.channel());
        BigDecimal amount = PaymentAmounts.scale(command.amount());
        PaymentAmounts.toCents(amount);
        PaymentRecordTxService.PaymentAttempt attempt = prepareWithRetry(command, channel, amount);
        PaymentRecord record = attempt.record();
        String openid = command.openid() == null || command.openid().isBlank()
                ? "o_sim_openid" : command.openid().trim();
        PayCreateCommand payCommand = new PayCreateCommand(channel, record.getOutTradeNo(),
                PaymentAmounts.scale(record.getAmount()), "赊销还款-" + record.getOrderNo(), openid);
        PayGateway gateway = gatewayRouter.gatewayFor(channel);
        PayCreateResult result;
        try {
            result = gateway.createPay(payCommand);
        } catch (RuntimeException e) {
            paymentRecordTxService.markPayFailed(record.getId());
            throw e;
        }
        boolean stored = paymentRecordTxService.updatePrepayId(record.getId(), result.prepayId());
        if (!stored) {
            PaymentRecord latest = paymentRecordTxService.findPayment(record.getId());
            if (latest == null || !PaymentStatus.PAYING.name().equals(latest.getStatus())) {
                throw new BizException(PaymentErrorCode.STATUS_INVALID, "支付单状态已变更，请刷新后重试");
            }
            if (!Objects.equals(latest.getPrepayId(), result.prepayId())) {
                throw new BizException(PaymentErrorCode.STATUS_INVALID, "支付预下单信息已更新，请重新发起支付");
            }
        }
        return new CreditRepayPaymentResult(record.getId(), record.getPaymentNo(), channel.name(),
                PaymentAmounts.scale(record.getAmount()), record.getStatus(), result.prepayId(),
                result.payParams() == null ? Map.of() : result.payParams());
    }

    private PaymentRecordTxService.PaymentAttempt prepareWithRetry(CreditRepayPaymentCommand command,
                                                                   PaymentChannel channel, BigDecimal amount) {
        TransientDataAccessException last = null;
        for (int attempt = 1; attempt <= 5; attempt++) {
            try {
                return paymentRecordTxService.prepareCreditRepayPayment(command.repaymentId(), command.repaymentNo(),
                        command.storeId(), amount, channel);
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
}
