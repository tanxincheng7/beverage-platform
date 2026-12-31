package com.beverage.platform.product.facade;

import java.util.List;

/**
 * 买赠/满赠计算对外 Facade（供 order 模块在订单计价完成后调用）。
 */
public interface PromoGiftFacade {

    /** 根据已计价的主品明细计算应赠赠品快照列表（未生效/过期/禁用规则自动忽略） */
    List<GiftSnapshot> calculateGifts(Long storeId, List<PromoItem> items);

    /** 只读查询买赠规则参数（供售后退货累计差分重算；不存在/已删除返回 null） */
    GiftRuleInfo getRule(Long ruleId);
}
