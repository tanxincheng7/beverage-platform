package com.beverage.platform.invoice.dto;

/** 发票抬头新增/修改请求 */
public record InvoiceTitleRequest(
        String titleType,
        String titleName,
        String taxNo,
        String bankName,
        String bankAccount,
        String address,
        String phone,
        String email,
        Integer isDefault) {
}
