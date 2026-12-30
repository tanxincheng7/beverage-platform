package com.beverage.platform.order.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.order.entity.Order;

@Mapper
public interface OrderMapper extends BaseMapper<Order> {

    /** 送货单打印计数原子 +1（仅 PICKING / SHIPPED 允许打印） */
    @Update("""
            UPDATE biz_order
               SET print_count = print_count + 1
             WHERE id = #{id} AND status IN ('PICKING', 'SHIPPED') AND deleted = 0
            """)
    int incrementPrintCount(@Param("id") Long id);

    /** 改派序号原子 +1（仅未删除且 PAID_WAIT_PICK 订单；行锁串行化并发改派，调用方须校验 affected == 1） */
    @Update("""
            UPDATE biz_order
               SET reassign_seq = reassign_seq + 1
             WHERE id = #{id} AND deleted = 0 AND status = 'PAID_WAIT_PICK'
            """)
    int incrementReassignSeq(@Param("id") Long id);

    /** 支付发起/入账/取消互斥：锁定订单行读取最新快照（必须在事务内调用） */
    @Select("SELECT * FROM biz_order WHERE id = #{id} AND deleted = 0 FOR UPDATE")
    Order selectByIdForUpdate(@Param("id") Long id);
}
