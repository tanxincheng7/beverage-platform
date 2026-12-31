package com.beverage.platform.dist.assembler;

import java.util.List;

import com.beverage.platform.dist.dto.CommissionAccountVo;
import com.beverage.platform.dist.dto.WithdrawVo;
import com.beverage.platform.dist.entity.CommissionAccount;
import com.beverage.platform.dist.entity.CommissionWithdraw;
import com.beverage.platform.dist.support.DistConstants;

import tools.jackson.databind.json.JsonMapper;

public final class DistAssembler {

    private DistAssembler() {
    }

    public static CommissionAccountVo toAccountVo(CommissionAccount account, Long userId) {
        Long id = account == null ? null : account.getId();
        java.math.BigDecimal available = account == null ? new java.math.BigDecimal("0.00")
                : account.getAvailableBalance();
        java.math.BigDecimal frozen = account == null ? new java.math.BigDecimal("0.00")
                : account.getFrozenWithdrawAmount();
        java.math.BigDecimal withdrawn = account == null ? new java.math.BigDecimal("0.00")
                : account.getTotalWithdrawn();
        Integer version = account == null ? 0 : account.getVersion();
        boolean negative = available != null && available.compareTo(java.math.BigDecimal.ZERO) < 0;
        return new CommissionAccountVo(id, account == null ? userId : account.getUserId(), available, frozen,
                withdrawn, version, negative, negative ? DistConstants.DEBT_WARNING : null);
    }

    public static WithdrawVo toWithdrawVo(CommissionWithdraw w, JsonMapper jsonMapper) {
        List<Long> ledgerIds = List.of();
        if (w.getLedgerIds() != null && !w.getLedgerIds().isBlank()) {
            try {
                Long[] parsed = jsonMapper.readValue(w.getLedgerIds(), Long[].class);
                ledgerIds = parsed == null ? List.of() : List.of(parsed);
            } catch (RuntimeException ignored) {
                ledgerIds = List.of();
            }
        }
        return new WithdrawVo(w.getId(), w.getWithdrawNo(), w.getUserId(), w.getAmount(), w.getBankAccountName(),
                w.getBankName(), w.getBankCardNo(), w.getStatus(), w.getRequestNo(), ledgerIds, w.getReviewBy(),
                w.getReviewTime(), w.getReviewRemark(), w.getPaidBy(), w.getPaidTime(), w.getReceiptUrl(),
                w.getPayoutVoucherNo(), w.getCreateTime(), w.getUpdateTime());
    }
}
