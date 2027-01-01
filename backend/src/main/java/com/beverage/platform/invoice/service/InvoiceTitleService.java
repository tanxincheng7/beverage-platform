package com.beverage.platform.invoice.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.InvoiceTitleType;
import com.beverage.platform.common.exception.AuthErrorCode;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.invoice.dto.InvoiceTitleRequest;
import com.beverage.platform.invoice.dto.InvoiceTitleVo;
import com.beverage.platform.invoice.entity.InvoiceTitle;
import com.beverage.platform.invoice.error.InvoiceErrorCode;
import com.beverage.platform.invoice.mapper.InvoiceRequestMapper;
import com.beverage.platform.invoice.mapper.InvoiceTitleMapper;

/**
 * 发票抬头 CRUD：门店维度隔离（storeId 取服务端门店上下文），跨门店 IDOR 一律 403 AUTH_403_001。
 */
@Service
public class InvoiceTitleService {

    private final InvoiceTitleMapper titleMapper;
    private final InvoiceRequestMapper requestMapper;

    public InvoiceTitleService(InvoiceTitleMapper titleMapper, InvoiceRequestMapper requestMapper) {
        this.titleMapper = titleMapper;
        this.requestMapper = requestMapper;
    }

    public List<InvoiceTitleVo> list(Long storeId) {
        return titleMapper.selectList(new LambdaQueryWrapper<InvoiceTitle>()
                        .eq(InvoiceTitle::getStoreId, storeId)
                        .orderByDesc(InvoiceTitle::getIsDefault)
                        .orderByDesc(InvoiceTitle::getId))
                .stream().map(InvoiceTitleVo::from).toList();
    }

    @Transactional
    public InvoiceTitleVo create(Long userId, Long storeId, InvoiceTitleRequest request) {
        InvoiceTitle t = new InvoiceTitle();
        applyAndValidate(t, request);
        t.setId(IdWorker.getId());
        t.setUserId(userId);
        t.setStoreId(storeId);
        t.setStatus(1);
        t.setCreateBy(userId);
        t.setUpdateBy(userId);
        titleMapper.insert(t);
        if (Integer.valueOf(1).equals(t.getIsDefault())) {
            clearOtherDefaults(storeId, t.getId());
        }
        return InvoiceTitleVo.from(titleMapper.selectById(t.getId()));
    }

    @Transactional
    public InvoiceTitleVo update(Long userId, Long storeId, Long id, InvoiceTitleRequest request) {
        InvoiceTitle existing = requireOwned(storeId, id);
        ensureNotReferencedByActiveRequest(existing.getId(), "修改");
        InvoiceTitle t = new InvoiceTitle();
        applyAndValidate(t, request);
        LambdaUpdateWrapper<InvoiceTitle> wrapper = new LambdaUpdateWrapper<InvoiceTitle>()
                .eq(InvoiceTitle::getId, existing.getId())
                .eq(InvoiceTitle::getStoreId, storeId)
                .set(InvoiceTitle::getTitleType, t.getTitleType())
                .set(InvoiceTitle::getTitleName, t.getTitleName())
                .set(InvoiceTitle::getTaxNo, t.getTaxNo())
                .set(InvoiceTitle::getBankName, t.getBankName())
                .set(InvoiceTitle::getBankAccount, t.getBankAccount())
                .set(InvoiceTitle::getAddress, t.getAddress())
                .set(InvoiceTitle::getPhone, t.getPhone())
                .set(InvoiceTitle::getEmail, t.getEmail())
                .set(InvoiceTitle::getIsDefault, t.getIsDefault())
                .set(InvoiceTitle::getUpdateBy, userId);
        titleMapper.update(null, wrapper);
        if (Integer.valueOf(1).equals(t.getIsDefault())) {
            clearOtherDefaults(storeId, existing.getId());
        }
        return InvoiceTitleVo.from(titleMapper.selectById(existing.getId()));
    }

    @Transactional
    public boolean delete(Long storeId, Long id) {
        InvoiceTitle existing = requireOwned(storeId, id);
        ensureNotReferencedByActiveRequest(existing.getId(), "删除");
        return titleMapper.deleteById(existing.getId()) == 1;
    }

    /** 存在开票中（SUBMITTED/PROCESSING）申请引用该抬头时禁止修改/删除，避免票面与申请依据不一致 */
    private void ensureNotReferencedByActiveRequest(Long titleId, String action) {
        if (requestMapper.countActiveByTitleId(titleId) > 0) {
            throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID,
                    "存在开票中申请，暂不可" + action + "抬头");
        }
    }

    private InvoiceTitle requireOwned(Long storeId, Long id) {
        InvoiceTitle existing = id == null ? null : titleMapper.selectById(id);
        if (existing == null) {
            throw new BizException(InvoiceErrorCode.TITLE_NOT_FOUND);
        }
        if (!storeId.equals(existing.getStoreId())) {
            throw new BizException(AuthErrorCode.NO_PERMISSION, "无权访问其他门店发票抬头");
        }
        return existing;
    }

    private void clearOtherDefaults(Long storeId, Long keepId) {
        titleMapper.update(null, new LambdaUpdateWrapper<InvoiceTitle>()
                .eq(InvoiceTitle::getStoreId, storeId)
                .ne(InvoiceTitle::getId, keepId)
                .eq(InvoiceTitle::getIsDefault, 1)
                .set(InvoiceTitle::getIsDefault, 0));
    }

    private void applyAndValidate(InvoiceTitle t, InvoiceTitleRequest request) {
        if (request == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "抬头参数不能为空");
        }
        InvoiceTitleType titleTypeEnum;
        try {
            titleTypeEnum = InvoiceTitleType.valueOf(request.titleType() == null ? ""
                    : request.titleType().trim().toUpperCase());
        } catch (RuntimeException e) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "titleType 仅支持 ENTERPRISE/PERSONAL");
        }
        String titleType = titleTypeEnum.name();
        String titleName = trimToNull(request.titleName());
        if (titleName == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "titleName 不能为空");
        }
        String taxNo = trimToNull(request.taxNo());
        if (InvoiceTitleType.ENTERPRISE.name().equals(titleType)) {
            if (taxNo == null || !taxNo.matches("[0-9A-Za-z]{15,20}")) {
                throw new BizException(InvoiceErrorCode.TITLE_OR_AMOUNT_INVALID, "企业抬头税号必填且需为 15~20 位字母数字");
            }
        }
        int isDefault = request.isDefault() == null ? 0 : request.isDefault();
        if (isDefault != 0 && isDefault != 1) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "isDefault 仅支持 0/1");
        }
        t.setTitleType(titleType);
        t.setTitleName(titleName);
        t.setTaxNo(taxNo);
        t.setBankName(trimToNull(request.bankName()));
        t.setBankAccount(trimToNull(request.bankAccount()));
        t.setAddress(trimToNull(request.address()));
        t.setPhone(trimToNull(request.phone()));
        t.setEmail(trimToNull(request.email()));
        t.setIsDefault(isDefault);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
