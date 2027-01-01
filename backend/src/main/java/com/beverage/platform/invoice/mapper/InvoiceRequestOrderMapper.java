package com.beverage.platform.invoice.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.invoice.entity.InvoiceRequestOrder;

@Mapper
public interface InvoiceRequestOrderMapper extends BaseMapper<InvoiceRequestOrder> {

    @Delete("DELETE FROM biz_invoice_request_order WHERE request_id = #{requestId}")
    int deleteByRequestId(@Param("requestId") Long requestId);

    @Select("""
            SELECT COUNT(*) FROM biz_invoice_request_order io
              JOIN biz_invoice_request r ON r.id = io.request_id
             WHERE io.order_id = #{orderId}
               AND r.status IN ('SUBMITTED', 'PROCESSING', 'ISSUED')
            """)
    int countActiveByOrderId(@Param("orderId") Long orderId);
}
