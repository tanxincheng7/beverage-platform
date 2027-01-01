package com.beverage.platform.dist.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.CommissionClawbackPolicy;
import com.beverage.platform.common.enums.CommissionLedgerStatus;
import com.beverage.platform.common.enums.CommissionLedgerType;
import com.beverage.platform.common.enums.WithdrawStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.dist.assembler.DistAssembler;
import com.beverage.platform.dist.dto.WithdrawCreateRequest;
import com.beverage.platform.dist.dto.WithdrawPayRequest;
import com.beverage.platform.dist.dto.WithdrawRejectRequest;
import com.beverage.platform.dist.dto.WithdrawVo;
import com.beverage.platform.dist.entity.CommissionWithdraw;
import com.beverage.platform.dist.entity.DistCommissionLedger;
import com.beverage.platform.dist.error.DistErrorCode;
import com.beverage.platform.dist.mapper.CommissionWithdrawMapper;
import com.beverage.platform.dist.mapper.DistCommissionLedgerMapper;

import tools.jackson.databind.json.JsonMapper;

/**
 * 提现申请与财务线下打款审核：
 * 申请锁佣金账户行校验余额并冻结；财务驳回解冻回 available；打款审批锁提现单+账户行，负余额风控拦截，
 * 成功后 new 负数 PAYOUT 流水（不改写原 EARN 行金额），并按行置 AVAILABLE EARN 为兼容标记 WITHDRAWN。
 */
@Service
public class WithdrawService {

    private final CommissionWithdrawMapper withdrawMapper;
    private final CommissionAccountService accountService;
    private final DistCommissionLedgerMapper ledgerMapper;
    private final JsonMapper jsonMapper;

