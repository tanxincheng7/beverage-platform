package com.beverage.platform.payment.mapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.payment.entity.PaymentRecord;

/**
 * 支付记录 Mapper：所有状态流转均为条件 UPDATE（CAS）并校验 affected == 1；SQL 中的状态字面量与
 * PaymentStatus/OfflineVerifyStatus 枚举名一一对应（注解 SQL 无法引用非编译期常量）。
 */
@Mapper
public interface PaymentRecordMapper extends BaseMapper<PaymentRecord> {

    @Select("SELECT * FROM biz_payment_record WHERE id = #{id} FOR UPDATE")
    PaymentRecord selectByIdForUpdate(@Param("id") Long id);

    @Select("SELECT * FROM biz_payment_record WHERE payment_no = #{paymentNo} LIMIT 1")
    PaymentRecord selectByPaymentNo(@Param("paymentNo") String paymentNo);

    @Select("SELECT * FROM biz_payment_record WHERE out_trade_no = #{outTradeNo} LIMIT 1")
    PaymentRecord selectByOutTradeNo(@Param("outTradeNo") String outTradeNo);

    @Select("SELECT * FROM biz_payment_record WHERE idempotent_key = #{key} LIMIT 1")
    PaymentRecord selectByIdempotentKey(@Param("key") String key);

    @Select("""
            SELECT * FROM biz_payment_record
             WHERE order_id = #{orderId} AND status = 'PAYING'
             ORDER BY id DESC LIMIT 1
            """)
    PaymentRecord selectActivePayingByOrder(@Param("orderId") Long orderId);

    /** 赊销还款支付单：同一还款单（order_id=repaymentId）进行中的 CREDIT_REPAY 支付单 */
    @Select("""
            SELECT * FROM biz_payment_record
             WHERE order_id = #{repaymentId} AND biz_type = 'CREDIT_REPAY' AND status = 'PAYING'
             ORDER BY id DESC LIMIT 1
            """)
    PaymentRecord selectActivePayingCreditRepay(@Param("repaymentId") Long repaymentId);

    /** 指定业务类型下同业务单同渠道支付单计数（用于生成确定性 attemptNo 幂等键） */
    @Select("""
            SELECT COUNT(*) FROM biz_payment_record
             WHERE order_id = #{orderId} AND channel = #{channel} AND biz_type = #{bizType}
            """)
    int countByOrderChannelAndBizType(@Param("orderId") Long orderId, @Param("channel") String channel,
                                      @Param("bizType") String bizType);

