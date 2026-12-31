package com.beverage.platform.credit.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

/** 财务线下回单核销请求：allocations 省略时按最早到期优先自动冲抵；提供时按给定顺序与金额冲抵 */
public record ApproveRepaymentRequest(
        @Size(max = 255) String remark,
        @Size(max = 100) List<@Valid RepaymentAllocationItem> allocations) {
}
