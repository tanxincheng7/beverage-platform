package com.beverage.platform.credit.mapper;

import java.math.BigDecimal;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.credit.entity.CreditLedger;

/** 授信流水账本 Mapper（只增不删：仅 BaseMapper.insert 与只读查询） */
@Mapper
public interface CreditLedgerMapper extends BaseMapper<CreditLedger> {

    @Select("SELECT * FROM biz_credit_ledger WHERE idempotent_key = #{key} LIMIT 1")
    CreditLedger selectByIdempotentKey(@Param("key") String key);

    @Select("""
            SELECT COALESCE(SUM(-change_amount), 0) FROM biz_credit_ledger
             WHERE order_id = #{orderId} AND biz_type = 'CREDIT_RETURN_OFFSET'
            """)
    BigDecimal sumReturnOffsetByOrder(@Param("orderId") Long orderId);
}
