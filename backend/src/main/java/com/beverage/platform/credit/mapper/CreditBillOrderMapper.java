package com.beverage.platform.credit.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.credit.entity.CreditBillOrder;

@Mapper
public interface CreditBillOrderMapper extends BaseMapper<CreditBillOrder> {

    @Select("SELECT * FROM biz_credit_bill_order WHERE order_id = #{orderId} LIMIT 1")
    CreditBillOrder selectByOrderId(@Param("orderId") Long orderId);

    @Select("SELECT * FROM biz_credit_bill_order WHERE bill_id = #{billId} ORDER BY id ASC")
    List<CreditBillOrder> selectByBillId(@Param("billId") Long billId);

    @Update("UPDATE biz_credit_bill_order SET is_paid_off = 1 WHERE bill_id = #{billId} AND is_paid_off = 0")
    int markPaidOffByBillId(@Param("billId") Long billId);
}
