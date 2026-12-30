package com.beverage.platform.warehouse.mapper;

import org.apache.ibatis.annotations.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.warehouse.entity.StockLog;

@Mapper
public interface StockLogMapper extends BaseMapper<StockLog> {
}
