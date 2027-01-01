package com.beverage.platform.invoice.dto;

import java.time.LocalDateTime;

import com.beverage.platform.invoice.entity.InvoiceTitle;

/** 发票抬头视图 */
public record InvoiceTitleVo(
        Long id,
        Long storeId,
        Long userId,
        String titleType,
        String titleName,
        String taxNo,
        String bankName,
        String bankAccount,
        String address,
        String phone,
        String email,
        Integer isDefault,
        Integer status,
        LocalDateTime createTime,
        LocalDateTime updateTime) {

    public static InvoiceTitleVo from(InvoiceTitle t) {
        return new InvoiceTitleVo(t.getId(), t.getStoreId(), t.getUserId(), t.getTitleType(), t.getTitleName(),
                t.getTaxNo(), t.getBankName(), t.getBankAccount(), t.getAddress(), t.getPhone(), t.getEmail(),
                t.getIsDefault(), t.getStatus(), t.getCreateTime(), t.getUpdateTime());
    }
}
