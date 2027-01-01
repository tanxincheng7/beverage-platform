package com.beverage.platform.credit.service;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.CreditAccountStatus;
import com.beverage.platform.common.enums.CreditLedgerBizType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.StoreProfileProvider;
import com.beverage.platform.credit.assembler.CreditAssembler;
import com.beverage.platform.credit.dto.CreditAccountVo;
import com.beverage.platform.credit.entity.CreditAccount;
import com.beverage.platform.credit.entity.CreditLedger;
import com.beverage.platform.credit.error.CreditErrorCode;
import com.beverage.platform.credit.mapper.CreditAccountMapper;
import com.beverage.platform.credit.mapper.CreditLedgerMapper;
import com.beverage.platform.credit.support.CreditAmounts;

/**
 * 后台授信账户管理：开户、调额（写只增账本）、人工冻结/解冻。
 * 状态投影：overdue_locked=1 -> OVERDUE_LOCKED；否则 manual_frozen=1 -> FROZEN；否则 NORMAL。
 */
@Service
public class CreditAccountAdminService {

    private final CreditAccountMapper creditAccountMapper;
    private final CreditLedgerMapper creditLedgerMapper;
    private final StoreProfileProvider storeProfileProvider;

    public CreditAccountAdminService(CreditAccountMapper creditAccountMapper,
                                     CreditLedgerMapper creditLedgerMapper,
                                     StoreProfileProvider storeProfileProvider) {
        this.creditAccountMapper = creditAccountMapper;
        this.creditLedgerMapper = creditLedgerMapper;
        this.storeProfileProvider = storeProfileProvider;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreditAccountVo openAccount(Long storeId, BigDecimal totalCredit, String remark, Long operatorId) {
        if (storeId == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "门店ID不能为空");
        }
        BigDecimal total = CreditAmounts.requireNonNegative(totalCredit, "授信总额度不能为负数");
        if (storeProfileProvider.getStoreProfile(storeId) == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "门店不存在");
        }
        CreditAccount existing = creditAccountMapper.selectByStoreId(storeId);
        if (existing != null) {
            return CreditAssembler.toVo(existing);
        }
        long id = IdWorker.getId();
        CreditAccount account = new CreditAccount();
        account.setId(id);
        account.setAccountNo("CA" + id);
        account.setStoreId(storeId);
        account.setTotalCredit(total);
        account.setUsedAmount(CreditAmounts.zero());
        account.setFrozenAmount(CreditAmounts.zero());
        account.setAvailableAmount(total);
        account.setStatus(CreditAccountStatus.NORMAL.name());
        account.setManualFrozen(0);
        account.setOverdueLocked(0);
        account.setVersion(0);
        account.setCreateBy(operatorId);
        account.setUpdateBy(operatorId);
        account.setDeleted(0);
        try {
            creditAccountMapper.insert(account);
        } catch (DuplicateKeyException e) {
            CreditAccount raced = creditAccountMapper.selectByStoreId(storeId);
            if (raced != null) {
                return CreditAssembler.toVo(raced);
            }
            throw new BizException(CommonErrorCode.CONFLICT, "授信账户已存在");
        }
        CreditLedger ledger = new CreditLedger();
        ledger.setId(IdWorker.getId());
        ledger.setAccountId(id);
        ledger.setStoreId(storeId);
        ledger.setBizType(CreditLedgerBizType.CREDIT_ADJUST.name());
        ledger.setChangeAmount(total);
        ledger.setUsedAmountAfter(CreditAmounts.zero());
        ledger.setFrozenAmountAfter(CreditAmounts.zero());
        ledger.setAvailableAmountAfter(total);
        ledger.setBizNo(account.getAccountNo());
        ledger.setBizId(id);
        ledger.setOperatorId(operatorId);
        ledger.setRemark(trimToNull(remark) == null ? "开立授信账户初始额度" : trimToNull(remark));
        ledger.setIdempotentKey("credit:adjust:open:" + id);
        creditLedgerMapper.insert(ledger);
        return CreditAssembler.toVo(creditAccountMapper.selectById(id));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreditAccountVo adjustLimit(Long storeId, BigDecimal totalCredit, String requestNo, String remark,
                                       Long operatorId) {
        if (requestNo == null || requestNo.isBlank()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "调额请求号不能为空");
        }
        String normalizedRequestNo = requestNo.trim();
        if (!normalizedRequestNo.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "调额请求号仅允许字母、数字、下划线、连字符");
        }
        CreditAccount account = requireAccountForUpdate(storeId);
        String key = "credit:adjust:" + normalizedRequestNo;
        CreditLedger existingLedger = creditLedgerMapper.selectByIdempotentKey(key);
        if (existingLedger != null) {
            if (!account.getId().equals(existingLedger.getAccountId())) {
                throw new BizException(CommonErrorCode.CONFLICT, "调额请求号已被其他账户使用");
            }
            return CreditAssembler.toVo(account);
        }
        BigDecimal newTotal = CreditAmounts.requireNonNegative(totalCredit, "授信总额度不能为负数");
        BigDecimal used = CreditAmounts.scale(account.getUsedAmount());
        BigDecimal frozen = CreditAmounts.scale(account.getFrozenAmount());
        BigDecimal newAvailable = CreditAmounts.scale(newTotal.subtract(used).subtract(frozen));
        if (newAvailable.compareTo(BigDecimal.ZERO) < 0) {
            throw new BizException(CreditErrorCode.INSUFFICIENT_CREDIT, "调整后总额度不得低于已用与冻结之和");
        }
        int affected = creditAccountMapper.casAdjustLimit(account.getId(), newTotal, newAvailable, operatorId,
                account.getVersion());
        if (affected != 1) {
            throw new BizException(CreditErrorCode.CONCURRENT_CONFLICT);
        }
        CreditLedger ledger = new CreditLedger();
        ledger.setId(IdWorker.getId());
        ledger.setAccountId(account.getId());
        ledger.setStoreId(storeId);
        ledger.setBizType(CreditLedgerBizType.CREDIT_ADJUST.name());
        ledger.setChangeAmount(CreditAmounts.scale(newTotal.subtract(CreditAmounts.scale(account.getTotalCredit()))));
        ledger.setUsedAmountAfter(used);
        ledger.setFrozenAmountAfter(frozen);
        ledger.setAvailableAmountAfter(newAvailable);
        ledger.setBizNo(account.getAccountNo());
        ledger.setBizId(account.getId());
        ledger.setOperatorId(operatorId);
        ledger.setRemark(trimToNull(remark));
        ledger.setIdempotentKey(key);
        try {
            creditLedgerMapper.insert(ledger);
        } catch (DuplicateKeyException e) {
            throw new BizException(CreditErrorCode.CONCURRENT_CONFLICT, "调额请求号并发冲突");
        }
        return CreditAssembler.toVo(creditAccountMapper.selectById(account.getId()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreditAccountVo manualFreeze(Long storeId, String reason, Long operatorId) {
        CreditAccount account = requireAccountForUpdate(storeId);
        String expected = Integer.valueOf(1).equals(account.getOverdueLocked())
                ? CreditAccountStatus.OVERDUE_LOCKED.name() : CreditAccountStatus.FROZEN.name();
        if (Integer.valueOf(1).equals(account.getManualFrozen()) && expected.equals(account.getStatus())) {
            return CreditAssembler.toVo(account);
        }
        int affected = creditAccountMapper.casManualFreeze(account.getId(), operatorId, account.getVersion());
        if (affected != 1) {
            throw new BizException(CreditErrorCode.CONCURRENT_CONFLICT);
        }
        return CreditAssembler.toVo(creditAccountMapper.selectById(account.getId()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreditAccountVo manualUnfreeze(Long storeId, String reason, Long operatorId) {
        CreditAccount account = requireAccountForUpdate(storeId);
        String expected = Integer.valueOf(1).equals(account.getOverdueLocked())
                ? CreditAccountStatus.OVERDUE_LOCKED.name() : CreditAccountStatus.NORMAL.name();
        if (!Integer.valueOf(1).equals(account.getManualFrozen()) && expected.equals(account.getStatus())) {
            return CreditAssembler.toVo(account);
        }
        int affected = creditAccountMapper.casManualUnfreeze(account.getId(), operatorId, account.getVersion());
        if (affected != 1) {
            throw new BizException(CreditErrorCode.CONCURRENT_CONFLICT);
        }
        return CreditAssembler.toVo(creditAccountMapper.selectById(account.getId()));
    }

    public CreditAccountVo getByStoreId(Long storeId) {
        CreditAccount account = creditAccountMapper.selectByStoreId(storeId);
        if (account == null) {
            throw new BizException(CreditErrorCode.ACCOUNT_NOT_FOUND);
        }
        return CreditAssembler.toVo(account);
    }

    public List<CreditAccountVo> list(String status) {
        LambdaQueryWrapper<CreditAccount> wrapper = new LambdaQueryWrapper<CreditAccount>()
                .orderByDesc(CreditAccount::getId);
        if (status != null && !status.isBlank()) {
            wrapper.eq(CreditAccount::getStatus, status.trim());
        }
        return creditAccountMapper.selectList(wrapper).stream().map(CreditAssembler::toVo).toList();
    }

    private CreditAccount requireAccountForUpdate(Long storeId) {
        CreditAccount account = storeId == null ? null : creditAccountMapper.selectByStoreIdForUpdate(storeId);
        if (account == null) {
            throw new BizException(CreditErrorCode.ACCOUNT_NOT_FOUND);
        }
        return account;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