    /**
     * 兜底补偿：线上渠道已 SUCCESS 且不存在任何有效退款（PENDING/PROCESSING/SUCCESS；仅 FAILED 的历史尝试不屏蔽，由补偿服务查单后受控重试），
     * 并满足以下任一异常的 ORDER / CREDIT_REPAY 支付单：
     * (a) ORDER 关联订单已 CANCELLED（迟到支付漏建退款单/人为缺失）；
     * (b) ORDER 同订单已存在另一笔更早的“有效成功”支付单（p2.id < p.id 且 p2.status='SUCCESS'，
     *     且 p2 未被原路全额退回；已 REFUNDED 的 P1 绝不能作为把 P2 也退掉的理由）；
     *     但订单处于 REFUNDING + SELF_INSTANT_REFUND 多支付单歧义态时不在 SQL 内自动退还（由 ERROR 告警转人工）；
     * (c) ORDER 订单处于 REFUNDING 且 cancel_type='SELF_INSTANT_REFUND'（仅整单取消秒退，严禁误退部分退货
     *     AFTER_SALE_REFUND），订单 update_time 超过 2 分钟缓冲（避免与正常同步发起退款竞态），且该订单下
     *     SUCCESS/REFUNDED 支付单恰好 1 笔；
     * (d) CREDIT_REPAY 同还款单已存在另一笔更早的“有效成功”支付单（p2.status='SUCCESS' 且未被原路全额退回），
     *     且当前支付单 p 不是还款单实际核销绑定的主支付（biz_credit_repayment.payment_id = p.id）；
     * (e) 当前支付单 p（迟到/重复扣款单，如较早生成的 P1）已存在 FAILED 的自动退款记录（refund:late-pay:%），
     *     供补偿服务对其执行受控重试（CREDIT_REPAY 实际核销主支付除外）；
     * 判定“更早有效支付单 p2”时，除 p2 必须仍为 SUCCESS 且无原路全额成功退款外，还排除 p2 自身已存在任意状态
     * 迟到/重复扣款自动退款记录（refund:late-pay:% 或 return_id IS NULL 的 ORDER_CANCEL/CREDIT_REPAY 退款）的情形，
     * 避免迟到单 P1 的自动退款处于 PENDING/PROCESSING/FAILED 时把真正入账的主支付 P2 误判为重复单而再次退款。
     * 过滤条件全部下推 SQL 并单批 LIMIT 200，避免生产全量加载。
     */
    @Select("""
            SELECT p.* FROM biz_payment_record p
             WHERE p.status = 'SUCCESS'
               AND p.channel IN ('WECHAT_JSAPI', 'WECHAT_APP', 'ALIPAY_APP')
               AND NOT EXISTS (SELECT 1 FROM biz_refund_record r
                                WHERE r.payment_id = p.id AND r.status IN ('PENDING', 'PROCESSING', 'SUCCESS'))
               AND (
                    (
                        p.biz_type = 'ORDER'
                        AND (
                            EXISTS (SELECT 1 FROM biz_order o
                                     WHERE o.order_no = p.order_no AND o.status = 'CANCELLED' AND o.deleted = 0)
                            OR (
                                EXISTS (SELECT 1 FROM biz_payment_record p2
                                         WHERE p2.order_id = p.order_id AND p2.id < p.id
                                           AND p2.biz_type = 'ORDER' AND p2.status = 'SUCCESS'
                                           AND NOT EXISTS (SELECT 1 FROM biz_refund_record r2
                                                            WHERE r2.payment_id = p2.id
                                                              AND r2.refund_type = 'ORIGINAL'
                                                              AND r2.status = 'SUCCESS'
                                                              AND r2.refund_amount >= p2.amount)
                                           AND NOT EXISTS (SELECT 1 FROM biz_refund_record r3
                                                            WHERE r3.payment_id = p2.id
                                                              AND (r3.idempotent_key LIKE 'refund:late-pay:%'
                                                                   OR (r3.return_id IS NULL
                                                                       AND r3.biz_type IN ('ORDER_CANCEL', 'CREDIT_REPAY')))))
                                AND NOT EXISTS (SELECT 1 FROM biz_order ox
                                                 WHERE ox.order_no = p.order_no AND ox.deleted = 0
                                                   AND ox.status = 'REFUNDING' AND ox.cancel_type = 'SELF_INSTANT_REFUND')
                            )
                            OR EXISTS (SELECT 1 FROM biz_order o
                                        WHERE o.order_no = p.order_no AND o.deleted = 0
                                          AND o.status = 'REFUNDING'
                                          AND o.cancel_type = 'SELF_INSTANT_REFUND'
                                          AND o.update_time < DATE_SUB(NOW(), INTERVAL 2 MINUTE)
                                          AND (SELECT COUNT(*) FROM biz_payment_record px
                                                WHERE px.order_id = o.id AND px.biz_type = 'ORDER'
                                                  AND px.status IN ('SUCCESS', 'REFUNDED')) = 1)
                        )
                    )
                    OR (
                        p.biz_type = 'CREDIT_REPAY'
                        AND EXISTS (SELECT 1 FROM biz_payment_record p2
                                     WHERE p2.order_id = p.order_id AND p2.id < p.id
                                       AND p2.biz_type = 'CREDIT_REPAY' AND p2.status = 'SUCCESS'
                                       AND NOT EXISTS (SELECT 1 FROM biz_refund_record r2
                                                        WHERE r2.payment_id = p2.id
                                                          AND r2.refund_type = 'ORIGINAL'
                                                          AND r2.status = 'SUCCESS'
                                                          AND r2.refund_amount >= p2.amount)
                                       AND NOT EXISTS (SELECT 1 FROM biz_refund_record r3
                                                        WHERE r3.payment_id = p2.id
                                                          AND (r3.idempotent_key LIKE 'refund:late-pay:%'
                                                               OR (r3.return_id IS NULL
                                                                   AND r3.biz_type IN ('ORDER_CANCEL', 'CREDIT_REPAY')))))
                        AND NOT EXISTS (SELECT 1 FROM biz_credit_repayment cr
                                         WHERE cr.id = p.order_id AND cr.payment_id = p.id)
                    )
                    OR (
                        EXISTS (SELECT 1 FROM biz_refund_record rf
                                 WHERE rf.payment_id = p.id AND rf.status = 'FAILED'
                                   AND rf.idempotent_key LIKE 'refund:late-pay:%')
                        AND NOT EXISTS (SELECT 1 FROM biz_credit_repayment cr
                                         WHERE p.biz_type = 'CREDIT_REPAY'
                                           AND cr.id = p.order_id AND cr.payment_id = p.id)
                    )
               )
             ORDER BY p.id ASC
             LIMIT 200
            """)
    java.util.List<PaymentRecord> selectSuccessOrderPaymentsWithoutRefund();

