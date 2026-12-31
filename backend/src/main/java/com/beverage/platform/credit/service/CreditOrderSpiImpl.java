package com.beverage.platform.credit.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Objects;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.CreditAccountStatus;
import com.beverage.platform.common.enums.CreditBillStatus;
import com.beverage.platform.common.enums.CreditLedgerBizType;
import com.beverage.platform.common.enums.SettlementType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.CreditFreezeResult;
import com.beverage.platform.common.spi.CreditOrderSpi;
import com.beverage.platform.credit.entity.CreditAccount;
import com.beverage.platform.credit.entity.CreditBill;
import com.beverage.platform.credit.entity.CreditBillOrder;
import com.beverage.platform.credit.entity.CreditLedger;
import com.beverage.platform.credit.error.CreditErrorCode;
import com.beverage.platform.credit.mapper.CreditAccountMapper;
import com.beverage.platform.credit.mapper.CreditBillMapper;
import com.beverage.platform.credit.mapper.CreditBillOrderMapper;
import com.beverage.platform.credit.mapper.CreditLedgerMapper;
import com.beverage.platform.credit.support.CreditAmounts;
import com.beverage.platform.credit.support.CreditConfigReader;
import com.beverage.platform.order.facade.OrderPaymentFacade;
import com.beverage.platform.order.facade.OrderPaymentSnapshot;

/**
 * CreditOrderSpi 真实实现（Sprint 2 credit 模块）：
 * - freezeForConfirm：事务内锁账户 + 重新执行逾期判定（统一 DB SQL）+ 状态投影校验 + 条件 CAS 冻结 + 只增账本；
 * - releaseFrozen：取消/秒退释放冻结（幂等）；
 * - onOrderShipped：冻结转欠款 + 出库日切账生成/归集月结账单 + 绑定订单账户。
 */
@Service
public class CreditOrderSpiImpl implements CreditOrderSpi {

    private final CreditAccountMapper creditAccountMapper;
    private final CreditBillMapper creditBillMapper;
    private final CreditBillOrderMapper creditBillOrderMapper;
    private final CreditLedgerMapper creditLedgerMapper;
    private final OrderPaymentFacade orderPaymentFacade;
    private final CreditConfigReader configReader;

