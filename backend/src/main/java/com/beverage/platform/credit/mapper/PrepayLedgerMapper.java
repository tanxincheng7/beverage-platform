package com.beverage.platform.credit.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.credit.entity.PrepayLedger;

/** 预存款流水账本 Mapper（只增不删） */
@Mapper
public interface PrepayLedgerMapper extends BaseMapper<PrepayLedger> {

    @Select("SELECT * FROM biz_prepay_ledger WHERE idempotent_key = #{key} LIMIT 1")
    PrepayLedger selectByIdempotentKey(@Param("key") String key);
}
