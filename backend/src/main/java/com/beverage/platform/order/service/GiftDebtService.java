package com.beverage.platform.order.service;

import java.math.BigDecimal;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.beverage.platform.common.enums.ReturnGiftDebtStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.order.dto.GiftDebtSettleRequest;
import com.beverage.platform.order.dto.GiftDebtVo;
import com.beverage.platform.order.entity.ReturnGiftDebt;
import com.beverage.platform.order.error.ReturnErrorCode;
import com.beverage.platform.order.mapper.ReturnGiftDebtMapper;

/** 后台赠品欠款管理（SUPER_ADMIN/FINANCE）：UNPAID -> PAID / OFFSET，留操作人/审计信息 */
@Service
public class GiftDebtService {

    private final ReturnGiftDebtMapper returnGiftDebtMapper;

    public GiftDebtService(ReturnGiftDebtMapper returnGiftDebtMapper) {
        this.returnGiftDebtMapper = returnGiftDebtMapper;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GiftDebtVo settle(Long id, GiftDebtSettleRequest request, Long operatorId) {
        ReturnGiftDebtStatus target;
        try {
            target = ReturnGiftDebtStatus.valueOf(request.status().trim());
        } catch (RuntimeException e) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "status 仅支持 PAID/OFFSET");
        }
        if (target != ReturnGiftDebtStatus.PAID && target != ReturnGiftDebtStatus.OFFSET) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "status 仅支持 PAID/OFFSET");
        }
        ReturnGiftDebt debt = id == null ? null : returnGiftDebtMapper.selectByIdForUpdate(id);
        if (debt == null) {
            throw new BizException(ReturnErrorCode.NOT_FOUND, "赠品欠款不存在");
        }
        if (target.name().equals(debt.getStatus())) {
            return GiftDebtVo.from(debt);
        }
        if (!ReturnGiftDebtStatus.UNPAID.name().equals(debt.getStatus())) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID);
        }
        BigDecimal paidAmount = OrderItemSupport.scale(debt.getDebtAmount() == null
                ? OrderItemSupport.zero() : debt.getDebtAmount());
        int affected = returnGiftDebtMapper.casSettle(debt.getId(), target.name(), paidAmount,
                trimToNull(request.offsetRef()), trimToNull(request.remark()), operatorId);
        if (affected != 1) {
            ReturnGiftDebt latest = returnGiftDebtMapper.selectByIdForUpdate(id);
            if (latest != null && target.name().equals(latest.getStatus())) {
                return GiftDebtVo.from(latest);
            }
            throw new BizException(ReturnErrorCode.STATUS_INVALID);
        }
        return GiftDebtVo.from(returnGiftDebtMapper.selectById(id));
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
