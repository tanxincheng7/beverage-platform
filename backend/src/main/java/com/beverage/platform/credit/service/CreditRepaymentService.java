package com.beverage.platform.credit.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.enums.CreditRepaymentStatus;
import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.enums.StoreMemberRole;
import com.beverage.platform.common.exception.AuthErrorCode;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.StoreContextProvider;
import com.beverage.platform.credit.assembler.CreditAssembler;
import com.beverage.platform.credit.dto.ApproveRepaymentRequest;
import com.beverage.platform.credit.dto.CreditRepaymentVo;
import com.beverage.platform.credit.dto.OfflineRepaymentRequest;
import com.beverage.platform.credit.dto.OnlineRepaymentRequest;
import com.beverage.platform.credit.dto.OnlineRepaymentVo;
import com.beverage.platform.credit.dto.RejectRepaymentRequest;
import com.beverage.platform.credit.entity.CreditRepayment;
import com.beverage.platform.credit.error.CreditErrorCode;
import com.beverage.platform.credit.mapper.CreditRepaymentMapper;
import com.beverage.platform.credit.support.CreditAmounts;
import com.beverage.platform.payment.facade.CreditRepayPaymentCommand;
import com.beverage.platform.payment.facade.CreditRepayPaymentFacade;
import com.beverage.platform.payment.facade.CreditRepayPaymentResult;

import tools.jackson.databind.json.JsonMapper;

/**
 * 还款编排（非事务外层）：线下回单提交、线上还款发起（短事务落还款单 → 事务外调用 payment 网关 →
 * 短事务回填 payment_id）、财务审核/驳回、门店与后台查询。严禁在本类事务内发起 HTTP。
 */
@Service
public class CreditRepaymentService {

    private final StoreContextProvider storeContextProvider;
    private final CreditRepaymentPrepareService prepareService;
    private final CreditRepaymentTxService txService;
    private final CreditRepayPaymentFacade creditRepayPaymentFacade;
    private final CreditRepaymentMapper creditRepaymentMapper;
    private final JsonMapper jsonMapper;

    public CreditRepaymentService(StoreContextProvider storeContextProvider,
                                  CreditRepaymentPrepareService prepareService,
                                  CreditRepaymentTxService txService,
                                  CreditRepayPaymentFacade creditRepayPaymentFacade,
                                  CreditRepaymentMapper creditRepaymentMapper, JsonMapper jsonMapper) {
        this.storeContextProvider = storeContextProvider;
        this.prepareService = prepareService;
        this.txService = txService;
        this.creditRepayPaymentFacade = creditRepayPaymentFacade;
        this.creditRepaymentMapper = creditRepaymentMapper;
        this.jsonMapper = jsonMapper;
    }

    public CreditRepaymentVo submitOffline(OfflineRepaymentRequest request) {
        StoreContext ctx = requireOwnerContext();
        BigDecimal amount = CreditAmounts.requirePositive(request.amount(), "还款金额必须大于 0");
        String requestNo = request.requestNo().trim();
        String receiptJson = jsonMapper.writeValueAsString(request.receiptUrls());
        CreditRepayment repayment = prepareService.prepareOffline(ctx.currentStoreId(), amount, requestNo,
                receiptJson, trimToNull(request.remark()));
        return CreditAssembler.toVo(repayment, jsonMapper);
    }

