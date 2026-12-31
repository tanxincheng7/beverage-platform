package com.beverage.platform.credit.mapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.credit.entity.CreditRepayment;

@Mapper
public interface CreditRepaymentMapper extends BaseMapper<CreditRepayment> {

    @Select("SELECT * FROM biz_credit_repayment WHERE id = #{id} FOR UPDATE")
    CreditRepayment selectByIdForUpdate(@Param("id") Long id);

    @Select("SELECT * FROM biz_credit_repayment WHERE idempotent_key = #{key} LIMIT 1")
    CreditRepayment selectByIdempotentKey(@Param("key") String key);

    @Select("SELECT * FROM biz_credit_repayment WHERE request_no = #{requestNo} LIMIT 1")
    CreditRepayment selectByRequestNo(@Param("requestNo") String requestNo);

    @Update("""
            UPDATE biz_credit_repayment
               SET status = 'SUCCESS', transaction_id = #{transactionId},
                   allocated_amount = #{allocated}, surplus_amount = #{surplus},
                   success_time = #{successTime}, operator_id = #{operatorId},
                   payment_id = #{paymentId}, verify_by = #{verifyBy}, verify_time = #{verifyTime},
                   remark = #{remark}, reject_reason = NULL, update_time = NOW()
             WHERE id = #{id} AND status = 'PENDING'
            """)
    int casSuccess(@Param("id") Long id, @Param("transactionId") String transactionId,
                   @Param("allocated") BigDecimal allocated, @Param("surplus") BigDecimal surplus,
                   @Param("successTime") LocalDateTime successTime, @Param("operatorId") Long operatorId,
                   @Param("paymentId") Long paymentId, @Param("verifyBy") Long verifyBy,
                   @Param("verifyTime") LocalDateTime verifyTime, @Param("remark") String remark);

    @Update("""
            UPDATE biz_credit_repayment
               SET status = 'FAILED', reject_reason = #{reason}, verify_by = #{operatorId},
                   verify_time = #{verifyTime}, operator_id = #{operatorId}, update_time = NOW()
             WHERE id = #{id} AND status = 'PENDING'
            """)
    int casReject(@Param("id") Long id, @Param("reason") String reason,
                  @Param("operatorId") Long operatorId, @Param("verifyTime") LocalDateTime verifyTime);

    @Update("""
            UPDATE biz_credit_repayment
               SET payment_id = #{paymentId}, update_time = NOW()
             WHERE id = #{id} AND (payment_id IS NULL OR payment_id = #{paymentId})
            """)
    int linkPayment(@Param("id") Long id, @Param("paymentId") Long paymentId);

    @Update("""
            UPDATE biz_credit_repayment
               SET payment_id = #{paymentId}, channel = #{channel}, update_time = NOW()
             WHERE id = #{id} AND (payment_id IS NULL OR payment_id = #{paymentId})
            """)
    int linkPaymentWithChannel(@Param("id") Long id, @Param("paymentId") Long paymentId,
                               @Param("channel") String channel);
}
