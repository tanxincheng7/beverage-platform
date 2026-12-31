package com.beverage.platform.dist.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.dist.entity.CommissionAccount;
import com.beverage.platform.dist.error.DistErrorCode;
import com.beverage.platform.dist.mapper.CommissionAccountMapper;

/**
 * 佣金汇总账户行锁操作：所有余额变更事务内 SELECT ... FOR UPDATE 锁账户行 + 条件 UPDATE 校验 affected==1；
 * available_balance 允许变负挂账抵扣未来佣金。
 */
@Service
public class CommissionAccountService {

    private final CommissionAccountMapper accountMapper;

    public CommissionAccountService(CommissionAccountMapper accountMapper) {
        this.accountMapper = accountMapper;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void creditAvailable(Long userId, BigDecimal amount) {
        BigDecimal value = requirePositive(amount);
        CommissionAccount account = lockOrCreate(userId);
        int affected = accountMapper.addAvailable(account.getId(), value, account.getVersion());
        if (affected != 1) {
            throw new BizException(CommonErrorCode.CONFLICT, "佣金账户并发变更，请重试");
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void debitAvailable(Long userId, BigDecimal amount) {
        BigDecimal value = requirePositive(amount);
        CommissionAccount account = lockOrCreate(userId);
        int affected = accountMapper.debitAvailable(account.getId(), value, account.getVersion());
        if (affected != 1) {
            throw new BizException(CommonErrorCode.CONFLICT, "佣金账户并发变更，请重试");
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CommissionAccount lockAccount(Long userId) {
        return lockOrCreate(userId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void reserveWithdraw(Long userId, BigDecimal amount) {
        BigDecimal value = requirePositive(amount);
        CommissionAccount account = lockOrCreate(userId);
        if (account.getAvailableBalance().compareTo(value) < 0) {
            throw new BizException(DistErrorCode.BALANCE_INSUFFICIENT);
        }
        int affected = accountMapper.reserveWithdraw(account.getId(), value, account.getVersion());
        if (affected != 1) {
            throw new BizException(DistErrorCode.BALANCE_INSUFFICIENT);
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void releaseWithdraw(Long userId, BigDecimal amount) {
        BigDecimal value = requirePositive(amount);
        CommissionAccount account = lockOrCreate(userId);
        if (account.getFrozenWithdrawAmount().compareTo(value) < 0) {
            throw new BizException(DistErrorCode.WITHDRAW_STATUS_INVALID, "冻结提现金额不足");
        }
        int affected = accountMapper.releaseWithdraw(account.getId(), value, account.getVersion());
        if (affected != 1) {
            throw new BizException(CommonErrorCode.CONFLICT, "佣金账户并发变更，请重试");
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void payReservedWithdraw(Long userId, BigDecimal amount) {
        BigDecimal value = requirePositive(amount);
        CommissionAccount account = lockOrCreate(userId);
        if (account.getAvailableBalance().compareTo(BigDecimal.ZERO) < 0) {
            throw new BizException(DistErrorCode.CLAWBACK_PENDING);
        }
        if (account.getFrozenWithdrawAmount().compareTo(value) < 0) {
            throw new BizException(DistErrorCode.BALANCE_INSUFFICIENT, "冻结提现金额不足");
        }
        int affected = accountMapper.payWithdraw(account.getId(), value, account.getVersion());
        if (affected != 1) {
            throw new BizException(DistErrorCode.BALANCE_INSUFFICIENT, "冻结提现金额不足");
        }
    }

    public CommissionAccount getByUserId(Long userId) {
        return userId == null ? null : accountMapper.selectByUserId(userId);
    }

    private CommissionAccount lockOrCreate(Long userId) {
        if (userId == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "userId 不能为空");
        }
        CommissionAccount account = accountMapper.selectByUserIdForUpdate(userId);
        if (account == null) {
            accountMapper.insertIgnore(IdWorker.getId(), userId);
            account = accountMapper.selectByUserIdForUpdate(userId);
        }
        if (account == null) {
            throw new BizException(CommonErrorCode.INTERNAL_ERROR, "佣金账户创建失败");
        }
        return account;
    }

    private static BigDecimal requirePositive(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "金额必须大于 0");
        }
        return amount.setScale(2, RoundingMode.HALF_UP);
    }
}
