package com.beverage.platform.order.dto;

import java.math.BigDecimal;
import java.util.List;

import com.beverage.platform.order.entity.ReturnItem;
import com.beverage.platform.order.support.ReturnJson;

/** 售后退货明细视图 */
public record ReturnItemVo(
        Long id,
        Long returnId,
        Long orderItemId,
        Long skuId,
        String itemType,
        Integer qty,
        BigDecimal unitPrice,
        BigDecimal refundAmount,
        String disposeType,
        String refundDeductType,
        List<String> imageUrls) {

    public static ReturnItemVo from(ReturnItem i) {
        return new ReturnItemVo(i.getId(), i.getReturnId(), i.getOrderItemId(), i.getSkuId(), i.getItemType(),
                i.getQty(), i.getUnitPrice(), i.getRefundAmount(), i.getDisposeType(), i.getRefundDeductType(),
                ReturnJson.parseList(i.getImageUrls()));
    }
}
