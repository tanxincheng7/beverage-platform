package com.beverage.platform.credit.service;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.beverage.platform.common.api.PageResultVo;
import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.enums.CreditLedgerBizType;
import com.beverage.platform.common.enums.PrepayLedgerBizType;
import com.beverage.platform.common.enums.StoreMemberRole;
import com.beverage.platform.common.exception.AuthErrorCode;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.StoreContextProvider;
import com.beverage.platform.common.util.PageUtils;
import com.beverage.platform.credit.assembler.CreditAssembler;
import com.beverage.platform.credit.dto.CreditAccountVo;
import com.beverage.platform.credit.dto.CreditBillDetailVo;
import com.beverage.platform.credit.dto.CreditBillVo;
import com.beverage.platform.credit.dto.CreditLedgerVo;
import com.beverage.platform.credit.dto.PrepayAccountVo;
import com.beverage.platform.credit.dto.PrepayLedgerVo;
import com.beverage.platform.credit.entity.CreditAccount;
import com.beverage.platform.credit.entity.CreditBill;
import com.beverage.platform.credit.entity.CreditLedger;
import com.beverage.platform.credit.entity.PrepayAccount;
import com.beverage.platform.credit.entity.PrepayLedger;
import com.beverage.platform.credit.error.CreditErrorCode;
import com.beverage.platform.credit.mapper.CreditAccountMapper;
import com.beverage.platform.credit.mapper.CreditBillMapper;
import com.beverage.platform.credit.mapper.CreditBillOrderMapper;
import com.beverage.platform.credit.mapper.CreditLedgerMapper;
import com.beverage.platform.credit.mapper.PrepayAccountMapper;
import com.beverage.platform.credit.mapper.PrepayLedgerMapper;
import com.beverage.platform.credit.support.CreditAmounts;

/** 门店端/后台只读查询服务（门店归属一律取 StoreContext，按 ID 查询校验归属防 IDOR）。 */
@Service
public class CreditQueryService {

    private final StoreContextProvider storeContextProvider;
    private final CreditAccountMapper creditAccountMapper;
    private final CreditBillMapper creditBillMapper;
    private final CreditBillOrderMapper creditBillOrderMapper;
    private final CreditLedgerMapper creditLedgerMapper;
    private final PrepayAccountMapper prepayAccountMapper;
    private final PrepayLedgerMapper prepayLedgerMapper;
    private final PrepayService prepayService;

    public CreditQueryService(StoreContextProvider storeContextProvider, CreditAccountMapper creditAccountMapper,
                              CreditBillMapper creditBillMapper, CreditBillOrderMapper creditBillOrderMapper,
                              CreditLedgerMapper creditLedgerMapper, PrepayAccountMapper prepayAccountMapper,
                              PrepayLedgerMapper prepayLedgerMapper, PrepayService prepayService) {
        this.storeContextProvider = storeContextProvider;
        this.creditAccountMapper = creditAccountMapper;
        this.creditBillMapper = creditBillMapper;
        this.creditBillOrderMapper = creditBillOrderMapper;
        this.creditLedgerMapper = creditLedgerMapper;
        this.prepayAccountMapper = prepayAccountMapper;
        this.prepayLedgerMapper = prepayLedgerMapper;
        this.prepayService = prepayService;
    }

    public CreditAccountVo getStoreAccount() {
        StoreContext ctx = requireOwnerContext();
        CreditAccount account = creditAccountMapper.selectByStoreId(ctx.currentStoreId());
        if (account == null) {
            throw new BizException(CreditErrorCode.ACCOUNT_NOT_FOUND);
        }
        return CreditAssembler.toVo(account);
    }

    public List<CreditBillVo> listStoreBills(String status) {
        StoreContext ctx = requireOwnerContext();
        LambdaQueryWrapper<CreditBill> wrapper = new LambdaQueryWrapper<CreditBill>()
                .eq(CreditBill::getStoreId, ctx.currentStoreId())
                .orderByAsc(CreditBill::getDueDate)
                .orderByAsc(CreditBill::getId);
        if (status != null && !status.isBlank()) {
            wrapper.eq(CreditBill::getStatus, status.trim());
        }
        return creditBillMapper.selectList(wrapper).stream().map(CreditAssembler::toVo).toList();
    }

