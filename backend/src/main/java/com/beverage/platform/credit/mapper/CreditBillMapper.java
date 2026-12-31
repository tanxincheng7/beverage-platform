package com.beverage.platform.credit.mapper;

import java.math.BigDecimal;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.credit.entity.CreditBill;

/**
 * 月结账单 Mapper：状态/金额更新均为条件 UPDATE（CAS）并校验 affected == 1。
 */
@Mapper
public interface CreditBillMapper extends BaseMapper<CreditBill> {

    @Select("SELECT * FROM biz_credit_bill WHERE id = #{id} AND deleted = 0 FOR UPDATE")
    CreditBill selectByIdForUpdate(@Param("id") Long id);

    @Select("""
            SELECT * FROM biz_credit_bill
             WHERE account_id = #{accountId} AND bill_month = #{billMonth} AND deleted = 0
             LIMIT 1
            """)
    CreditBill selectByAccountAndMonth(@Param("accountId") Long accountId, @Param("billMonth") String billMonth);

    @Select("""
            SELECT * FROM biz_credit_bill
             WHERE account_id = #{accountId} AND bill_month = #{billMonth} AND deleted = 0
             FOR UPDATE
            """)
    CreditBill selectByAccountAndMonthForUpdate(@Param("accountId") Long accountId,
                                                @Param("billMonth") String billMonth);

    @Select("""
            SELECT * FROM biz_credit_bill
             WHERE account_id = #{accountId} AND deleted = 0 AND status <> 'SETTLED' AND unpaid_amount > 0
             ORDER BY due_date ASC, id ASC
             FOR UPDATE
            """)
    List<CreditBill> selectUnsettledForAllocationForUpdate(@Param("accountId") Long accountId);

    @Select("SELECT * FROM biz_credit_bill WHERE id = #{id} AND deleted = 0")
    CreditBill selectActiveById(@Param("id") Long id);

    @Update("""
            UPDATE biz_credit_bill
               SET total_amount = total_amount + #{amount},
                   unpaid_amount = unpaid_amount + #{amount},
                   status = CASE WHEN paid_amount > 0 THEN 'PART_PAID' ELSE 'WAIT_REPAYMENT' END,
                   update_time = NOW(), version = version + 1
             WHERE id = #{billId} AND deleted = 0 AND status <> 'SETTLED'
            """)
    int addShippedOrderAmount(@Param("billId") Long billId, @Param("amount") BigDecimal amount);

    @Update("""
            UPDATE biz_credit_bill
               SET paid_amount = #{newPaid}, unpaid_amount = #{newUnpaid}, status = #{newStatus},
                   settled_time = CASE WHEN #{newStatus} = 'SETTLED' AND settled_time IS NULL
                                       THEN NOW() ELSE settled_time END,
                   update_time = NOW(), version = version + 1
             WHERE id = #{billId} AND deleted = 0 AND status <> 'SETTLED'
               AND unpaid_amount = #{oldUnpaid} AND unpaid_amount >= #{offset}
            """)
    int applyRepayment(@Param("billId") Long billId, @Param("offset") BigDecimal offset,
                       @Param("oldUnpaid") BigDecimal oldUnpaid, @Param("newPaid") BigDecimal newPaid,
                       @Param("newUnpaid") BigDecimal newUnpaid, @Param("newStatus") String newStatus);

    @Update("""
            UPDATE biz_credit_bill
               SET total_amount = total_amount - #{offset}, unpaid_amount = #{newUnpaid}, status = #{newStatus},
                   settled_time = CASE WHEN #{newStatus} = 'SETTLED' AND settled_time IS NULL
                                       THEN NOW() ELSE settled_time END,
                   update_time = NOW(), version = version + 1
             WHERE id = #{billId} AND deleted = 0 AND status <> 'SETTLED'
               AND unpaid_amount = #{oldUnpaid} AND total_amount >= #{offset}
            """)
    int applyReturnOffset(@Param("billId") Long billId, @Param("offset") BigDecimal offset,
                          @Param("oldUnpaid") BigDecimal oldUnpaid, @Param("newUnpaid") BigDecimal newUnpaid,
                          @Param("newStatus") String newStatus);

    @Update("""
            UPDATE biz_credit_bill
               SET overdue_flag = 1, update_time = NOW()
             WHERE deleted = 0 AND status <> 'SETTLED' AND overdue_flag = 0
               AND DATE_ADD(due_date, INTERVAL #{graceDays} DAY) < CURDATE()
            """)
    int markOverdueFlags(@Param("graceDays") int graceDays);

    @Update("""
            UPDATE biz_credit_bill
               SET overdue_flag = 1, update_time = NOW()
             WHERE account_id = #{accountId} AND deleted = 0 AND status <> 'SETTLED' AND overdue_flag = 0
               AND DATE_ADD(due_date, INTERVAL #{graceDays} DAY) < CURDATE()
            """)
    int markOverdueFlagsByAccount(@Param("accountId") Long accountId, @Param("graceDays") int graceDays);
}
