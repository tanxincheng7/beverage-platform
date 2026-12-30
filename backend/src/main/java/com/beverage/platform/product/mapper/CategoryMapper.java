package com.beverage.platform.product.mapper;

import org.apache.ibatis.annotations.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.product.entity.Category;

@Mapper
public interface CategoryMapper extends BaseMapper<Category> {
}