    /** 歧义告警扫描：REFUNDING + SELF_INSTANT_REFUND 且成功/已退款支付单 >= 2 笔的异常订单（只读告警，不盲退） */
    @Select("""
            SELECT DISTINCT o.id FROM biz_order o
             WHERE o.deleted = 0 AND o.status = 'REFUNDING' AND o.cancel_type = 'SELF_INSTANT_REFUND'
               AND (SELECT COUNT(*) FROM biz_payment_record p
                     WHERE p.order_id = o.id AND p.biz_type = 'ORDER'
                       AND p.status IN ('SUCCESS', 'REFUNDED')) >= 2
             ORDER BY o.id ASC
             LIMIT 200
            """)
    java.util.List<Long> selectAmbiguousRefundingOrderIds();

    @Select("""
            SELECT * FROM biz_payment_record
             WHERE order_id = #{orderId} AND biz_type = 'ORDER' AND status IN ('SUCCESS', 'REFUNDED')
             ORDER BY id ASC
            """)
    java.util.List<PaymentRecord> selectSuccessPaymentsByOrder(@Param("orderId") Long orderId);

    /** 同订单已成功入账的其他支付单（防重复扣款第二道防线） */
    @Select("""
            SELECT * FROM biz_payment_record
             WHERE order_id = #{orderId} AND id <> #{excludeId} AND status IN ('SUCCESS', 'REFUNDED')
             ORDER BY id ASC LIMIT 1
            """)
    PaymentRecord selectOtherSuccessByOrder(@Param("orderId") Long orderId, @Param("excludeId") Long excludeId);

    @Select("""
            SELECT * FROM biz_payment_record
             WHERE order_id = #{orderId} AND channel = #{channel} AND status = 'PAYING'
             ORDER BY id DESC LIMIT 1
            """)
    PaymentRecord selectActivePaying(@Param("orderId") Long orderId, @Param("channel") String channel);

    @Select("""
            SELECT * FROM biz_payment_record
             WHERE order_id = #{orderId} AND channel = #{channel}
             ORDER BY id DESC LIMIT 1
            """)
    PaymentRecord selectLatestByOrderAndChannel(@Param("orderId") Long orderId, @Param("channel") String channel);

    /** 同订单同渠道全部成功/已退款支付单（有序，无 LIMIT：供退款确定性选择主成功单，禁止盲选） */
    @Select("""
            SELECT * FROM biz_payment_record
             WHERE order_id = #{orderId} AND channel = #{channel} AND status IN ('SUCCESS', 'REFUNDED')
             ORDER BY id ASC
            """)
    java.util.List<PaymentRecord> selectPaidListByOrderAndChannel(@Param("orderId") Long orderId,
                                                                  @Param("channel") String channel);

    @Select("SELECT COUNT(*) FROM biz_payment_record WHERE order_id = #{orderId} AND channel = #{channel}")
    int countByOrderAndChannel(@Param("orderId") Long orderId, @Param("channel") String channel);

