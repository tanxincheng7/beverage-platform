package com.beverage.platform.credit.service;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.CreditRepaymentStatus;
import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.credit.entity.CreditAccount;
import com.beverage.platform.credit.entity.CreditRepayment;
import com.beverage.platform.credit.error.CreditErrorCode;
import com.beverage.platform.credit.mapper.CreditAccountMapper;
import com.beverage.platform.credit.mapper.CreditRepaymentMapper;
import com.beverage.platform.credit.support.CreditAmounts;

/**
 * 还款单创建/幂等准备短事务：requestNo 幂等键 repay:{requestNo}（唯一索引兜底），
 * 跨门店同请求号返回冲突不泄露他店数据。
 */
@Service
public class CreditRepaymentPrepareService {

    private final CreditRepaymentMapper creditRepaymentMapper;
    private final CreditAccountMapper creditAccountMapper;

    public CreditRepaymentPrepareService(CreditRepaymentMapper creditRepaymentMapper,
                                         CreditAccountMapper creditAccountMapper) {
        this.creditRepaymentMapper = creditRepaymentMapper;
        this.creditAccountMapper = creditAccountMapper;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreditRepayment prepareOnline(Long storeId, java.math.BigDecimal amount, String channel, String requestNo) {
        CreditAccount account = creditAccountMapper.selectByStoreId(storeId);
        if (account == null) {
            throw new BizException(CreditErrorCode.ACCOUNT_NOT_FOUND);
        }
        String key = "repay:" + requestNo;
        CreditRepayment existing = creditRepaymentMapper.selectByIdempotentKey(key);
        if (existing != null) {
            return validateExisting(existing, storeId, amount, channel);
        }
        CreditRepayment repayment = newRepayment(account, storeId, amount, channel, requestNo, key);
        try {
            creditRepaymentMapper.insert(repayment);
            return repayment;
        } catch (DuplicateKeyException e) {
            CreditRepayment raced = creditRepaymentMapper.selectByIdempotentKey(key);
            if (raced == null) {
                raced = creditRepaymentMapper.selectByRequestNo(requestNo);
            }
            if (raced == null) {
                throw new BizException(CreditErrorCode.CONCURRENT_CONFLICT);
            }
            return validateExisting(raced, storeId, amount, channel);
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreditRepayment prepareOffline(Long storeId, java.math.BigDecimal amount, String requestNo,
                                          String receiptUrlsJson, String remark) {
        CreditAccount account = creditAccountMapper.selectByStoreId(storeId);
        if (account == null) {
            throw new BizException(CreditErrorCode.ACCOUNT_NOT_FOUND);
        }
        String channel = PaymentChannel.OFFLINE_TRANSFER.name();
        String key = "repay:" + requestNo;
        CreditRepayment existing = creditRepaymentMapper.selectByIdempotentKey(key);
        if (existing != null) {
            return validateExisting(existing, storeId, amount, channel);
        }
        CreditRepayment repayment = newRepayment(account, storeId, amount, channel, requestNo, key);
        repayment.setReceiptUrls(receiptUrlsJson);
        repayment.setRemark(remark);
        try {
            creditRepaymentMapper.insert(repayment);
            return repayment;
        } catch (DuplicateKeyException e) {
            CreditRepayment raced = creditRepaymentMapper.selectByIdempotentKey(key);
            if (raced == null) {
                raced = creditRepaymentMapper.selectByRequestNo(requestNo);
            }
            if (raced == null) {
                throw new BizException(CreditErrorCode.CONCURRENT_CONFLICT);
            }
            return validateExisting(raced, storeId, amount, channel);
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void linkPayment(Long repaymentId, Long paymentId, String channel) {
        if (repaymentId == null || paymentId == null) {
            return;
        }
        creditRepaymentMapper.linkPaymentWithChannel(repaymentId, paymentId, channel);
    }

    private CreditRepayment validateExisting(CreditRepayment existing, Long storeId, java.math.BigDecimal amount,
                                             String channel) {
        if (!storeId.equals(existing.getStoreId())) {
            throw new BizException(CommonErrorCode.CONFLICT, "还款请求号冲突");
        }
        if (!channel.equals(existing.getChannel())
                || !CreditAmounts.sameAmount(existing.getAmount(), amount)) {
            throw new BizException(CreditErrorCode.BILL_STATUS_INVALID, "还款请求号已用于其他金额或渠道");
        }
        return existing;
    }

    private CreditRepayment newRepayment(CreditAccount account, Long storeId, java.math.BigDecimal amount,
                                         String channel, String requestNo, String key) {
        long id = IdWorker.getId();
        CreditRepayment repayment = new CreditRepayment();
        repayment.setId(id);
        repayment.setRepaymentNo("REP" + id);
        repayment.setAccountId(account.getId());
        repayment.setStoreId(storeId);
        repayment.setAmount(CreditAmounts.scale(amount));
        repayment.setChannel(channel);
        repayment.setStatus(CreditRepaymentStatus.PENDING.name());
        repayment.setAllocatedAmount(CreditAmounts.zero());
        repayment.setSurplusAmount(CreditAmounts.zero());
        repayment.setRequestNo(requestNo);
        repayment.setIdempotentKey(key);
        return repayment;
    }
}
