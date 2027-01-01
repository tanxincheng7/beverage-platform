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

    /**
     * 当月尚未到期（due_date >= CURDATE()）已 SETTLED 账单允许追加新出库赊销单：
     * total += amount，unpaid 重算为 total - paid，状态回落 PART_PAID（paid>0）或 WAIT_REPAYMENT（paid=0），清空 settled_time。
     * MySQL 单表 UPDATE 赋值按从左到右求值：total_amount 先更新，unpaid 使用新 total_amount；settled_time/status 在 status 变更前求值。
     */
    @Update("""
            UPDATE biz_credit_bill
               SET total_amount = total_amount + #{amount},
                   unpaid_amount = CASE WHEN status = 'SETTLED'
                                        THEN total_amount - paid_amount
                                        ELSE unpaid_amount + #{amount} END,
                   settled_time = CASE WHEN status = 'SETTLED' THEN NULL ELSE settled_time END,
                   status = CASE WHEN status = 'SETTLED'
                                 THEN (CASE WHEN paid_amount > 0 THEN 'PART_PAID' ELSE 'WAIT_REPAYMENT' END)
                                 ELSE status END,
                   update_time = NOW(), version = version + 1
             WHERE id = #{billId} AND deleted = 0
               AND (status <> 'SETTLED' OR (status = 'SETTLED' AND due_date >= CURDATE()))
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
