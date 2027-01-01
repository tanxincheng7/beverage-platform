package com.beverage.platform.credit.service;

import java.math.BigDecimal;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.beverage.platform.common.enums.CreditRepaymentStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.spi.CreditRepaymentNotify;
import com.beverage.platform.common.spi.CreditRepaymentProcessResult;
import com.beverage.platform.common.spi.CreditRepaymentSpi;
import com.beverage.platform.credit.entity.CreditRepayment;
import com.beverage.platform.credit.error.CreditErrorCode;
import com.beverage.platform.credit.support.CreditAmounts;

/**
 * CreditRepaymentSpi 实现：payment 在 biz_type=CREDIT_REPAY 支付成功入账事务内路由调用，
 * 委托 CreditRepaymentTxService 在同一事务内完成核销（返回 APPLIED / ALREADY_SETTLED）。
 */
@Service
public class CreditRepaymentSpiImpl implements CreditRepaymentSpi {

    private final CreditRepaymentTxService txService;

    public CreditRepaymentSpiImpl(CreditRepaymentTxService txService) {
        this.txService = txService;
    }

    @Override
    public CreditRepaymentProcessResult onRepaymentSuccess(CreditRepaymentNotify notify) {
        return txService.onPaymentSuccess(notify);
    }

    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRED,
            isolation = Isolation.READ_COMMITTED)
    public void lockPendingRepaymentForPayment(Long repaymentId, String repaymentNo, Long storeId,
                                               BigDecimal amount, String channel) {
        if (repaymentId == null || repaymentNo == null || storeId == null || amount == null || channel == null) {
            throw new BizException(CreditErrorCode.ALLOCATION_INVALID, "还款支付参数不完整");
        }
        CreditRepayment repayment = txService.lockRepayment(repaymentId);
        if (!repaymentNo.equals(repayment.getRepaymentNo())
                || !storeId.equals(repayment.getStoreId())
                || !channel.equals(repayment.getChannel())
                || !CreditAmounts.sameAmount(repayment.getAmount(), amount)) {
            throw new BizException(CreditErrorCode.ALLOCATION_INVALID, "还款支付参数与还款单不一致");
        }
        if (!CreditRepaymentStatus.PENDING.name().equals(repayment.getStatus())) {
            throw new BizException(CreditErrorCode.BILL_STATUS_INVALID, "还款单已核销或状态不允许发起支付");
        }
    }
}
