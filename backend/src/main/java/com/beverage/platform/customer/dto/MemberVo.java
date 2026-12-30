package com.beverage.platform.customer.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 门店成员响应（仅返回给本店 OWNER 管理接口）。
 */
public record MemberVo(
        Long id,
        Long storeId,
        Long userId,
        String phone,
        String nickname,
        String memberRole,
        List<String> permissions,
        String status,
        boolean isDefault,
        LocalDateTime createTime) {
}
