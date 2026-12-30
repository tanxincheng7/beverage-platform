package com.beverage.platform.auth.facade;

import com.beverage.platform.common.context.StoreContext;

/**
 * 多对多门店鉴权上下文对外 Facade：角色/认证状态一律实时查询 biz_store_member / biz_store，不信任前端字段。
 */
public interface StoreAuthFacade {

    /**
     * 解析当前登录用户的当前门店上下文；无任何可用（ENABLED）成员关系时返回 null。
     * 优先使用 Sa-Token Session 中记录的 currentStoreId，失效时回退到默认门店 / 最早启用成员门店并回写 Session。
     */
    StoreContext resolveCurrentStoreContextOrNull();

    /** 同 {@link #resolveCurrentStoreContextOrNull()}，但无可用成员关系时抛 AUTH_403_003 */
    StoreContext currentStoreContext();

    /**
     * 切换当前门店：必须存在启用（ENABLED）的 biz_store_member 关系，否则抛 AUTH_403_003。
     * 角色、认证状态均来自数据库，请求体其他字段一律忽略。
     */
    StoreContext switchCurrentStore(Long requestedStoreId);

    /** 要求存在可用门店成员上下文，否则 AUTH_403_003；并写入 StoreContextHolder */
    StoreContext requireCurrentStoreMember();

    /** 在成员校验基础上要求 memberRole = OWNER，否则 AUTH_403_002；并写入 StoreContextHolder */
    StoreContext requireCurrentStoreOwner();
}
