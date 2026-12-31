package com.beverage.platform.order.mapper;

import java.math.BigDecimal;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.order.entity.ReturnGiftDebt;

@Mapper
public interface ReturnGiftDebtMapper extends BaseMapper<ReturnGiftDebt> {

    @Select("SELECT * FROM biz_return_gift_debt WHERE id = #{id} FOR UPDATE")
    ReturnGiftDebt selectByIdForUpdate(@Param("id") Long id);

    @Update("""
            UPDATE biz_return_gift_debt
               SET status = #{status}, paid_amount = #{paidAmount}, offset_ref = #{offsetRef},
                   remark = #{remark}, operator_id = #{operatorId}, update_time = NOW()
             WHERE id = #{id} AND status = 'UNPAID'
            """)
    int casSettle(@Param("id") Long id, @Param("status") String status,
                  @Param("paidAmount") BigDecimal paidAmount, @Param("offsetRef") String offsetRef,
                  @Param("remark") String remark, @Param("operatorId") Long operatorId);
}
