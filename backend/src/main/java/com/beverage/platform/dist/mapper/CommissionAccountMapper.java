package com.beverage.platform.dist.mapper;

import java.math.BigDecimal;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.dist.entity.CommissionAccount;

@Mapper
public interface CommissionAccountMapper extends BaseMapper<CommissionAccount> {

    @Select("SELECT * FROM biz_commission_account WHERE user_id = #{userId} LIMIT 1")
    CommissionAccount selectByUserId(@Param("userId") Long userId);

    @Select("SELECT * FROM biz_commission_account WHERE user_id = #{userId} FOR UPDATE")
    CommissionAccount selectByUserIdForUpdate(@Param("userId") Long userId);

    @Insert("""
            INSERT IGNORE INTO biz_commission_account
                (id, user_id, available_balance, frozen_withdraw_amount, total_withdrawn, version, create_time, updated_at)
            VALUES (#{id}, #{userId}, 0.00, 0.00, 0.00, 0, NOW(), NOW())
            """)
    int insertIgnore(@Param("id") Long id, @Param("userId") Long userId);

    @Update("""
            UPDATE biz_commission_account
               SET available_balance = available_balance + #{amount},
                   version = version + 1, updated_at = NOW()
             WHERE id = #{id} AND version = #{version}
            """)
    int addAvailable(@Param("id") Long id, @Param("amount") BigDecimal amount,
                     @Param("version") Integer version);

    @Update("""
            UPDATE biz_commission_account
               SET available_balance = available_balance - #{amount},
                   version = version + 1, updated_at = NOW()
             WHERE id = #{id} AND version = #{version}
            """)
    int debitAvailable(@Param("id") Long id, @Param("amount") BigDecimal amount,
                       @Param("version") Integer version);

    @Update("""
            UPDATE biz_commission_account
               SET available_balance = available_balance - #{amount},
                   frozen_withdraw_amount = frozen_withdraw_amount + #{amount},
                   version = version + 1, updated_at = NOW()
             WHERE id = #{id} AND version = #{version} AND available_balance >= #{amount}
            """)
    int reserveWithdraw(@Param("id") Long id, @Param("amount") BigDecimal amount,
                        @Param("version") Integer version);

    @Update("""
            UPDATE biz_commission_account
               SET available_balance = available_balance + #{amount},
                   frozen_withdraw_amount = frozen_withdraw_amount - #{amount},
                   version = version + 1, updated_at = NOW()
             WHERE id = #{id} AND version = #{version} AND frozen_withdraw_amount >= #{amount}
            """)
    int releaseWithdraw(@Param("id") Long id, @Param("amount") BigDecimal amount,
                        @Param("version") Integer version);

    @Update("""
            UPDATE biz_commission_account
               SET frozen_withdraw_amount = frozen_withdraw_amount - #{amount},
                   total_withdrawn = total_withdrawn + #{amount},
                   version = version + 1, updated_at = NOW()
             WHERE id = #{id} AND version = #{version} AND frozen_withdraw_amount >= #{amount}
            """)
    int payWithdraw(@Param("id") Long id, @Param("amount") BigDecimal amount,
                    @Param("version") Integer version);
}
