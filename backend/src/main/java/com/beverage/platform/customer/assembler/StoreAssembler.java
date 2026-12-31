package com.beverage.platform.customer.assembler;

import java.util.Arrays;
import java.util.List;

import com.beverage.platform.auth.facade.CurrentUserContextFacade.UserBrief;
import com.beverage.platform.common.policy.WholesalePricePolicy;
import com.beverage.platform.customer.dto.MemberVo;
import com.beverage.platform.customer.dto.StoreDetailVo;
import com.beverage.platform.customer.entity.Store;
import com.beverage.platform.customer.entity.StoreMember;

/**
 * customer 模块 VO 组装工具（纯映射，不做任何归属/权限判定）。
 */
public final class StoreAssembler {

    private StoreAssembler() {
    }

    public static StoreDetailVo toDetail(Store s) {
        return new StoreDetailVo(
                s.getId(), s.getStoreNo(), s.getStoreName(), s.getOwnerUserId(),
                s.getContactName(), s.getContactPhone(),
                s.getProvinceCode(), s.getProvinceName(), s.getCityCode(), s.getCityName(),
                s.getDistrictCode(), s.getDistrictName(), s.getAddress(),
                s.getLng(), s.getLat(), s.getCoordinateSystem(),
                s.getAuthStatus(), s.getAuthRemark(), s.getAuthTime(),
                s.getLicenseUrl(), s.getStorefrontUrl(),
                s.getCustomerLevel(), s.getSalesmanId(), s.getBindTime(), s.getLastOrderAt(),
                s.getStatus(), s.getRemark(), s.getCreateTime(), s.getUpdateTime(),
                WholesalePricePolicy.canViewWholesalePrice(s.getAuthStatus()));
    }

    public static MemberVo toMember(StoreMember m, UserBrief brief) {
        return new MemberVo(
                m.getId(), m.getStoreId(), m.getUserId(),
                brief == null ? null : brief.phone(),
                brief == null ? null : brief.nickname(),
                m.getMemberRole(),
                parsePermissions(m.getPermissions()),
                m.getStatus(),
                m.getIsDefault() != null && m.getIsDefault() == 1,
                m.getCreateTime());
    }

    public static List<String> parsePermissions(String permissions) {
        if (permissions == null || permissions.isBlank()) {
            return List.of();
        }
        return Arrays.stream(permissions.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }
}
