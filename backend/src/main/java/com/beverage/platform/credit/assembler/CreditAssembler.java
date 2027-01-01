package com.beverage.platform.credit.assembler;

import java.util.List;

import com.beverage.platform.credit.dto.CreditAccountVo;
import com.beverage.platform.credit.dto.CreditBillDetailVo;
import com.beverage.platform.credit.dto.CreditBillOrderVo;
import com.beverage.platform.credit.dto.CreditBillVo;
import com.beverage.platform.credit.dto.CreditLedgerVo;
import com.beverage.platform.credit.dto.CreditRepaymentVo;
import com.beverage.platform.credit.dto.PrepayAccountVo;
import com.beverage.platform.credit.dto.PrepayLedgerVo;
import com.beverage.platform.credit.entity.CreditAccount;
import com.beverage.platform.credit.entity.CreditBill;
import com.beverage.platform.credit.entity.CreditBillOrder;
import com.beverage.platform.credit.entity.CreditLedger;
import com.beverage.platform.credit.entity.CreditRepayment;
import com.beverage.platform.credit.entity.PrepayAccount;
import com.beverage.platform.credit.entity.PrepayLedger;
import com.beverage.platform.credit.support.CreditAmounts;

import tools.jackson.databind.json.JsonMapper;

/** credit 实体 → VO 组装（不直接返回 Entity，金额统一 2 位 HALF_UP）。 */
public final class CreditAssembler {

    private CreditAssembler() {
    }

    public static CreditAccountVo toVo(CreditAccount a) {
        if (a == null) {
            return null;
        }
        return new CreditAccountVo(a.getId(), a.getAccountNo(), a.getStoreId(),
                CreditAmounts.scale(a.getTotalCredit()), CreditAmounts.scale(a.getUsedAmount()),
                CreditAmounts.scale(a.getFrozenAmount()), CreditAmounts.scale(a.getAvailableAmount()),
                a.getStatus(), Integer.valueOf(1).equals(a.getManualFrozen()),
                Integer.valueOf(1).equals(a.getOverdueLocked()), a.getLastOverdueCheck(), a.getVersion(),
                a.getCreateTime(), a.getUpdateTime());
    }

    public static CreditBillVo toVo(CreditBill b) {
        if (b == null) {
            return null;
        }
        return new CreditBillVo(b.getId(), b.getBillNo(), b.getAccountId(), b.getStoreId(), b.getBillMonth(),
                b.getDueDate(), CreditAmounts.scale(b.getTotalAmount()), CreditAmounts.scale(b.getPaidAmount()),
                CreditAmounts.scale(b.getUnpaidAmount()), b.getStatus(), Integer.valueOf(1).equals(b.getOverdueFlag()),
                b.getSettledTime(), b.getCreateTime(), b.getUpdateTime());
    }

    public static CreditBillOrderVo toVo(CreditBillOrder o) {
        if (o == null) {
            return null;
        }
        return new CreditBillOrderVo(o.getId(), o.getBillId(), o.getOrderId(), o.getOrderNo(), o.getStoreId(),
                CreditAmounts.scale(o.getAmount()), Integer.valueOf(1).equals(o.getIsPaidOff()));
    }

    public static CreditBillDetailVo toDetailVo(CreditBill bill, List<CreditBillOrder> orders) {
        return new CreditBillDetailVo(toVo(bill),
                orders == null ? List.of() : orders.stream().map(CreditAssembler::toVo).toList());
    }

    public static CreditLedgerVo toVo(CreditLedger l) {
        if (l == null) {
            return null;
        }
        return new CreditLedgerVo(l.getId(), l.getAccountId(), l.getStoreId(), l.getBillId(), l.getOrderId(),
                l.getRepaymentId(), l.getBizType(), CreditAmounts.scale(l.getChangeAmount()),
                CreditAmounts.scale(l.getUsedAmountAfter()), CreditAmounts.scale(l.getFrozenAmountAfter()),
                CreditAmounts.scale(l.getAvailableAmountAfter()), l.getBizNo(), l.getBizId(), l.getOperatorId(),
                l.getRemark(), l.getIdempotentKey(), l.getCreateTime());
    }

    public static CreditRepaymentVo toVo(CreditRepayment r, JsonMapper jsonMapper) {
        if (r == null) {
            return null;
        }
        List<String> receipts = List.of();
        if (r.getReceiptUrls() != null && !r.getReceiptUrls().isBlank()) {
            try {
                String[] parsed = jsonMapper.readValue(r.getReceiptUrls(), String[].class);
                receipts = parsed == null ? List.of() : List.of(parsed);
            } catch (RuntimeException e) {
                receipts = List.of();
            }
        }
        return new CreditRepaymentVo(r.getId(), r.getRepaymentNo(), r.getAccountId(), r.getStoreId(),
                CreditAmounts.scale(r.getAmount()), r.getChannel(), r.getStatus(), r.getTransactionId(), receipts,
                CreditAmounts.scale(r.getAllocatedAmount()), CreditAmounts.scale(r.getSurplusAmount()),
                r.getRequestNo(), r.getPaymentId(), r.getOperatorId(), r.getSuccessTime(), r.getRemark(),
                r.getRejectReason(), r.getVerifyBy(), r.getVerifyTime(), r.getCreateTime(), r.getUpdateTime());
    }

    public static PrepayAccountVo toVo(PrepayAccount a) {
        if (a == null) {
            return null;
        }
        return new PrepayAccountVo(a.getId(), a.getStoreId(), CreditAmounts.scale(a.getBalance()),
                CreditAmounts.scale(a.getTotalIn()), CreditAmounts.scale(a.getTotalOut()), a.getVersion(),
                a.getUpdateTime());
    }

    public static PrepayLedgerVo toVo(PrepayLedger l) {
        if (l == null) {
            return null;
        }
        return new PrepayLedgerVo(l.getId(), l.getAccountId(), l.getStoreId(), l.getBizType(),
                CreditAmounts.scale(l.getChangeAmount()), CreditAmounts.scale(l.getBalanceAfter()), l.getBizId(),
                l.getBizNo(), l.getOperatorId(), l.getRemark(), l.getIdempotentKey(), l.getCreateTime());
    }
}
