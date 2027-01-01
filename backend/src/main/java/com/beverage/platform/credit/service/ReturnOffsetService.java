package com.beverage.platform.credit.service;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.CreditBillStatus;
import com.beverage.platform.common.enums.CreditLedgerBizType;
import com.beverage.platform.common.enums.PrepayLedgerBizType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.CreditBillSettledEvent;
import com.beverage.platform.common.spi.CreditBillSettledHook;
import com.beverage.platform.credit.entity.CreditAccount;
import com.beverage.platform.credit.entity.CreditBill;
import com.beverage.platform.credit.entity.CreditBillOrder;
import com.beverage.platform.credit.entity.CreditLedger;
import com.beverage.platform.credit.entity.PrepayLedger;
import com.beverage.platform.credit.error.CreditErrorCode;
import com.beverage.platform.credit.facade.PrepayDepositCommand;
import com.beverage.platform.credit.facade.ReturnOffsetCommand;
import com.beverage.platform.credit.facade.ReturnOffsetResult;
import com.beverage.platform.credit.mapper.CreditAccountMapper;
import com.beverage.platform.credit.mapper.CreditBillMapper;
import com.beverage.platform.credit.mapper.CreditBillOrderMapper;
import com.beverage.platform.credit.mapper.CreditLedgerMapper;
import com.beverage.platform.credit.mapper.PrepayLedgerMapper;
import com.beverage.platform.credit.support.CreditAmounts;
import com.beverage.platform.credit.support.CreditConfigReader;

/**
 * 赊销退货冲抵账单欠款（防负欠款）：未结清时冲抵原订单所属账单本金并释放额度；
 * 已结清/超出部分转门店预存款（prepay:in:CREDIT_RETURN_OVERPAY:{returnId}）。
 * 幂等键 credit:return:{returnId}（CREDIT_RETURN_OFFSET 账本唯一）。
 */
@Service
public class ReturnOffsetService {

    private final CreditAccountMapper creditAccountMapper;
    private final CreditBillMapper creditBillMapper;
    private final CreditBillOrderMapper creditBillOrderMapper;
    private final CreditLedgerMapper creditLedgerMapper;
    private final PrepayLedgerMapper prepayLedgerMapper;
    private final PrepayService prepayService;
    private final CreditConfigReader configReader;
    private final ObjectProvider<CreditBillSettledHook> settledHooks;

