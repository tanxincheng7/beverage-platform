package com.beverage.platform.invoice.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.invoice.entity.InvoiceRequestOrder;

@Mapper
public interface InvoiceRequestOrderMapper extends BaseMapper<InvoiceRequestOrder> {

    @Delete("DELETE FROM biz_invoice_request_order WHERE request_id = #{requestId}")
    int deleteByRequestId(@Param("requestId") Long requestId);
}
