package com.beverage.platform.payment.mapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.payment.entity.RefundRecord;

/**
 * 退款记录 Mapper：状态流转全部条件 UPDATE（CAS）；SQL 状态字面量与 RefundStatus 枚举名一致。
 */
@Mapper
public interface RefundRecordMapper extends BaseMapper<RefundRecord> {

    @Select("SELECT * FROM biz_refund_record WHERE idempotent_key = #{key} LIMIT 1")
    RefundRecord selectByIdempotentKey(@Param("key") String key);

    @Select("SELECT * FROM biz_refund_record WHERE idempotent_key = #{key} FOR UPDATE")
    RefundRecord selectByIdempotentKeyForUpdate(@Param("key") String key);

    @Select("SELECT * FROM biz_refund_record WHERE out_refund_no = #{outRefundNo} LIMIT 1")
    RefundRecord selectByOutRefundNo(@Param("outRefundNo") String outRefundNo);

    @Select("SELECT * FROM biz_refund_record WHERE out_refund_no = #{outRefundNo} FOR UPDATE")
    RefundRecord selectByOutRefundNoForUpdate(@Param("outRefundNo") String outRefundNo);

    @Select("SELECT * FROM biz_refund_record WHERE return_id = #{returnId} ORDER BY id ASC")
    java.util.List<RefundRecord> selectByReturnId(@Param("returnId") Long returnId);

    @Select("SELECT * FROM biz_refund_record WHERE payment_id = #{paymentId} ORDER BY id ASC")
    java.util.List<RefundRecord> selectByPaymentId(@Param("paymentId") Long paymentId);

    /** 该支付单是否存在金额相等的成功退款（用于歧义订单告警判断是否已有完整退款） */
    @Select("""
            SELECT COUNT(*) FROM biz_refund_record
             WHERE payment_id = #{paymentId} AND status = 'SUCCESS' AND refund_amount = #{amount}
            """)
    int countFullSuccessRefund(@Param("paymentId") Long paymentId, @Param("amount") BigDecimal amount);

    /** 同一原支付单下累计占用可退金额的退款：成功 + 处理中（含待处理 PENDING） */
    @Select("""
            SELECT COALESCE(SUM(refund_amount), 0) FROM biz_refund_record
             WHERE payment_id = #{paymentId} AND status IN ('PENDING', 'PROCESSING', 'SUCCESS')
            """)
    BigDecimal sumActiveRefundAmount(@Param("paymentId") Long paymentId);

    @Update("""
            UPDATE biz_refund_record
               SET status = 'PROCESSING', third_refund_id = #{thirdRefundId}, out_refund_no = #{outRefundNo},
                   last_retry_time = NOW(), update_time = NOW()
             WHERE id = #{id} AND status IN ('PENDING', 'PROCESSING', 'FAILED')
            """)
    int casProcessing(@Param("id") Long id, @Param("thirdRefundId") String thirdRefundId,
                      @Param("outRefundNo") String outRefundNo);

    @Update("""
            UPDATE biz_refund_record
               SET status = 'SUCCESS', third_refund_id = #{thirdRefundId}, out_refund_no = #{outRefundNo},
                   success_time = #{successTime}, error_msg = NULL, last_retry_time = NOW(), update_time = NOW()
             WHERE id = #{id} AND status IN ('PENDING', 'PROCESSING', 'FAILED')
            """)
    int casSuccess(@Param("id") Long id, @Param("thirdRefundId") String thirdRefundId,
                   @Param("outRefundNo") String outRefundNo, @Param("successTime") LocalDateTime successTime);

    @Update("""
            UPDATE biz_refund_record
               SET status = 'FAILED', error_msg = #{errorMsg}, last_retry_time = NULL, update_time = NOW()
             WHERE id = #{id} AND status IN ('PENDING', 'PROCESSING')
            """)
    int casFailed(@Param("id") Long id, @Param("errorMsg") String errorMsg);

    @Update("""
            UPDATE biz_refund_record
               SET error_msg = #{errorMsg}, retry_count = retry_count + 1, last_retry_time = NOW(), update_time = NOW()
             WHERE id = #{id} AND status IN ('PENDING', 'PROCESSING')
            """)
    int recordRetryError(@Param("id") Long id, @Param("errorMsg") String errorMsg);

    /**
     * 自动退款重试耗尽告警去重：FAILED 行的 last_retry_time 专用于告警冷却（casFailed 置 NULL 清空），
     * 首次进入 FAILED（IS NULL）或距上次告警超过 6 小时冷却期才返回 affected==1（允许打印 ALERT）。
     */
    @Update("""
            UPDATE biz_refund_record
               SET last_retry_time = NOW(), update_time = NOW()
             WHERE id = #{id} AND status = 'FAILED'
               AND (last_retry_time IS NULL OR last_retry_time < DATE_SUB(NOW(), INTERVAL 6 HOUR))
            """)
    int touchFailedRetryAlert(@Param("id") Long id);
}