    public CreditOrderSpiImpl(CreditAccountMapper creditAccountMapper, CreditBillMapper creditBillMapper,
                              CreditBillOrderMapper creditBillOrderMapper, CreditLedgerMapper creditLedgerMapper,
                              OrderPaymentFacade orderPaymentFacade, CreditConfigReader configReader) {
        this.creditAccountMapper = creditAccountMapper;
        this.creditBillMapper = creditBillMapper;
        this.creditBillOrderMapper = creditBillOrderMapper;
        this.creditLedgerMapper = creditLedgerMapper;
        this.orderPaymentFacade = orderPaymentFacade;
        this.configReader = configReader;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CreditFreezeResult freezeForConfirm(Long orderId, Long storeId, BigDecimal amount, Long confirmUserId) {
        if (orderId == null || storeId == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "订单或门店不能为空");
        }
        BigDecimal freezeAmount = CreditAmounts.requirePositive(amount, "冻结金额必须大于 0");
        OrderPaymentSnapshot snapshot = orderPaymentFacade.getOrderForPayment(orderId);
        if (!Objects.equals(snapshot.storeId(), storeId)
                || !SettlementType.CREDIT.name().equals(snapshot.settlementType())
                || !CreditAmounts.sameAmount(snapshot.totalAmount(), freezeAmount)) {
            throw new BizException(CommonErrorCode.CONFLICT, "订单与授信冻结请求不一致");
        }
        CreditAccount account = creditAccountMapper.selectByStoreIdForUpdate(storeId);
        if (account == null) {
            throw new BizException(CreditErrorCode.ACCOUNT_NOT_FOUND);
        }
        String freezeKey = "credit:freeze:" + orderId;
        CreditLedger existing = creditLedgerMapper.selectByIdempotentKey(freezeKey);
        if (existing != null) {
            if (!account.getId().equals(existing.getAccountId())) {
                throw new BizException(CommonErrorCode.CONFLICT, "订单冻结记录归属不一致");
            }
            return new CreditFreezeResult(existing.getAccountId(), CreditAmounts.scale(existing.getChangeAmount()));
        }
        int graceDays = configReader.graceDays();
        if (creditAccountMapper.existsOverdueBill(account.getId(), graceDays) == 1) {
            // 仅在同一事务内重新判定并拒绝（异常会回滚整笔确认事务，锁定标记留给每日逾期扫描/其他事务持久化）
            throw new BizException(CreditErrorCode.ACCOUNT_OVERDUE_LOCKED);
        }
        if (Integer.valueOf(1).equals(account.getOverdueLocked())
                || CreditAccountStatus.OVERDUE_LOCKED.name().equals(account.getStatus())) {
            throw new BizException(CreditErrorCode.ACCOUNT_OVERDUE_LOCKED);
        }
        if (Integer.valueOf(1).equals(account.getManualFrozen())
                || CreditAccountStatus.FROZEN.name().equals(account.getStatus())) {
            throw new BizException(CreditErrorCode.ACCOUNT_FROZEN);
        }
        if (!CreditAccountStatus.NORMAL.name().equals(account.getStatus())) {
            throw new BizException(CreditErrorCode.ACCOUNT_FROZEN);
        }
        BigDecimal available = CreditAmounts.scale(account.getAvailableAmount());
        if (available.compareTo(freezeAmount) < 0) {
            throw new BizException(CreditErrorCode.INSUFFICIENT_CREDIT);
        }
        int affected = creditAccountMapper.casFreeze(account.getId(), freezeAmount);
        if (affected != 1) {
            throw new BizException(CreditErrorCode.CONCURRENT_CONFLICT);
        }
        BigDecimal usedAfter = CreditAmounts.scale(account.getUsedAmount());
        BigDecimal frozenAfter = CreditAmounts.scale(account.getFrozenAmount()).add(freezeAmount);
        BigDecimal availableAfter = available.subtract(freezeAmount);
        CreditLedger ledger = new CreditLedger();
        ledger.setId(IdWorker.getId());
        ledger.setAccountId(account.getId());
        ledger.setStoreId(storeId);
        ledger.setOrderId(orderId);
        ledger.setBizType(CreditLedgerBizType.CREDIT_FREEZE.name());
        ledger.setChangeAmount(freezeAmount);
        ledger.setUsedAmountAfter(usedAfter);
        ledger.setFrozenAmountAfter(frozenAfter);
        ledger.setAvailableAmountAfter(availableAfter);
        ledger.setBizNo(snapshot.orderNo());
        ledger.setBizId(orderId);
        ledger.setOperatorId(confirmUserId);
        ledger.setRemark("赊销确认冻结");
        ledger.setIdempotentKey(freezeKey);
        creditLedgerMapper.insert(ledger);
        return new CreditFreezeResult(account.getId(), freezeAmount);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void releaseFrozen(Long orderId, String reason) {
        if (orderId == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "订单ID不能为空");
        }
        CreditLedger freeze = creditLedgerMapper.selectByIdempotentKey("credit:freeze:" + orderId);
        if (freeze == null) {
            return;
        }
        String unfreezeKey = "credit:unfreeze:" + orderId;
        if (creditLedgerMapper.selectByIdempotentKey(unfreezeKey) != null) {
            return;
        }
        CreditAccount account = creditAccountMapper.selectByIdForUpdate(freeze.getAccountId());
        if (account == null) {
            throw new BizException(CreditErrorCode.ACCOUNT_NOT_FOUND);
        }
        if (creditLedgerMapper.selectByIdempotentKey(unfreezeKey) != null) {
            return;
        }
        BigDecimal amount = CreditAmounts.scale(freeze.getChangeAmount());
        int affected = creditAccountMapper.casReleaseFreeze(account.getId(), amount);
        if (affected != 1) {
            throw new BizException(CreditErrorCode.CONCURRENT_CONFLICT);
        }
        BigDecimal usedAfter = CreditAmounts.scale(account.getUsedAmount());
        BigDecimal frozenAfter = CreditAmounts.scale(account.getFrozenAmount()).subtract(amount);
        BigDecimal availableAfter = CreditAmounts.scale(account.getAvailableAmount()).add(amount);
        CreditLedger ledger = new CreditLedger();
        ledger.setId(IdWorker.getId());
        ledger.setAccountId(account.getId());
        ledger.setStoreId(account.getStoreId());
        ledger.setOrderId(orderId);
        ledger.setBizType(CreditLedgerBizType.CREDIT_UNFREEZE.name());
        ledger.setChangeAmount(amount.negate());
        ledger.setUsedAmountAfter(usedAfter);
        ledger.setFrozenAmountAfter(frozenAfter);
        ledger.setAvailableAmountAfter(availableAfter);
        ledger.setBizNo(freeze.getBizNo());
        ledger.setBizId(orderId);
        ledger.setRemark(reason);
        ledger.setIdempotentKey(unfreezeKey);
        creditLedgerMapper.insert(ledger);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void onOrderShipped(Long orderId, Long storeId, BigDecimal amount, LocalDateTime shippedAt) {
        if (orderId == null || storeId == null || shippedAt == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "出库切账参数不完整");
        }
        BigDecimal shipAmount = CreditAmounts.requirePositive(amount, "出库赊销金额必须大于 0");
        String shipKey = "credit:ship:" + orderId;
        if (creditLedgerMapper.selectByIdempotentKey(shipKey) != null) {
            return;
        }
        OrderPaymentSnapshot snapshot = orderPaymentFacade.getOrderForPayment(orderId);
        if (!Objects.equals(snapshot.storeId(), storeId)
                || !SettlementType.CREDIT.name().equals(snapshot.settlementType())
                || !CreditAmounts.sameAmount(snapshot.totalAmount(), shipAmount)) {
            throw new BizException(CommonErrorCode.CONFLICT, "订单与出库切账请求不一致");
        }
        CreditAccount account = creditAccountMapper.selectByStoreIdForUpdate(storeId);
        if (account == null) {
            throw new BizException(CreditErrorCode.ACCOUNT_NOT_FOUND);
        }
        if (creditLedgerMapper.selectByIdempotentKey(shipKey) != null) {
            return;
        }
        int affected = creditAccountMapper.casShipDeduct(account.getId(), shipAmount);
        if (affected != 1) {
            throw new BizException(CreditErrorCode.CONCURRENT_CONFLICT, "冻结额度不足或并发冲突，无法出库转欠款");
        }
        YearMonth ym = YearMonth.from(shippedAt);
        String billMonth = ym.toString();
        int repayDay = configReader.repayDayOfMonth();
        YearMonth dueMonth = ym.plusMonths(1);
        LocalDate dueDate = dueMonth.atDay(Math.min(repayDay, dueMonth.lengthOfMonth()));
        CreditBill bill = creditBillMapper.selectByAccountAndMonthForUpdate(account.getId(), billMonth);
        if (bill == null) {
            CreditBill created = new CreditBill();
            long billId = IdWorker.getId();
            created.setId(billId);
            created.setBillNo("BILL" + billId);
            created.setAccountId(account.getId());
            created.setStoreId(storeId);
            created.setBillMonth(billMonth);
            created.setDueDate(dueDate);
            created.setTotalAmount(CreditAmounts.zero());
            created.setPaidAmount(CreditAmounts.zero());
            created.setUnpaidAmount(CreditAmounts.zero());
            created.setStatus(CreditBillStatus.WAIT_REPAYMENT.name());
            created.setOverdueFlag(0);
            created.setVersion(0);
            created.setDeleted(0);
            try {
                creditBillMapper.insert(created);
                bill = created;
            } catch (DuplicateKeyException e) {
                bill = creditBillMapper.selectByAccountAndMonthForUpdate(account.getId(), billMonth);
                if (bill == null) {
                    throw new BizException(CreditErrorCode.CONCURRENT_CONFLICT);
                }
            }
        }
        int added = creditBillMapper.addShippedOrderAmount(bill.getId(), shipAmount);
        if (added != 1) {
            throw new BizException(CreditErrorCode.BILL_STATUS_INVALID, "账单状态不允许新增赊销订单");
        }
        CreditBillOrder link = new CreditBillOrder();
        link.setId(IdWorker.getId());
        link.setBillId(bill.getId());
        link.setOrderId(orderId);
        link.setOrderNo(snapshot.orderNo());
        link.setStoreId(storeId);
        link.setAmount(shipAmount);
        link.setIsPaidOff(0);
        creditBillOrderMapper.insert(link);
        BigDecimal usedAfter = CreditAmounts.scale(account.getUsedAmount()).add(shipAmount);
        BigDecimal frozenAfter = CreditAmounts.scale(account.getFrozenAmount()).subtract(shipAmount);
        BigDecimal availableAfter = CreditAmounts.scale(account.getAvailableAmount());
        CreditLedger ledger = new CreditLedger();
        ledger.setId(IdWorker.getId());
        ledger.setAccountId(account.getId());
        ledger.setStoreId(storeId);
        ledger.setBillId(bill.getId());
        ledger.setOrderId(orderId);
        ledger.setBizType(CreditLedgerBizType.CREDIT_SHIP_DEDUCT.name());
        ledger.setChangeAmount(shipAmount);
        ledger.setUsedAmountAfter(usedAfter);
        ledger.setFrozenAmountAfter(frozenAfter);
        ledger.setAvailableAmountAfter(availableAfter);
        ledger.setBizNo(snapshot.orderNo());
        ledger.setBizId(orderId);
        ledger.setRemark("赊销出库转欠款");
        ledger.setIdempotentKey(shipKey);
        creditLedgerMapper.insert(ledger);
        orderPaymentFacade.bindCreditBill(orderId, bill.getId(), billMonth);
    }
}
