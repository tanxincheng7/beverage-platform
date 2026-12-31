package com.beverage.platform.credit.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.credit.entity.CreditAccount;

/**
 * 授信账户 Mapper：额度冻结/释放/出库扣减/还款冲减/调额/人工冻结/逾期锁定全部为条件 UPDATE（CAS），
 * 调用方必须校验 affected == 1。逾期判定统一使用数据库 CURDATE()。
 */
@Mapper
public interface CreditAccountMapper extends BaseMapper<CreditAccount> {

    @Select("SELECT * FROM biz_credit_account WHERE store_id = #{storeId} AND deleted = 0 LIMIT 1")
    CreditAccount selectByStoreId(@Param("storeId") Long storeId);

    @Select("SELECT * FROM biz_credit_account WHERE store_id = #{storeId} AND deleted = 0 FOR UPDATE")
    CreditAccount selectByStoreIdForUpdate(@Param("storeId") Long storeId);

    @Select("SELECT * FROM biz_credit_account WHERE id = #{id} AND deleted = 0 FOR UPDATE")
    CreditAccount selectByIdForUpdate(@Param("id") Long id);

    @Update("""
            UPDATE biz_credit_account
               SET frozen_amount = frozen_amount + #{amount},
                   available_amount = available_amount - #{amount},
                   last_overdue_check = NOW(),
                   update_time = NOW(),
                   version = version + 1
             WHERE id = #{id} AND deleted = 0
               AND status = 'NORMAL' AND manual_frozen = 0 AND overdue_locked = 0
               AND available_amount >= #{amount}
            """)
    int casFreeze(@Param("id") Long id, @Param("amount") java.math.BigDecimal amount);

    @Update("""
            UPDATE biz_credit_account
               SET frozen_amount = frozen_amount - #{amount},
                   available_amount = available_amount + #{amount},
                   update_time = NOW(),
                   version = version + 1
             WHERE id = #{id} AND deleted = 0 AND frozen_amount >= #{amount}
            """)
    int casReleaseFreeze(@Param("id") Long id, @Param("amount") java.math.BigDecimal amount);

    @Update("""
            UPDATE biz_credit_account
               SET frozen_amount = frozen_amount - #{amount},
                   used_amount = used_amount + #{amount},
                   update_time = NOW(),
                   version = version + 1
             WHERE id = #{id} AND deleted = 0 AND frozen_amount >= #{amount}
            """)
    int casShipDeduct(@Param("id") Long id, @Param("amount") java.math.BigDecimal amount);

    @Update("""
            UPDATE biz_credit_account
               SET used_amount = used_amount - #{amount},
                   available_amount = available_amount + #{amount},
                   update_time = NOW(),
                   version = version + 1
             WHERE id = #{id} AND deleted = 0 AND used_amount >= #{amount}
            """)
    int casRepayOffset(@Param("id") Long id, @Param("amount") java.math.BigDecimal amount);

    @Update("""
            UPDATE biz_credit_account
               SET total_credit = #{newTotal}, available_amount = #{newAvailable},
                   update_by = #{operatorId}, update_time = NOW(), version = version + 1
             WHERE id = #{id} AND deleted = 0 AND version = #{version}
            """)
    int casAdjustLimit(@Param("id") Long id, @Param("newTotal") java.math.BigDecimal newTotal,
                       @Param("newAvailable") java.math.BigDecimal newAvailable,
                       @Param("operatorId") Long operatorId, @Param("version") Integer version);

    @Update("""
            UPDATE biz_credit_account
               SET manual_frozen = 1,
                   status = CASE WHEN overdue_locked = 1 THEN 'OVERDUE_LOCKED' ELSE 'FROZEN' END,
                   update_by = #{operatorId}, update_time = NOW(), version = version + 1
             WHERE id = #{id} AND deleted = 0 AND version = #{version}
            """)
    int casManualFreeze(@Param("id") Long id, @Param("operatorId") Long operatorId,
                        @Param("version") Integer version);

    @Update("""
            UPDATE biz_credit_account
               SET manual_frozen = 0,
                   status = CASE WHEN overdue_locked = 1 THEN 'OVERDUE_LOCKED' ELSE 'NORMAL' END,
                   update_by = #{operatorId}, update_time = NOW(), version = version + 1
             WHERE id = #{id} AND deleted = 0 AND version = #{version}
            """)
    int casManualUnfreeze(@Param("id") Long id, @Param("operatorId") Long operatorId,
                          @Param("version") Integer version);

    @Update("""
            UPDATE biz_credit_account
               SET overdue_locked = 1, status = 'OVERDUE_LOCKED', last_overdue_check = NOW(),
                   update_time = NOW(), version = version + 1
             WHERE id = #{id} AND deleted = 0 AND overdue_locked = 0 AND status IN ('NORMAL', 'FROZEN')
            """)
    int markOverdueLocked(@Param("id") Long id);

    /** 只解封 OVERDUE_LOCKED：存在人工冻结则恢复 FROZEN，否则恢复 NORMAL；不得清除 manual_frozen */
    @Update("""
            UPDATE biz_credit_account
               SET status = CASE WHEN manual_frozen = 1 THEN 'FROZEN' ELSE 'NORMAL' END,
                   overdue_locked = 0, last_overdue_check = NOW(),
                   update_time = NOW(), version = version + 1
             WHERE id = #{id} AND deleted = 0 AND status = 'OVERDUE_LOCKED'
            """)
    int unlockOverdue(@Param("id") Long id);

    @Select("""
            SELECT EXISTS (
                SELECT 1 FROM biz_credit_bill b
                 WHERE b.account_id = #{accountId} AND b.deleted = 0
                   AND b.status <> 'SETTLED'
                   AND DATE_ADD(b.due_date, INTERVAL #{graceDays} DAY) < CURDATE()
            )
            """)
    int existsOverdueBill(@Param("accountId") Long accountId, @Param("graceDays") int graceDays);

    @Select("""
            SELECT a.id FROM biz_credit_account a
             WHERE a.deleted = 0 AND a.overdue_locked = 0
               AND EXISTS (
                   SELECT 1 FROM biz_credit_bill b
                    WHERE b.account_id = a.id AND b.deleted = 0
                      AND b.status <> 'SETTLED'
                      AND DATE_ADD(b.due_date, INTERVAL #{graceDays} DAY) < CURDATE()
               )
             ORDER BY a.id ASC
            """)
    List<Long> selectOverdueAccountIdsToLock(@Param("graceDays") int graceDays);
}
