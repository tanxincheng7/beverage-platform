package com.beverage.platform.credit.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.PrepayLedgerBizType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.credit.entity.PrepayAccount;
import com.beverage.platform.credit.entity.PrepayLedger;
import com.beverage.platform.credit.facade.PrepayAccountSnapshot;
import com.beverage.platform.credit.facade.PrepayDepositCommand;
import com.beverage.platform.credit.facade.PrepayLedgerSnapshot;
import com.beverage.platform.credit.mapper.PrepayAccountMapper;
import com.beverage.platform.credit.mapper.PrepayLedgerMapper;
import com.beverage.platform.credit.support.CreditAmounts;

/**
 * 预存款账户与只增账本：入账在事务内锁账户行（缺失时 INSERT IGNORE 后 FOR UPDATE），
 * 幂等键唯一；biz_prepay_ledger 只增不删。
 */
@Service
public class PrepayService {

    private static final Set<PrepayLedgerBizType> INBOUND_TYPES = Set.of(
            PrepayLedgerBizType.RECHARGE, PrepayLedgerBizType.OFFLINE_VERIFY_REFUND, PrepayLedgerBizType.ADJUST);

    private final PrepayAccountMapper prepayAccountMapper;
    private final PrepayLedgerMapper prepayLedgerMapper;

    public PrepayService(PrepayAccountMapper prepayAccountMapper, PrepayLedgerMapper prepayLedgerMapper) {
        this.prepayAccountMapper = prepayAccountMapper;
        this.prepayLedgerMapper = prepayLedgerMapper;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PrepayAccountSnapshot deposit(PrepayDepositCommand command) {
        if (command == null || command.storeId() == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "预存款入账参数不完整");
        }
        BigDecimal amount = CreditAmounts.requirePositive(command.amount(), "预存款入账金额必须大于 0");
        if (command.bizType() == null || !INBOUND_TYPES.contains(command.bizType())) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "预存款入账类型不支持");
        }
        String key = command.idempotentKey();
        if (key == null || key.isBlank() || key.length() > 128) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "预存款入账幂等键不合法");
        }
        PrepayLedger existing = prepayLedgerMapper.selectByIdempotentKey(key);
        if (existing != null) {
            if (!command.storeId().equals(existing.getStoreId())) {
                throw new BizException(CommonErrorCode.CONFLICT, "预存款幂等键已被其他门店使用");
            }
            return getAccount(command.storeId());
        }
        PrepayAccount account = prepayAccountMapper.selectByStoreIdForUpdate(command.storeId());
        if (account == null) {
            prepayAccountMapper.insertIgnore(IdWorker.getId(), command.storeId(), command.operatorId());
            account = prepayAccountMapper.selectByStoreIdForUpdate(command.storeId());
        }
        if (account == null) {
            throw new BizException(CommonErrorCode.INTERNAL_ERROR, "预存款账户创建失败");
        }
        existing = prepayLedgerMapper.selectByIdempotentKey(key);
        if (existing != null) {
            if (!command.storeId().equals(existing.getStoreId())) {
                throw new BizException(CommonErrorCode.CONFLICT, "预存款幂等键已被其他门店使用");
            }
            return toSnapshot(account);
        }
        int affected = prepayAccountMapper.creditDeposit(account.getId(), amount, command.operatorId());
        if (affected != 1) {
            throw new BizException(CommonErrorCode.CONFLICT, "预存款账户并发变更，请重试");
        }
        BigDecimal newBalance = CreditAmounts.scale(account.getBalance()).add(amount);
        BigDecimal newTotalIn = CreditAmounts.scale(account.getTotalIn()).add(amount);
        PrepayLedger ledger = new PrepayLedger();
        ledger.setId(IdWorker.getId());
        ledger.setAccountId(account.getId());
        ledger.setStoreId(command.storeId());
        ledger.setBizType(command.bizType().name());
        ledger.setChangeAmount(amount);
        ledger.setBalanceAfter(newBalance);
        ledger.setBizId(command.bizId());
        ledger.setBizNo(command.bizNo());
        ledger.setOperatorId(command.operatorId());
        ledger.setRemark(command.remark());
        ledger.setIdempotentKey(key);
        try {
            prepayLedgerMapper.insert(ledger);
        } catch (DuplicateKeyException e) {
            throw new BizException(CommonErrorCode.CONFLICT, "预存款入账幂等键冲突");
        }
        return new PrepayAccountSnapshot(account.getId(), command.storeId(), newBalance, newTotalIn,
                CreditAmounts.scale(account.getTotalOut()), (account.getVersion() == null ? 0 : account.getVersion()) + 1);
    }

    public PrepayAccountSnapshot getAccount(Long storeId) {
        if (storeId == null) {
            return emptySnapshot(null);
        }
        PrepayAccount account = prepayAccountMapper.selectByStoreId(storeId);
        return account == null ? emptySnapshot(storeId) : toSnapshot(account);
    }

    public List<PrepayLedgerSnapshot> listLedgers(Long storeId) {
        List<PrepayLedger> ledgers = prepayLedgerMapper.selectList(new LambdaQueryWrapper<PrepayLedger>()
                .eq(PrepayLedger::getStoreId, storeId)
                .orderByDesc(PrepayLedger::getId)
                .last("LIMIT 200"));
        return ledgers.stream().map(l -> new PrepayLedgerSnapshot(l.getId(), l.getAccountId(), l.getStoreId(),
                l.getBizType(), CreditAmounts.scale(l.getChangeAmount()), CreditAmounts.scale(l.getBalanceAfter()),
                l.getBizId(), l.getBizNo(), l.getOperatorId(), l.getRemark(), l.getIdempotentKey(),
                l.getCreateTime())).toList();
    }

    public List<PrepayLedger> listLedgerEntities(Long storeId) {
        return prepayLedgerMapper.selectList(new LambdaQueryWrapper<PrepayLedger>()
                .eq(PrepayLedger::getStoreId, storeId)
                .orderByDesc(PrepayLedger::getId)
                .last("LIMIT 200"));
    }

    private PrepayAccountSnapshot toSnapshot(PrepayAccount a) {
        return new PrepayAccountSnapshot(a.getId(), a.getStoreId(), CreditAmounts.scale(a.getBalance()),
                CreditAmounts.scale(a.getTotalIn()), CreditAmounts.scale(a.getTotalOut()), a.getVersion());
    }

    private PrepayAccountSnapshot emptySnapshot(Long storeId) {
        return new PrepayAccountSnapshot(null, storeId, CreditAmounts.zero(), CreditAmounts.zero(),
                CreditAmounts.zero(), 0);
    }
}
