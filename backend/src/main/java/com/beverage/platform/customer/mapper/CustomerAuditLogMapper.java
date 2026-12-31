package com.beverage.platform.customer.mapper;

import org.apache.ibatis.annotations.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.customer.entity.CustomerAuditLog;

@Mapper
public interface CustomerAuditLogMapper extends BaseMapper<CustomerAuditLog> {
}
