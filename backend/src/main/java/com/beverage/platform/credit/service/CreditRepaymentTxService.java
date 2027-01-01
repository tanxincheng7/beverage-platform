package com.beverage.platform.credit.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.CreditBillStatus;
import com.beverage.platform.common.enums.CreditRepaymentStatus;
import com.beverage.platform.common.enums.CreditLedgerBizType;
import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.enums.PrepayLedgerBizType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.CreditBillSettledEvent;
import com.beverage.platform.common.spi.CreditBillSettledHook;
import com.beverage.platform.common.spi.CreditRepaymentNotify;
import com.beverage.platform.common.spi.CreditRepaymentProcessResult;
import com.beverage.platform.credit.dto.RepaymentAllocationItem;
import com.beverage.platform.credit.entity.CreditAccount;
import com.beverage.platform.credit.entity.CreditBill;
import com.beverage.platform.credit.entity.CreditBillOrder;
import com.beverage.platform.credit.entity.CreditLedger;
import com.beverage.platform.credit.entity.CreditRepayment;
import com.beverage.platform.credit.error.CreditErrorCode;
import com.beverage.platform.credit.facade.PrepayDepositCommand;
import com.beverage.platform.credit.mapper.CreditAccountMapper;
import com.beverage.platform.credit.mapper.CreditBillMapper;
import com.beverage.platform.credit.mapper.CreditBillOrderMapper;
import com.beverage.platform.credit.mapper.CreditLedgerMapper;
import com.beverage.platform.credit.mapper.CreditRepaymentMapper;
import com.beverage.platform.credit.support.CreditAmounts;
import com.beverage.platform.credit.support.CreditConfigReader;

/**
 * 还款核销事务核心（线下财务审批与线上支付回调共用）：
 * 锁还款单 → 锁账户 → 按最早到期优先或财务指定顺序锁账单逐笔冲抵 →
 * 每笔写 CREDIT_BILL_REPAY 只增账本（credit:repay:{repaymentId}:{billId}）→
 * 账单 SETTLED 时置 is_paid_off=1 并触发 CreditBillSettledHook（PART_PAID 不触发）→
 * 溢缴款转预存款（prepay:in:REPAY_OVERPAY:{repaymentId}）→ 还款单 SUCCESS → 逾期解封（保留 manual_frozen）。
 */
@Service
public class CreditRepaymentTxService {

    private final CreditRepaymentMapper creditRepaymentMapper;
    private final CreditAccountMapper creditAccountMapper;
    private final CreditBillMapper creditBillMapper;
    private final CreditBillOrderMapper creditBillOrderMapper;
    private final CreditLedgerMapper creditLedgerMapper;
    private final PrepayService prepayService;
    private final CreditConfigReader configReader;
    private final ObjectProvider<CreditBillSettledHook> settledHooks;

    public CreditRepaymentTxService(CreditRepaymentMapper creditRepaymentMapper,
                                    CreditAccountMapper creditAccountMapper, CreditBillMapper creditBillMapper,
                                    CreditBillOrderMapper creditBillOrderMapper, CreditLedgerMapper creditLedgerMapper,
                                    PrepayService prepayService, CreditConfigReader configReader,
                                    ObjectProvider<CreditBillSettledHook> settledHooks) {
        this.creditRepaymentMapper = creditRepaymentMapper;
        this.creditAccountMapper = creditAccountMapper;
        this.creditBillMapper = creditBillMapper;
        this.creditBillOrderMapper = creditBillOrderMapper;
        this.creditLedgerMapper = creditLedgerMapper;
        this.prepayService = prepayService;
        this.configReader = configReader;
        this.settledHooks = settledHooks;
    }

    /** 财务线下对公回单核销（重复审批幂等返回既有 SUCCESS 单） */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreditRepayment approveOffline(Long repaymentId, String remark, List<RepaymentAllocationItem> allocations,
                                          Long operatorId) {
        CreditRepayment repayment = requireForUpdate(repaymentId);
        if (!PaymentChannel.OFFLINE_TRANSFER.name().equals(repayment.getChannel())) {
            throw new BizException(CreditErrorCode.BILL_STATUS_INVALID, "仅线下对公还款单支持财务审核");
        }
        if (CreditRepaymentStatus.SUCCESS.name().equals(repayment.getStatus())) {
            return repayment;
        }
        if (!CreditRepaymentStatus.PENDING.name().equals(repayment.getStatus())) {
            throw new BizException(CreditErrorCode.BILL_STATUS_INVALID);
        }
        return allocateLocked(repayment, allocations, remark, operatorId, LocalDateTime.now(), null, null, true);
    }

