package com.beverage.platform.order.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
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

    /** 改派序号原子 +1（行锁串行化并发改派） */
    @Update("""
            UPDATE biz_order
               SET reassign_seq = reassign_seq + 1
             WHERE id = #{id} AND deleted = 0
            """)
    int incrementReassignSeq(@Param("id") Long id);
}
