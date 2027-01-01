package com.beverage.platform.credit.mapper;

import java.math.BigDecimal;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.credit.entity.PrepayAccount;

@Mapper
public interface PrepayAccountMapper extends BaseMapper<PrepayAccount> {

    @Select("SELECT * FROM biz_prepay_account WHERE store_id = #{storeId} LIMIT 1")
    PrepayAccount selectByStoreId(@Param("storeId") Long storeId);

    @Select("SELECT * FROM biz_prepay_account WHERE store_id = #{storeId} FOR UPDATE")
    PrepayAccount selectByStoreIdForUpdate(@Param("storeId") Long storeId);

    @Insert("""
            INSERT IGNORE INTO biz_prepay_account
                (id, store_id, balance, total_in, total_out, version, create_time, update_time, create_by, update_by)
            VALUES (#{id}, #{storeId}, 0.00, 0.00, 0.00, 0, NOW(), NOW(), #{operatorId}, #{operatorId})
            """)
    int insertIgnore(@Param("id") Long id, @Param("storeId") Long storeId, @Param("operatorId") Long operatorId);

    @Update("""
            UPDATE biz_prepay_account
               SET balance = balance + #{amount}, total_in = total_in + #{amount},
                   version = version + 1, update_by = #{operatorId}, update_time = NOW()
             WHERE id = #{id}
            """)
    int creditDeposit(@Param("id") Long id, @Param("amount") BigDecimal amount,
                      @Param("operatorId") Long operatorId);
}
