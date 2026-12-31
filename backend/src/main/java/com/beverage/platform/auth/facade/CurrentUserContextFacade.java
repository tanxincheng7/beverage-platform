package com.beverage.platform.auth.facade;

import com.beverage.platform.common.enums.RoleCode;

/**
 * 当前登录用户与账号查询对外 Facade（auth 模块唯一对外入口之一，其他业务模块禁止直接引用 auth 内部 mapper/entity）。
 */
public interface CurrentUserContextFacade {

    /** 当前登录用户ID（未登录抛 Sa-Token NotLoginException） */
    Long currentUserId();

    /** 当前登录用户是否具备指定角色 */
    boolean currentUserHasRole(RoleCode role);

    /** 指定用户是否具备指定角色（实时查询 sys_user_role / sys_role） */
    boolean hasRole(Long userId, RoleCode role);

    /** 按手机号查找状态为 ENABLED 的用户ID，不存在返回 null */
    Long findEnabledUserIdByPhone(String phone);

    /** 用户是否存在且状态为 ENABLED */
    boolean isEnabledUser(Long userId);

    /** 业务员负责区域编码（sys_user.sales_region_code），未配置返回 null */
    String getSalesRegionCode(Long userId);

    /** 用户基础信息（用于对外展示成员列表，不包含密码哈希等敏感字段） */
    record UserBrief(Long userId, String phone, String nickname) {
    }

    /** 查询用户基础信息，不存在返回 null */
    UserBrief findUserBrief(Long userId);
}