    public WithdrawService(CommissionWithdrawMapper withdrawMapper, CommissionAccountService accountService,
                           DistCommissionLedgerMapper ledgerMapper, JsonMapper jsonMapper) {
        this.withdrawMapper = withdrawMapper;
        this.accountService = accountService;
        this.ledgerMapper = ledgerMapper;
        this.jsonMapper = jsonMapper;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WithdrawVo submit(Long userId, WithdrawCreateRequest request) {
        BigDecimal amount = scale(request.amount());
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "提现金额必须大于 0");
        }
        String requestNo = request.requestNo().trim();
        String bankAccountName = request.bankAccountName().trim();
        String bankName = request.bankName().trim();
        String cardMask = maskBankCard(request.bankCardNo());
        String key = "withdraw:" + userId + ":" + requestNo;
        CommissionWithdraw existing = withdrawMapper.selectByIdempotentKey(key);
        if (existing != null) {
            return DistAssembler.toWithdrawVo(requireSameRequest(existing, userId, amount, bankAccountName, bankName,
                    cardMask), jsonMapper);
        }
        // 先锁账户行，再在锁内以非锁定当前读重查幂等键（绕过 MyBatis 一级缓存，读取最新已提交记录）：
        // 账户行锁已串行化同用户提交，不再锁提现单，消除与 pay/reject（先锁提现单再锁账户）的 AB-BA 锁序反转
        accountService.lockAccount(userId);
        existing = withdrawMapper.selectByIdempotentKeyFresh(key);
        if (existing != null) {
            return DistAssembler.toWithdrawVo(requireSameRequest(existing, userId, amount, bankAccountName, bankName,
                    cardMask), jsonMapper);
        }
        accountService.reserveWithdraw(userId, amount);
        long id = IdWorker.getId();
        CommissionWithdraw w = new CommissionWithdraw();
        w.setId(id);
        w.setWithdrawNo("WD" + id);
        w.setUserId(userId);
        w.setAmount(amount);
        w.setBankAccountName(bankAccountName);
        w.setBankName(bankName);
        w.setBankCardNo(cardMask);
        w.setStatus(WithdrawStatus.PENDING_REVIEW.name());
        w.setRequestNo(requestNo);
        w.setIdempotentKey(key);
        w.setVersion(0);
        try {
            withdrawMapper.insert(w);
        } catch (DuplicateKeyException e) {
            // 并发同 requestNo 唯一键冲突：释放本次刚冻结的金额，再按幂等记录校验返回
            accountService.releaseWithdraw(userId, amount);
            CommissionWithdraw duplicate = withdrawMapper.selectByIdempotentKey(key);
            if (duplicate != null) {
                return DistAssembler.toWithdrawVo(requireSameRequest(duplicate, userId, amount, bankAccountName,
                        bankName, cardMask), jsonMapper);
            }
            throw new BizException(DistErrorCode.WITHDRAW_STATUS_INVALID, "提现请求重复提交");
        }
        return DistAssembler.toWithdrawVo(withdrawMapper.selectById(id), jsonMapper);
    }

    private static CommissionWithdraw requireSameRequest(CommissionWithdraw existing, Long userId, BigDecimal amount,
                                                         String bankAccountName, String bankName, String cardMask) {
        if (!userId.equals(existing.getUserId()) || existing.getAmount().compareTo(amount) != 0
                || !bankAccountName.equals(existing.getBankAccountName())
                || !bankName.equals(existing.getBankName())
                || !cardMask.equals(existing.getBankCardNo())) {
            throw new BizException(DistErrorCode.WITHDRAW_STATUS_INVALID, "提现请求号已用于其他申请");
        }
        return existing;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WithdrawVo reject(Long withdrawId, WithdrawRejectRequest request, Long operatorId) {
        String reason = request == null || request.reason() == null ? "" : request.reason().trim();
        if (reason.isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "驳回原因必填");
        }
        CommissionWithdraw w = withdrawId == null ? null : withdrawMapper.selectByIdForUpdate(withdrawId);
        if (w == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "提现申请不存在");
        }
        if (WithdrawStatus.REJECTED.name().equals(w.getStatus())) {
            return DistAssembler.toWithdrawVo(w, jsonMapper);
        }
        if (!WithdrawStatus.PENDING_REVIEW.name().equals(w.getStatus())) {
            throw new BizException(DistErrorCode.WITHDRAW_STATUS_INVALID);
        }
        accountService.releaseWithdraw(w.getUserId(), scale(w.getAmount()));
        int affected = withdrawMapper.casReject(w.getId(), w.getVersion(), operatorId, LocalDateTime.now(), reason);
        if (affected != 1) {
            throw new BizException(DistErrorCode.WITHDRAW_STATUS_INVALID);
        }
        return DistAssembler.toWithdrawVo(withdrawMapper.selectById(w.getId()), jsonMapper);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WithdrawVo pay(Long withdrawId, WithdrawPayRequest request, Long operatorId) {
        String receiptUrl = request == null ? null : trimToNull(request.receiptUrl());
        String payoutVoucherNo = request == null ? null : trimToNull(request.payoutVoucherNo());
        String remark = request == null ? null : trimToNull(request.remark());
        if (receiptUrl == null && payoutVoucherNo == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "银行打款凭证号或回单图至少提供一项");
        }
        CommissionWithdraw w = withdrawId == null ? null : withdrawMapper.selectByIdForUpdate(withdrawId);
        if (w == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "提现申请不存在");
        }
        if (WithdrawStatus.PAID.name().equals(w.getStatus())) {
            return DistAssembler.toWithdrawVo(w, jsonMapper);
        }
        if (!WithdrawStatus.PENDING_REVIEW.name().equals(w.getStatus())) {
            throw new BizException(DistErrorCode.WITHDRAW_STATUS_INVALID);
        }
        // 统一锁顺序：提现单 -> 佣金流水 -> 账户（与退货追回“流水 -> 账户”一致，避免死锁）
        List<DistCommissionLedger> available = ledgerMapper.selectAvailableEarnByUserForUpdate(w.getUserId());
        // 强风控：存在在途退货（PENDING/APPROVED/GOODS_RECEIVED）或未完结 LOCKED_CLAWBACK 一律拦截打款
        if (ledgerMapper.countLockedClawbackByUser(w.getUserId()) > 0
                || ledgerMapper.countInflightReturnsForUser(w.getUserId()) > 0) {
            throw new BizException(DistErrorCode.CLAWBACK_PENDING);
        }
        accountService.payReservedWithdraw(w.getUserId(), scale(w.getAmount()));
        String payoutKey = "commission:payout:" + w.getId();
        if (ledgerMapper.selectByIdempotentKey(payoutKey) == null) {
            DistCommissionLedger payout = new DistCommissionLedger();
            payout.setId(IdWorker.getId());
            payout.setUserId(w.getUserId());
            payout.setEntryType(CommissionLedgerType.PAYOUT.name());
            payout.setBaseAmount(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            payout.setCommissionAmount(scale(w.getAmount()).negate());
            payout.setClawbackPolicy(CommissionClawbackPolicy.PROPORTIONAL.name());
            payout.setStatus(CommissionLedgerStatus.PAID.name());
            payout.setWithdrawId(w.getId());
            payout.setRemark("提现打款支出");
            payout.setIdempotentKey(payoutKey);
            ledgerMapper.insert(payout);
        }
        List<Long> marked = new ArrayList<>();
        BigDecimal remaining = scale(w.getAmount());
        for (DistCommissionLedger earn : available) {
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                break;
            }
            if (ledgerMapper.casAvailableToWithdrawn(earn.getId()) == 1) {
                marked.add(earn.getId());
                remaining = remaining.subtract(scale(earn.getCommissionAmount()));
            }
        }
        String ledgerIdsJson = marked.isEmpty() ? null : jsonMapper.writeValueAsString(marked);
        int affected = withdrawMapper.casPaid(w.getId(), w.getVersion(), operatorId, LocalDateTime.now(),
                remark, receiptUrl, payoutVoucherNo, ledgerIdsJson);
        if (affected != 1) {
            throw new BizException(DistErrorCode.WITHDRAW_STATUS_INVALID);
        }
        return DistAssembler.toWithdrawVo(withdrawMapper.selectById(w.getId()), jsonMapper);
    }

    public List<WithdrawVo> listAdmin(String status, Long userId) {
        LambdaQueryWrapper<CommissionWithdraw> wrapper = new LambdaQueryWrapper<CommissionWithdraw>()
                .orderByDesc(CommissionWithdraw::getId);
        if (status != null && !status.isBlank()) {
            wrapper.eq(CommissionWithdraw::getStatus, status.trim());
        }
        if (userId != null) {
            wrapper.eq(CommissionWithdraw::getUserId, userId);
        }
        return withdrawMapper.selectList(wrapper).stream()
                .map(w -> DistAssembler.toWithdrawVo(w, jsonMapper)).toList();
    }

    private static String maskBankCard(String cardNo) {
        String digits = cardNo == null ? "" : cardNo.trim().replaceAll("\\s", "");
        if (digits.length() <= 4) {
            return "****";
        }
        if (digits.length() <= 8) {
            return digits.substring(0, 2) + "****" + digits.substring(digits.length() - 2);
        }
        return digits.substring(0, 4) + "********" + digits.substring(digits.length() - 4);
    }

    private static BigDecimal scale(BigDecimal value) {
        return value == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : value.setScale(2, RoundingMode.HALF_UP);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