    public ReturnOffsetService(CreditAccountMapper creditAccountMapper, CreditBillMapper creditBillMapper,
                               CreditBillOrderMapper creditBillOrderMapper, CreditLedgerMapper creditLedgerMapper,
                               PrepayLedgerMapper prepayLedgerMapper, PrepayService prepayService,
                               CreditConfigReader configReader, ObjectProvider<CreditBillSettledHook> settledHooks) {
        this.creditAccountMapper = creditAccountMapper;
        this.creditBillMapper = creditBillMapper;
        this.creditBillOrderMapper = creditBillOrderMapper;
        this.creditLedgerMapper = creditLedgerMapper;
        this.prepayLedgerMapper = prepayLedgerMapper;
        this.prepayService = prepayService;
        this.configReader = configReader;
        this.settledHooks = settledHooks;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReturnOffsetResult offsetReturn(ReturnOffsetCommand command) {
        if (command == null || command.returnId() == null || command.orderId() == null || command.storeId() == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "退货冲抵参数不完整");
        }
        BigDecimal amount = CreditAmounts.requirePositive(command.amount(), "退货冲抵金额必须大于 0");
        String key = "credit:return:" + command.returnId();
        CreditLedger existing = creditLedgerMapper.selectByIdempotentKey(key);
        if (existing != null) {
            if (!command.storeId().equals(existing.getStoreId())) {
                throw new BizException(CommonErrorCode.CONFLICT, "退货冲抵幂等键冲突");
            }
            return replayResult(command, existing);
        }
        CreditBillOrder link = creditBillOrderMapper.selectByOrderId(command.orderId());
        if (link == null) {
            return prepayOnly(command, amount, null, CreditAmounts.zero());
        }
        CreditAccount account = creditAccountMapper.selectByStoreIdForUpdate(command.storeId());
        if (account == null) {
            // 无授信账户（或账户已不存在）无欠款可冲抵：全额转预存款，不阻塞退货审核
            return prepayOnly(command, amount, link.getBillId(), CreditAmounts.zero());
        }
        CreditLedger concurrent = creditLedgerMapper.selectByIdempotentKey(key);
        if (concurrent != null) {
            return replayResult(command, concurrent);
        }
        CreditBill bill = creditBillMapper.selectByIdForUpdate(link.getBillId());
        if (bill == null || !account.getId().equals(bill.getAccountId())) {
            return prepayOnly(command, amount, link.getBillId(), CreditAmounts.zero());
        }
        BigDecimal returnedSoFar = creditLedgerMapper.sumReturnOffsetByOrder(command.orderId());
        if (returnedSoFar == null) {
            returnedSoFar = CreditAmounts.zero();
        }
        BigDecimal orderRemaining = CreditAmounts.scale(link.getAmount()).subtract(CreditAmounts.scale(returnedSoFar));
        if (orderRemaining.compareTo(BigDecimal.ZERO) < 0) {
            orderRemaining = CreditAmounts.zero();
        }
        BigDecimal oldUnpaid = CreditAmounts.scale(bill.getUnpaidAmount());
        BigDecimal offset = CreditAmounts.zero();
        BigDecimal newUnpaid = oldUnpaid;
        if (!CreditBillStatus.SETTLED.name().equals(bill.getStatus())) {
            offset = CreditAmounts.min(amount, CreditAmounts.min(orderRemaining, oldUnpaid));
            if (offset.compareTo(BigDecimal.ZERO) < 0) {
                offset = CreditAmounts.zero();
            }
        }
        if (offset.compareTo(BigDecimal.ZERO) > 0) {
            int accountAffected = creditAccountMapper.casRepayOffset(account.getId(), offset);
            if (accountAffected != 1) {
                throw new BizException(CreditErrorCode.CONCURRENT_CONFLICT);
            }
            newUnpaid = oldUnpaid.subtract(offset);
            String newStatus = newUnpaid.compareTo(BigDecimal.ZERO) == 0
                    ? CreditBillStatus.SETTLED.name()
                    : (CreditAmounts.scale(bill.getPaidAmount()).compareTo(BigDecimal.ZERO) > 0
                            ? CreditBillStatus.PART_PAID.name() : CreditBillStatus.WAIT_REPAYMENT.name());
            int billAffected = creditBillMapper.applyReturnOffset(bill.getId(), offset, oldUnpaid, newUnpaid, newStatus);
            if (billAffected != 1) {
                throw new BizException(CreditErrorCode.CONCURRENT_CONFLICT);
            }
            CreditLedger ledger = new CreditLedger();
            ledger.setId(IdWorker.getId());
            ledger.setAccountId(account.getId());
            ledger.setStoreId(command.storeId());
            ledger.setBillId(bill.getId());
            ledger.setOrderId(command.orderId());
            ledger.setBizType(CreditLedgerBizType.CREDIT_RETURN_OFFSET.name());
            ledger.setChangeAmount(offset.negate());
            ledger.setUsedAmountAfter(CreditAmounts.scale(account.getUsedAmount()).subtract(offset));
            ledger.setFrozenAmountAfter(CreditAmounts.scale(account.getFrozenAmount()));
            ledger.setAvailableAmountAfter(CreditAmounts.scale(account.getAvailableAmount()).add(offset));
            ledger.setBizNo("RETURN:" + command.returnId());
            ledger.setBizId(command.returnId());
            ledger.setOperatorId(command.operatorId());
            ledger.setRemark(command.remark() == null ? "赊销退货冲抵账单" : command.remark());
            ledger.setIdempotentKey(key);
            try {
                creditLedgerMapper.insert(ledger);
            } catch (DuplicateKeyException e) {
                throw new BizException(CreditErrorCode.CONCURRENT_CONFLICT, "退货冲抵流水已存在");
            }
            if (CreditBillStatus.SETTLED.name().equals(newStatus)) {
                creditBillOrderMapper.markPaidOffByBillId(bill.getId());
                List<Long> orderIds = creditBillOrderMapper.selectByBillId(bill.getId()).stream()
                        .map(CreditBillOrder::getOrderId).toList();
                CreditBillSettledEvent event = new CreditBillSettledEvent(bill.getId(), account.getId(),
                        command.storeId(), bill.getBillMonth(), orderIds);
                settledHooks.orderedStream().forEach(hook -> hook.onBillSettled(event));
            }
            if (creditAccountMapper.existsOverdueBill(account.getId(), configReader.graceDays()) == 0) {
                creditAccountMapper.unlockOverdue(account.getId());
            }
        }
        BigDecimal prepayAmount = amount.subtract(offset);
        if (prepayAmount.compareTo(BigDecimal.ZERO) > 0) {
            prepayService.deposit(new PrepayDepositCommand(command.storeId(), prepayAmount,
                    PrepayLedgerBizType.RECHARGE, command.returnId(), "RETURN:" + command.returnId(),
                    command.operatorId(), "赊销退货冲抵后剩余转预存款",
                    "prepay:in:CREDIT_RETURN_OVERPAY:" + command.returnId()));
        } else {
            prepayAmount = CreditAmounts.zero();
        }
        return new ReturnOffsetResult(command.returnId(), command.orderId(), command.storeId(), bill.getId(),
                offset, prepayAmount, newUnpaid);
    }

    private ReturnOffsetResult prepayOnly(ReturnOffsetCommand command, BigDecimal amount, Long billId,
                                          BigDecimal billUnpaidAfter) {
        prepayService.deposit(new PrepayDepositCommand(command.storeId(), amount,
                PrepayLedgerBizType.RECHARGE, command.returnId(), "RETURN:" + command.returnId(),
                command.operatorId(), "赊销退货无未结欠款转预存款",
                "prepay:in:CREDIT_RETURN_OVERPAY:" + command.returnId()));
        return new ReturnOffsetResult(command.returnId(), command.orderId(), command.storeId(), billId,
                CreditAmounts.zero(), amount, billUnpaidAfter);
    }

    private ReturnOffsetResult replayResult(ReturnOffsetCommand command, CreditLedger existing) {
        BigDecimal offset = CreditAmounts.scale(existing.getChangeAmount()).negate();
        if (offset.compareTo(BigDecimal.ZERO) < 0) {
            offset = CreditAmounts.zero();
        }
        BigDecimal prepayAmount = CreditAmounts.zero();
        PrepayLedger prepayLedger = prepayLedgerMapper.selectByIdempotentKey(
                "prepay:in:CREDIT_RETURN_OVERPAY:" + command.returnId());
        if (prepayLedger != null) {
            prepayAmount = CreditAmounts.scale(prepayLedger.getChangeAmount());
        }
        CreditBill bill = existing.getBillId() == null ? null : creditBillMapper.selectActiveById(existing.getBillId());
        BigDecimal unpaidAfter = bill == null ? CreditAmounts.zero() : CreditAmounts.scale(bill.getUnpaidAmount());
        return new ReturnOffsetResult(command.returnId(), command.orderId(), command.storeId(),
                existing.getBillId(), offset, prepayAmount, unpaidAfter);
    }
}