    public CreditBillDetailVo getStoreBill(Long billId) {
        StoreContext ctx = requireOwnerContext();
        CreditBill bill = billId == null ? null : creditBillMapper.selectById(billId);
        if (bill == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "账单不存在");
        }
        if (!ctx.currentStoreId().equals(bill.getStoreId())) {
            throw new BizException(AuthErrorCode.NO_PERMISSION);
        }
        return CreditAssembler.toDetailVo(bill, creditBillOrderMapper.selectByBillId(bill.getId()));
    }

    public List<CreditLedgerVo> listStoreLedger() {
        StoreContext ctx = requireOwnerContext();
        List<CreditLedger> ledgers = creditLedgerMapper.selectList(new LambdaQueryWrapper<CreditLedger>()
                .eq(CreditLedger::getStoreId, ctx.currentStoreId())
                .orderByDesc(CreditLedger::getId)
                .last("LIMIT 200"));
        return ledgers.stream().map(CreditAssembler::toVo).toList();
    }

    public PrepayAccountVo getStorePrepay() {
        StoreContext ctx = requireOwnerContext();
        PrepayAccount account = prepayAccountMapper.selectByStoreId(ctx.currentStoreId());
        if (account == null) {
            return new PrepayAccountVo(null, ctx.currentStoreId(), CreditAmounts.zero(), CreditAmounts.zero(),
                    CreditAmounts.zero(), 0, null);
        }
        return CreditAssembler.toVo(account);
    }

    public List<PrepayLedgerVo> listStorePrepayLedger() {
        StoreContext ctx = requireOwnerContext();
        return prepayService.listLedgerEntities(ctx.currentStoreId()).stream().map(CreditAssembler::toVo).toList();
    }

    public List<CreditBillVo> listAdminBills(Long storeId, String status) {
        LambdaQueryWrapper<CreditBill> wrapper = new LambdaQueryWrapper<CreditBill>()
                .orderByAsc(CreditBill::getDueDate)
                .orderByAsc(CreditBill::getId);
        if (storeId != null) {
            wrapper.eq(CreditBill::getStoreId, storeId);
        }
        if (status != null && !status.isBlank()) {
            wrapper.eq(CreditBill::getStatus, status.trim());
        }
        return creditBillMapper.selectList(wrapper).stream().map(CreditAssembler::toVo).toList();
    }

    public CreditBillDetailVo getAdminBill(Long billId) {
        CreditBill bill = billId == null ? null : creditBillMapper.selectById(billId);
        if (bill == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "账单不存在");
        }
        return CreditAssembler.toDetailVo(bill, creditBillOrderMapper.selectByBillId(bill.getId()));
    }

    /** 后台授信流水分页（只读，按 id 倒序） */
    public PageResultVo<CreditLedgerVo> pageAdminLedgers(Long storeId, String bizType, LocalDateTime startTime,
                                                         LocalDateTime endTime, Integer page, Integer size) {
        String bizTypeValue = parseEnum(CreditLedgerBizType.values(), bizType, "bizType");
        validateTimeRange(startTime, endTime);
        int p = PageUtils.normalizePage(page);
        int s = PageUtils.normalizeSize(size);
        LambdaQueryWrapper<CreditLedger> wrapper = new LambdaQueryWrapper<>();
        if (storeId != null) {
            wrapper.eq(CreditLedger::getStoreId, storeId);
        }
        if (bizTypeValue != null) {
            wrapper.eq(CreditLedger::getBizType, bizTypeValue);
        }
        if (startTime != null) {
            wrapper.ge(CreditLedger::getCreateTime, startTime);
        }
        if (endTime != null) {
            wrapper.le(CreditLedger::getCreateTime, endTime);
        }
        Long total = creditLedgerMapper.selectCount(wrapper);
        List<CreditLedger> rows = creditLedgerMapper.selectList(wrapper
                .orderByDesc(CreditLedger::getId)
                .last("LIMIT " + PageUtils.offset(p, s) + "," + s));
        return new PageResultVo<>(rows.stream().map(CreditAssembler::toVo).toList(),
                total == null ? 0 : total, p, s);
    }

    /** 后台预存款流水分页（只读，按 id 倒序） */
    public PageResultVo<PrepayLedgerVo> pageAdminPrepayLedgers(Long storeId, String bizType, LocalDateTime startTime,
                                                               LocalDateTime endTime, Integer page, Integer size) {
        String bizTypeValue = parseEnum(PrepayLedgerBizType.values(), bizType, "bizType");
        validateTimeRange(startTime, endTime);
        int p = PageUtils.normalizePage(page);
        int s = PageUtils.normalizeSize(size);
        LambdaQueryWrapper<PrepayLedger> wrapper = new LambdaQueryWrapper<>();
        if (storeId != null) {
            wrapper.eq(PrepayLedger::getStoreId, storeId);
        }
        if (bizTypeValue != null) {
            wrapper.eq(PrepayLedger::getBizType, bizTypeValue);
        }
        if (startTime != null) {
            wrapper.ge(PrepayLedger::getCreateTime, startTime);
        }
        if (endTime != null) {
            wrapper.le(PrepayLedger::getCreateTime, endTime);
        }
        Long total = prepayLedgerMapper.selectCount(wrapper);
        List<PrepayLedger> rows = prepayLedgerMapper.selectList(wrapper
                .orderByDesc(PrepayLedger::getId)
                .last("LIMIT " + PageUtils.offset(p, s) + "," + s));
        return new PageResultVo<>(rows.stream().map(CreditAssembler::toVo).toList(),
                total == null ? 0 : total, p, s);
    }

    private static void validateTimeRange(LocalDateTime startTime, LocalDateTime endTime) {
        if (startTime != null && endTime != null && startTime.isAfter(endTime)) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "开始时间不得晚于结束时间");
        }
    }

    private static <E extends Enum<E>> String parseEnum(E[] values, String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        for (E value : values) {
            if (value.name().equals(trimmed)) {
                return trimmed;
            }
        }
        throw new BizException(CommonErrorCode.BAD_REQUEST, field + " 不合法");
    }

    private StoreContext requireOwnerContext() {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        if (!StoreMemberRole.OWNER.name().equals(ctx.memberRole())) {
            throw new BizException(AuthErrorCode.OWNER_ONLY);
        }
        return ctx;
    }
}
