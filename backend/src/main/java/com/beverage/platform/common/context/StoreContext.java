package com.beverage.platform.common.context;

/**
 * 门店鉴权上下文（服务端根据登录态 + biz_store_member 真实查询构建，严禁由前端字段拼接）。
 *
 * @param userId           当前登录用户ID
 * @param currentStoreId   当前门店ID
 * @param memberRole       门店成员角色 OWNER / STAFF
 * @param storeAuthStatus  门店认证状态 PENDING / APPROVED / REJECTED
 * @param canConfirmCredit 是否可确认赊销代下单（仅 OWNER）
 * @param canViewBill      是否可查看月结账单与还款（仅 OWNER）
 */
public record StoreContext(
        Long userId,
        Long currentStoreId,
        String memberRole,
        String storeAuthStatus,
        boolean canConfirmCredit,
        boolean canViewBill) {
}