    public OnlineRepaymentVo createOnline(OnlineRepaymentRequest request) {
        StoreContext ctx = requireOwnerContext();
        BigDecimal amount = CreditAmounts.requirePositive(request.amount(), "还款金额必须大于 0");
        String channel = request.channel().trim();
        if (!isOnlineRepayChannel(channel)) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "不支持的还款渠道");
        }
        String requestNo = request.requestNo().trim();
        CreditRepayment repayment = prepareService.prepareOnline(ctx.currentStoreId(), amount, channel, requestNo);
        String status = repayment.getStatus();
        if (CreditRepaymentStatus.SUCCESS.name().equals(status)) {
            return new OnlineRepaymentVo(repayment.getId(), repayment.getRepaymentNo(), repayment.getChannel(),
                    CreditAmounts.scale(repayment.getAmount()), repayment.getStatus(), repayment.getPaymentId(),
                    null, null, Map.of());
        }
        if (!CreditRepaymentStatus.PENDING.name().equals(status)) {
            throw new BizException(CreditErrorCode.BILL_STATUS_INVALID, "还款单状态不允许发起支付");
        }
        CreditRepayPaymentResult payment = creditRepayPaymentFacade.createPayment(new CreditRepayPaymentCommand(
                repayment.getId(), repayment.getRepaymentNo(), ctx.currentStoreId(),
                CreditAmounts.scale(repayment.getAmount()), repayment.getChannel(), request.openid()));
        prepareService.linkPayment(repayment.getId(), payment.paymentId(), repayment.getChannel());
        return new OnlineRepaymentVo(repayment.getId(), repayment.getRepaymentNo(), payment.channel(),
                payment.amount(), CreditRepaymentStatus.PENDING.name(), payment.paymentId(), payment.paymentNo(), payment.prepayId(),
                payment.payParams() == null ? Map.of() : payment.payParams());
    }

    public CreditRepaymentVo approveOffline(Long repaymentId, ApproveRepaymentRequest request, Long operatorId) {
        CreditRepayment repayment = txService.approveOffline(repaymentId,
                request == null ? null : trimToNull(request.remark()),
                request == null ? null : request.allocations(), operatorId);
        return CreditAssembler.toVo(repayment, jsonMapper);
    }

    public CreditRepaymentVo rejectOffline(Long repaymentId, RejectRepaymentRequest request, Long operatorId) {
        CreditRepayment repayment = txService.rejectOffline(repaymentId,
                request == null ? null : request.reason(), operatorId);
        return CreditAssembler.toVo(repayment, jsonMapper);
    }

    public List<CreditRepaymentVo> listStore(String status) {
        StoreContext ctx = requireOwnerContext();
        LambdaQueryWrapper<CreditRepayment> wrapper = new LambdaQueryWrapper<CreditRepayment>()
                .eq(CreditRepayment::getStoreId, ctx.currentStoreId())
                .orderByDesc(CreditRepayment::getId);
        if (status != null && !status.isBlank()) {
            wrapper.eq(CreditRepayment::getStatus, status.trim());
        }
        return creditRepaymentMapper.selectList(wrapper).stream()
                .map(r -> CreditAssembler.toVo(r, jsonMapper)).toList();
    }

    public CreditRepaymentVo getStore(Long repaymentId) {
        StoreContext ctx = requireOwnerContext();
        CreditRepayment repayment = repaymentId == null ? null : creditRepaymentMapper.selectById(repaymentId);
        if (repayment == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "还款单不存在");
        }
        if (!ctx.currentStoreId().equals(repayment.getStoreId())) {
            throw new BizException(AuthErrorCode.NO_PERMISSION);
        }
        return CreditAssembler.toVo(repayment, jsonMapper);
    }

    public List<CreditRepaymentVo> listAdmin(Long storeId, String status, String channel) {
        LambdaQueryWrapper<CreditRepayment> wrapper = new LambdaQueryWrapper<CreditRepayment>()
                .orderByDesc(CreditRepayment::getId);
        if (storeId != null) {
            wrapper.eq(CreditRepayment::getStoreId, storeId);
        }
        if (status != null && !status.isBlank()) {
            wrapper.eq(CreditRepayment::getStatus, status.trim());
        }
        if (channel != null && !channel.isBlank()) {
            wrapper.eq(CreditRepayment::getChannel, channel.trim());
        }
        return creditRepaymentMapper.selectList(wrapper).stream()
                .map(r -> CreditAssembler.toVo(r, jsonMapper)).toList();
    }

    private StoreContext requireOwnerContext() {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        if (!StoreMemberRole.OWNER.name().equals(ctx.memberRole())) {
            throw new BizException(AuthErrorCode.OWNER_ONLY);
        }
        return ctx;
    }

    private static boolean isOnlineRepayChannel(String channel) {
        return PaymentChannel.WECHAT_JSAPI.name().equals(channel)
                || PaymentChannel.WECHAT_APP.name().equals(channel)
                || PaymentChannel.ALIPAY_APP.name().equals(channel);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
