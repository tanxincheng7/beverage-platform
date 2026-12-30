package com.beverage.platform.payment.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.enums.OfflineVerifyStatus;
import com.beverage.platform.common.enums.OrderStatus;
import com.beverage.platform.common.enums.PaymentBizType;
import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.enums.PaymentStatus;
import com.beverage.platform.common.enums.SettlementType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.StoreContextProvider;
import com.beverage.platform.order.error.OrderErrorCode;
import com.beverage.platform.order.facade.OrderPaymentFacade;
import com.beverage.platform.order.facade.OrderPaymentSnapshot;
import com.beverage.platform.payment.dto.OfflineApproveRequest;
import com.beverage.platform.payment.dto.OfflineRejectRequest;
import com.beverage.platform.payment.dto.OfflineTransferRequest;
import com.beverage.platform.payment.dto.PaymentRecordVo;
import com.beverage.platform.payment.entity.PaymentRecord;
import com.beverage.platform.payment.error.PaymentErrorCode;
import com.beverage.platform.payment.mapper.PaymentRecordMapper;
import com.beverage.platform.payment.support.PaymentAmounts;

import tools.jackson.databind.json.JsonMapper;

/**
 * 线下对公转账回单审核（纯 DB 事务，无远程调用）：
 * 门店提交回单 → WAIT_VERIFY；财务 approve → VERIFIED/SUCCESS + 订单 PAID_WAIT_PICK；
 * 财务 reject → REJECTED/FAILED + 订单 offline_verify_status=REJECTED（可重新提交回单或改用线上支付）。
 */
@Service
public class OfflineTransferService {

    private final StoreContextProvider storeContextProvider;
    private final OrderPaymentFacade orderPaymentFacade;
    private final PaymentRecordMapper paymentRecordMapper;
    private final JsonMapper jsonMapper;

