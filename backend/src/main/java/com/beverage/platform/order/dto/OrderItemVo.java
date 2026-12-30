package com.beverage.platform.order.dto;

import java.math.BigDecimal;

import com.beverage.platform.order.entity.OrderItem;

public record OrderItemVo(
        Long id, String itemType, Long skuId, Long spuId, String skuName, String spec, String imageUrl,
        Integer boxQty, Integer qty, BigDecimal unitPrice, String priceType, BigDecimal lineAmount,
        BigDecimal giftRefPrice, Long giftRuleId, Long giftParentLineId, Integer refundedQty) {

    public static OrderItemVo from(OrderItem i) {
        return new OrderItemVo(i.getId(), i.getItemType(), i.getSkuId(), i.getSpuId(), i.getSkuName(), i.getSpec(),
                i.getImageUrl(), i.getBoxQty(), i.getQty(), i.getUnitPrice(), i.getPriceType(), i.getLineAmount(),
                i.getGiftRefPrice(), i.getGiftRuleId(), i.getGiftParentLineId(), i.getRefundedQty());
    }
}