    @Update("""
            UPDATE biz_payment_record
               SET prepay_id = #{prepayId}, update_time = NOW()
             WHERE id = #{id} AND status = 'PAYING'
               AND (prepay_id IS NULL OR prepay_id = #{prepayId})
            """)
    int casPrepayId(@Param("id") Long id, @Param("prepayId") String prepayId);

    /** 仅当支付单仍为 PAYING 且尚未回写 prepay_id 时允许置 FAILED（已下发 prepay 的单不得失效） */
    @Update("""
            UPDATE biz_payment_record
               SET status = 'FAILED', update_time = NOW()
             WHERE id = #{id} AND status = 'PAYING' AND prepay_id IS NULL
            """)
    int casPayFailed(@Param("id") Long id);

    @Update("""
            UPDATE biz_payment_record
               SET status = 'SUCCESS', transaction_id = #{transactionId}, notify_time = #{notifyTime}, update_time = NOW()
             WHERE id = #{id} AND status = 'PAYING'
            """)
    int casPaid(@Param("id") Long id, @Param("transactionId") String transactionId,
                @Param("notifyTime") LocalDateTime notifyTime);

    @Update("""
            UPDATE biz_payment_record
               SET status = 'CLOSED', close_time = #{closeTime}, update_time = NOW()
             WHERE id = #{id} AND status = 'PAYING'
            """)
    int casClosed(@Param("id") Long id, @Param("closeTime") LocalDateTime closeTime);

    /**
     * 累计退款 CAS：refunded_amount += amount；累计达到实付金额时置 REFUNDED。
     * MySQL 单表 UPDATE 赋值按从左到右求值，status 表达式先于 refunded_amount 赋值计算（使用旧值）。
     */
    @Update("""
            UPDATE biz_payment_record
               SET status = CASE WHEN refunded_amount + #{amount} >= amount THEN 'REFUNDED' ELSE status END,
                   refunded_amount = refunded_amount + #{amount},
                   update_time = NOW()
             WHERE id = #{id} AND status IN ('SUCCESS', 'REFUNDED')
               AND refunded_amount + #{amount} <= amount
            """)
    int applyRefund(@Param("id") Long id, @Param("amount") BigDecimal amount);

    @Update("""
            UPDATE biz_payment_record
               SET status = 'PAYING', offline_verify_status = 'WAIT_VERIFY', receipt_urls = #{receiptUrls},
                   payer_account_name = #{payerAccountName}, payer_account_no_mask = #{payerNoMask},
                   paid_offline_time = #{paidOfflineTime}, bank_remark = #{bankRemark},
                   verify_by = NULL, verify_time = NULL, verify_remark = NULL, update_time = NOW()
             WHERE id = #{id} AND offline_verify_status = 'REJECTED' AND status = 'FAILED'
            """)
    int casResubmitOffline(@Param("id") Long id, @Param("receiptUrls") String receiptUrls,
                           @Param("payerAccountName") String payerAccountName,
                           @Param("payerNoMask") String payerNoMask,
                           @Param("paidOfflineTime") LocalDateTime paidOfflineTime,
                           @Param("bankRemark") String bankRemark);

    @Update("""
            UPDATE biz_payment_record
               SET offline_verify_status = 'VERIFIED', status = 'SUCCESS', verify_by = #{operatorId},
                   verify_time = #{verifyTime}, verify_remark = #{remark}, update_time = NOW()
             WHERE id = #{id} AND offline_verify_status = 'WAIT_VERIFY' AND status = 'PAYING'
            """)
    int casOfflineApprove(@Param("id") Long id, @Param("operatorId") Long operatorId,
                          @Param("verifyTime") LocalDateTime verifyTime, @Param("remark") String remark);

    @Update("""
            UPDATE biz_payment_record
               SET offline_verify_status = 'REJECTED', status = 'FAILED', verify_by = #{operatorId},
                   verify_time = #{verifyTime}, verify_remark = #{remark}, update_time = NOW()
             WHERE id = #{id} AND offline_verify_status = 'WAIT_VERIFY' AND status = 'PAYING'
            """)
    int casOfflineReject(@Param("id") Long id, @Param("operatorId") Long operatorId,
                         @Param("verifyTime") LocalDateTime verifyTime, @Param("remark") String remark);
}