    /** 财务驳回线下回单（原因必填；重复驳回幂等） */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreditRepayment rejectOffline(Long repaymentId, String reason, Long operatorId) {
        String trimmed = reason == null ? "" : reason.trim();
        if (trimmed.isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "驳回原因必填");
        }
        CreditRepayment repayment = requireForUpdate(repaymentId);
        if (!PaymentChannel.OFFLINE_TRANSFER.name().equals(repayment.getChannel())) {
            throw new BizException(CreditErrorCode.BILL_STATUS_INVALID, "仅线下对公还款单支持财务驳回");
        }
        if (CreditRepaymentStatus.SUCCESS.name().equals(repayment.getStatus())) {
            throw new BizException(CreditErrorCode.BILL_STATUS_INVALID, "还款单已核销，不可驳回");
        }
        if (CreditRepaymentStatus.FAILED.name().equals(repayment.getStatus())) {
            return repayment;
        }
        if (!CreditRepaymentStatus.PENDING.name().equals(repayment.getStatus())) {
            throw new BizException(CreditErrorCode.BILL_STATUS_INVALID);
        }
        int affected = creditRepaymentMapper.casReject(repayment.getId(), trimmed, operatorId, LocalDateTime.now());
        if (affected != 1) {
            CreditRepayment latest = requireForUpdate(repayment.getId());
            if (CreditRepaymentStatus.FAILED.name().equals(latest.getStatus())) {
                return latest;
            }
            throw new BizException(CreditErrorCode.CONCURRENT_CONFLICT);
        }
        return creditRepaymentMapper.selectById(repayment.getId());
    }

    /** 锁定还款单行（供 payment 发起 CREDIT_REPAY 支付前强校验 PENDING，加入调用方事务） */
    public CreditRepayment lockRepayment(Long repaymentId) {
        return requireForUpdate(repaymentId);
    }

    /** 线上支付成功回调（由 CreditRepaymentSpi 在支付入账同一事务内调用；还款单 SUCCESS 返回 ALREADY_SETTLED） */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreditRepaymentProcessResult onPaymentSuccess(CreditRepaymentNotify notify) {
        if (notify == null || notify.bizId() == null || notify.amount() == null || notify.channel() == null) {
            throw new BizException(CreditErrorCode.ALLOCATION_INVALID, "还款回调载荷不完整");
        }
        CreditRepayment repayment = requireForUpdate(notify.bizId());
        if (notify.storeId() != null && !notify.storeId().equals(repayment.getStoreId())) {
            throw new BizException(CreditErrorCode.ALLOCATION_INVALID, "还款回调门店与还款单不一致");
        }
        if (!notify.channel().equals(repayment.getChannel())
                || !CreditAmounts.sameAmount(repayment.getAmount(), notify.amount())) {
            throw new BizException(CreditErrorCode.ALLOCATION_INVALID, "还款回调金额或渠道与还款单不一致");
        }
        if (CreditRepaymentStatus.SUCCESS.name().equals(repayment.getStatus())) {
            return CreditRepaymentProcessResult.ALREADY_SETTLED;
        }
        if (!CreditRepaymentStatus.PENDING.name().equals(repayment.getStatus())) {
            throw new BizException(CreditErrorCode.BILL_STATUS_INVALID);
        }
        allocateLocked(repayment, null, null, null, LocalDateTime.now(), notify.paymentId(),
                notify.transactionId(), false);
        return CreditRepaymentProcessResult.APPLIED;
    }

    private CreditRepayment allocateLocked(CreditRepayment repayment, List<RepaymentAllocationItem> plan,
                                           String remark, Long operatorId, LocalDateTime now, Long paymentId,
                                           String transactionId, boolean offlineApprove) {
        CreditAccount account = creditAccountMapper.selectByIdForUpdate(repayment.getAccountId());
        if (account == null) {
            throw new BizException(CreditErrorCode.ACCOUNT_NOT_FOUND);
        }
        BigDecimal remaining = CreditAmounts.scale(repayment.getAmount());
        BigDecimal allocated = CreditAmounts.zero();
        BigDecimal runUsed = CreditAmounts.scale(account.getUsedAmount());
        BigDecimal runFrozen = CreditAmounts.scale(account.getFrozenAmount());
        BigDecimal runAvailable = CreditAmounts.scale(account.getAvailableAmount());
        boolean usePlan = plan != null && !plan.isEmpty();
        if (usePlan) {
            Set<Long> seen = new HashSet<>();
            BigDecimal planTotal = CreditAmounts.zero();
            List<CreditBill> lockedBills = new ArrayList<>();
            List<BigDecimal> offsets = new ArrayList<>();
            for (RepaymentAllocationItem item : plan) {
                if (item == null || item.billId() == null || item.amount() == null) {
                    throw new BizException(CreditErrorCode.ALLOCATION_INVALID);
                }
                BigDecimal offset = CreditAmounts.scale(item.amount());
                if (offset.compareTo(BigDecimal.ZERO) <= 0 || !seen.add(item.billId())) {
                    throw new BizException(CreditErrorCode.ALLOCATION_INVALID);
                }
                CreditBill bill = creditBillMapper.selectByIdForUpdate(item.billId());
                if (bill == null || !account.getId().equals(bill.getAccountId())) {
                    throw new BizException(CreditErrorCode.ALLOCATION_INVALID, "账单归属不符");
                }
                if (CreditBillStatus.SETTLED.name().equals(bill.getStatus())) {
                    throw new BizException(CreditErrorCode.BILL_STATUS_INVALID);
                }
                if (offset.compareTo(CreditAmounts.scale(bill.getUnpaidAmount())) > 0) {
                    throw new BizException(CreditErrorCode.REPAYMENT_EXCEEDS);
                }
                planTotal = planTotal.add(offset);
                if (planTotal.compareTo(CreditAmounts.scale(repayment.getAmount())) > 0) {
                    throw new BizException(CreditErrorCode.ALLOCATION_INVALID, "冲抵计划合计超过还款金额");
                }
                lockedBills.add(bill);
                offsets.add(offset);
            }
            for (int i = 0; i < lockedBills.size(); i++) {
                CreditBill bill = lockedBills.get(i);
                BigDecimal offset = offsets.get(i);
                if (offset.compareTo(remaining) > 0) {
                    throw new BizException(CreditErrorCode.ALLOCATION_INVALID, "冲抵计划合计超过还款金额");
                }
                applyToBill(repayment, account, bill, offset, runUsed, runFrozen, runAvailable,
                        remark, operatorId);
                runUsed = runUsed.subtract(offset);
                runAvailable = runAvailable.add(offset);
                remaining = remaining.subtract(offset);
                allocated = allocated.add(offset);
            }
        } else {
            List<CreditBill> bills = creditBillMapper.selectUnsettledForAllocationForUpdate(account.getId());
            for (CreditBill bill : bills) {
                if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                    break;
                }
                BigDecimal unpaid = CreditAmounts.scale(bill.getUnpaidAmount());
                if (unpaid.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                BigDecimal offset = CreditAmounts.min(remaining, unpaid);
                applyToBill(repayment, account, bill, offset, runUsed, runFrozen, runAvailable, remark, operatorId);
                runUsed = runUsed.subtract(offset);
                runAvailable = runAvailable.add(offset);
                remaining = remaining.subtract(offset);
                allocated = allocated.add(offset);
            }
        }
        BigDecimal surplus = remaining.compareTo(BigDecimal.ZERO) > 0 ? remaining : CreditAmounts.zero();
        if (surplus.compareTo(BigDecimal.ZERO) > 0) {
            prepayService.deposit(new PrepayDepositCommand(repayment.getStoreId(), surplus,
                    PrepayLedgerBizType.RECHARGE, repayment.getId(), repayment.getRepaymentNo(), operatorId,
                    "赊销还款溢缴款转预存款", "prepay:in:REPAY_OVERPAY:" + repayment.getId()));
        }
        Long finalOperator = operatorId != null ? operatorId : repayment.getOperatorId();
        Long finalPaymentId = paymentId != null ? paymentId : repayment.getPaymentId();
        Long verifyBy = offlineApprove ? operatorId : repayment.getVerifyBy();
        LocalDateTime verifyTime = offlineApprove ? now : repayment.getVerifyTime();
        String finalRemark = remark != null ? remark : repayment.getRemark();
        int affected = creditRepaymentMapper.casSuccess(repayment.getId(), transactionId, allocated, surplus, now,
                finalOperator, finalPaymentId, verifyBy, verifyTime, finalRemark);
        if (affected != 1) {
            CreditRepayment latest = requireForUpdate(repayment.getId());
            if (CreditRepaymentStatus.SUCCESS.name().equals(latest.getStatus())) {
                return latest;
            }
            throw new BizException(CreditErrorCode.CONCURRENT_CONFLICT);
        }
        unlockOverdueIfClear(account.getId());
        return creditRepaymentMapper.selectById(repayment.getId());
    }

    private void applyToBill(CreditRepayment repayment, CreditAccount account, CreditBill bill,
                             BigDecimal offset, BigDecimal runUsed, BigDecimal runFrozen,
                             BigDecimal runAvailable, String remark, Long operatorId) {
        int accountAffected = creditAccountMapper.casRepayOffset(account.getId(), offset);
        if (accountAffected != 1) {
            throw new BizException(CreditErrorCode.CONCURRENT_CONFLICT);
        }
        BigDecimal oldUnpaid = CreditAmounts.scale(bill.getUnpaidAmount());
        BigDecimal newUnpaid = oldUnpaid.subtract(offset);
        BigDecimal newPaid = CreditAmounts.scale(bill.getPaidAmount()).add(offset);
        String newStatus = newUnpaid.compareTo(BigDecimal.ZERO) == 0
                ? CreditBillStatus.SETTLED.name() : CreditBillStatus.PART_PAID.name();
        int billAffected = creditBillMapper.applyRepayment(bill.getId(), offset, oldUnpaid, newPaid, newUnpaid,
                newStatus);
        if (billAffected != 1) {
            throw new BizException(CreditErrorCode.CONCURRENT_CONFLICT);
        }
        CreditLedger ledger = new CreditLedger();
        ledger.setId(IdWorker.getId());
        ledger.setAccountId(account.getId());
        ledger.setStoreId(repayment.getStoreId());
        ledger.setBillId(bill.getId());
        ledger.setRepaymentId(repayment.getId());
        ledger.setBizType(CreditLedgerBizType.CREDIT_BILL_REPAY.name());
        ledger.setChangeAmount(offset.negate());
        ledger.setUsedAmountAfter(runUsed.subtract(offset));
        ledger.setFrozenAmountAfter(runFrozen);
        ledger.setAvailableAmountAfter(runAvailable.add(offset));
        ledger.setBizNo(repayment.getRepaymentNo());
        ledger.setBizId(repayment.getId());
        ledger.setOperatorId(operatorId);
        ledger.setRemark(remark == null ? "还款核销" : remark);
        ledger.setIdempotentKey("credit:repay:" + repayment.getId() + ":" + bill.getId());
        try {
            creditLedgerMapper.insert(ledger);
        } catch (DuplicateKeyException e) {
            throw new BizException(CreditErrorCode.CONCURRENT_CONFLICT, "还款核销流水已存在");
        }
        if (CreditBillStatus.SETTLED.name().equals(newStatus)) {
            creditBillOrderMapper.markPaidOffByBillId(bill.getId());
            List<Long> orderIds = creditBillOrderMapper.selectByBillId(bill.getId()).stream()
                    .map(CreditBillOrder::getOrderId).toList();
            CreditBillSettledEvent event = new CreditBillSettledEvent(bill.getId(), account.getId(),
                    repayment.getStoreId(), bill.getBillMonth(), orderIds);
            settledHooks.orderedStream().forEach(hook -> hook.onBillSettled(event));
        }
    }

    private void unlockOverdueIfClear(Long accountId) {
        int graceDays = configReader.graceDays();
        if (creditAccountMapper.existsOverdueBill(accountId, graceDays) == 0) {
            creditAccountMapper.unlockOverdue(accountId);
        }
    }

    private CreditRepayment requireForUpdate(Long repaymentId) {
        CreditRepayment repayment = repaymentId == null ? null : creditRepaymentMapper.selectByIdForUpdate(repaymentId);
        if (repayment == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "还款单不存在");
        }
        return repayment;
    }
}