    public OfflineTransferService(StoreContextProvider storeContextProvider, OrderPaymentFacade orderPaymentFacade,
                                  PaymentRecordMapper paymentRecordMapper, JsonMapper jsonMapper) {
        this.storeContextProvider = storeContextProvider;
        this.orderPaymentFacade = orderPaymentFacade;
        this.paymentRecordMapper = paymentRecordMapper;
        this.jsonMapper = jsonMapper;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PaymentRecordVo submitOfflineTransfer(OfflineTransferRequest request) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        // 锁定订单行：与线上支付发起/回调入账串行化，防止线上线下双渠道同时产生 PAYING 支付单
        OrderPaymentSnapshot snap = orderPaymentFacade.lockOrderForPayment(request.orderId());
        if (!Objects.equals(snap.storeId(), ctx.currentStoreId())) {
            throw new BizException(OrderErrorCode.ACCESS_DENIED);
        }
        if (!SettlementType.CASH.name().equals(snap.settlementType())
                || !OrderStatus.WAIT_PAY.name().equals(snap.status())) {
            throw new BizException(PaymentErrorCode.STATUS_INVALID);
        }
        if (!PaymentChannel.OFFLINE_TRANSFER.name().equals(snap.payChannel())) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "当前订单支付渠道非线下对公转账");
        }
        PaymentRecord activeOnline = paymentRecordMapper.selectActivePayingByOrder(snap.orderId());
        if (activeOnline != null && !PaymentChannel.OFFLINE_TRANSFER.name().equals(activeOnline.getChannel())) {
            throw new BizException(PaymentErrorCode.STATUS_INVALID, "订单存在进行中的线上支付单，请先完成后再提交对公回单");
        }
        String receiptJson = jsonMapper.writeValueAsString(request.receiptUrls());
        String payerName = trimToNull(request.payerAccountName());
        String payerNoMask = maskAccount(request.payerAccountNo());
        String bankRemark = trimToNull(request.bankRemark());
        PaymentRecord latest = paymentRecordMapper.selectLatestByOrderAndChannel(request.orderId(),
                PaymentChannel.OFFLINE_TRANSFER.name());
        PaymentRecord target;
        if (latest == null) {
            PaymentRecord record = new PaymentRecord();
            record.setPaymentNo("PAY" + IdWorker.getId());
            record.setOrderId(snap.orderId());
            record.setOrderNo(snap.orderNo());
            record.setStoreId(snap.storeId());
            record.setBizType(PaymentBizType.ORDER.name());
            record.setChannel(PaymentChannel.OFFLINE_TRANSFER.name());
            record.setAmount(PaymentAmounts.scale(snap.totalAmount()));
            record.setStatus(PaymentStatus.PAYING.name());
            record.setOutTradeNo(record.getPaymentNo());
            record.setOfflineVerifyStatus(OfflineVerifyStatus.WAIT_VERIFY.name());
            record.setReceiptUrls(receiptJson);
            record.setPayerAccountName(payerName);
            record.setPayerAccountNoMask(payerNoMask);
            record.setPaidOfflineTime(request.paidOfflineTime());
            record.setBankRemark(bankRemark);
            record.setRefundedAmount(PaymentAmounts.scale(BigDecimal.ZERO));
            record.setIdempotentKey("pay:" + snap.orderNo() + ":" + PaymentChannel.OFFLINE_TRANSFER.name() + ":1");
            try {
                paymentRecordMapper.insert(record);
            } catch (DuplicateKeyException e) {
                // 并发重复提交：唯一幂等键兜底，按待核销重复提交返回 PAY_409_005
                throw new BizException(PaymentErrorCode.OFFLINE_VOUCHER_LOCKED, "对公转账回单已提交，请勿重复提交");
            }
            target = paymentRecordMapper.selectById(record.getId());
        } else if (OfflineVerifyStatus.REJECTED.name().equals(latest.getOfflineVerifyStatus())
                && PaymentStatus.FAILED.name().equals(latest.getStatus())) {
            int affected = paymentRecordMapper.casResubmitOffline(latest.getId(), receiptJson, payerName,
                    payerNoMask, request.paidOfflineTime(), bankRemark);
            if (affected != 1) {
                throw new BizException(PaymentErrorCode.OFFLINE_VOUCHER_LOCKED);
            }
            target = paymentRecordMapper.selectById(latest.getId());
        } else if (OfflineVerifyStatus.WAIT_VERIFY.name().equals(latest.getOfflineVerifyStatus())) {
            throw new BizException(PaymentErrorCode.OFFLINE_VOUCHER_LOCKED, "对公转账回单已在待核销状态，请勿重复提交");
        } else if (OfflineVerifyStatus.VERIFIED.name().equals(latest.getOfflineVerifyStatus())
                || PaymentStatus.SUCCESS.name().equals(latest.getStatus())) {
            throw new BizException(PaymentErrorCode.OFFLINE_VOUCHER_LOCKED);
        } else {
            throw new BizException(PaymentErrorCode.STATUS_INVALID);
        }
        orderPaymentFacade.markOfflineVerifying(snap.orderId());
        return PaymentRecordVo.from(target, jsonMapper);
    }

    @Transactional
    public PaymentRecordVo approve(Long paymentRecordId, OfflineApproveRequest request, Long operatorId) {
        PaymentRecord record = requireOfflineRecord(paymentRecordId);
        if (OfflineVerifyStatus.VERIFIED.name().equals(record.getOfflineVerifyStatus())
                && PaymentStatus.SUCCESS.name().equals(record.getStatus())) {
            // 重复审批幂等：直接返回当前记录（不重复更新 verify_time，不重复调用订单回写）
            return PaymentRecordVo.from(record, jsonMapper);
        }
        if (OfflineVerifyStatus.REJECTED.name().equals(record.getOfflineVerifyStatus())
                || PaymentStatus.FAILED.name().equals(record.getStatus())
                || !OfflineVerifyStatus.WAIT_VERIFY.name().equals(record.getOfflineVerifyStatus())
                || !PaymentStatus.PAYING.name().equals(record.getStatus())) {
            throw new BizException(PaymentErrorCode.OFFLINE_VOUCHER_LOCKED);
        }
        LocalDateTime now = LocalDateTime.now();
        String remark = request == null ? null : trimToNull(request.remark());
        int affected = paymentRecordMapper.casOfflineApprove(record.getId(), operatorId, now, remark);
        if (affected != 1) {
            throw new BizException(PaymentErrorCode.OFFLINE_VOUCHER_LOCKED);
        }
        orderPaymentFacade.markOfflineVerified(record.getOrderId(), operatorId);
        return PaymentRecordVo.from(paymentRecordMapper.selectById(record.getId()), jsonMapper);
    }

    @Transactional
    public PaymentRecordVo reject(Long paymentRecordId, OfflineRejectRequest request, Long operatorId) {
        String remark = request == null || request.remark() == null ? "" : request.remark().trim();
        if (remark.isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "驳回原因必填");
        }
        PaymentRecord record = requireOfflineRecord(paymentRecordId);
        if (!OfflineVerifyStatus.WAIT_VERIFY.name().equals(record.getOfflineVerifyStatus())
                || !PaymentStatus.PAYING.name().equals(record.getStatus())) {
            throw new BizException(PaymentErrorCode.OFFLINE_VOUCHER_LOCKED);
        }
        LocalDateTime now = LocalDateTime.now();
        int affected = paymentRecordMapper.casOfflineReject(record.getId(), operatorId, now, remark);
        if (affected != 1) {
            throw new BizException(PaymentErrorCode.OFFLINE_VOUCHER_LOCKED);
        }
        orderPaymentFacade.markOfflineRejected(record.getOrderId());
        return PaymentRecordVo.from(paymentRecordMapper.selectById(record.getId()), jsonMapper);
    }

    private PaymentRecord requireOfflineRecord(Long paymentRecordId) {
        PaymentRecord record = paymentRecordId == null ? null : paymentRecordMapper.selectById(paymentRecordId);
        if (record == null) {
            throw new BizException(PaymentErrorCode.RECORD_NOT_FOUND);
        }
        if (!PaymentChannel.OFFLINE_TRANSFER.name().equals(record.getChannel())) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "仅线下对公转账支付单支持回单审核");
        }
        return record;
    }

    private static String maskAccount(String accountNo) {
        if (accountNo == null) {
            return null;
        }
        String trimmed = accountNo.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() <= 4) {
            return "****";
        }
        if (trimmed.length() <= 8) {
            return trimmed.substring(0, 2) + "****" + trimmed.substring(trimmed.length() - 2);
        }
        return trimmed.substring(0, 4) + "********" + trimmed.substring(trimmed.length() - 4);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
