package com.beverage.platform.order.mapper;

import java.math.BigDecimal;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.order.entity.ReturnGiftDeduct;

@Mapper
public interface ReturnGiftDeductMapper extends BaseMapper<ReturnGiftDeduct> {

    @Select("""
            SELECT * FROM biz_return_gift_deduct
             WHERE order_id = #{orderId} AND gift_line_id = #{giftLineId} LIMIT 1
            """)
    ReturnGiftDeduct selectByOrderAndGiftLine(@Param("orderId") Long orderId,
                                              @Param("giftLineId") Long giftLineId);

    @Update("""
            UPDATE biz_return_gift_deduct
               SET return_id = #{returnId}, deduct_amount = #{deductAmount}, last_mode = #{lastMode},
                   update_time = NOW()
             WHERE id = #{id} AND deduct_amount <= #{deductAmount}
            """)
    int updateCumulative(@Param("id") Long id, @Param("returnId") Long returnId,
                         @Param("deductAmount") BigDecimal deductAmount, @Param("lastMode") String lastMode);
}
