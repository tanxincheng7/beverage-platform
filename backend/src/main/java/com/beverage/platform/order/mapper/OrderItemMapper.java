package com.beverage.platform.order.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.order.entity.OrderItem;

@Mapper
public interface OrderItemMapper extends BaseMapper<OrderItem> {

    /** 审核通过时累加明细已退箱数（不得超过原下单箱数） */
    @Update("""
            UPDATE biz_order_item
               SET refunded_qty = refunded_qty + #{qty}, update_time = NOW()
             WHERE id = #{id} AND refunded_qty + #{qty} <= qty
            """)
    int incrementRefundedQty(@Param("id") Long id, @Param("qty") Integer qty);
}
