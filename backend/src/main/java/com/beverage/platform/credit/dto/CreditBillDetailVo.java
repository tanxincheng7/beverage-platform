package com.beverage.platform.credit.dto;

import java.util.List;

/** 账单详情视图（含关联订单核销标记） */
public record CreditBillDetailVo(
        CreditBillVo bill,
        List<CreditBillOrderVo> orders) {
}
