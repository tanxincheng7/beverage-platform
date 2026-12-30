package com.beverage.platform.auth.mapper;

import org.apache.ibatis.annotations.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.auth.entity.SysUser;

@Mapper
public interface SysUserMapper extends BaseMapper<SysUser> {
}
