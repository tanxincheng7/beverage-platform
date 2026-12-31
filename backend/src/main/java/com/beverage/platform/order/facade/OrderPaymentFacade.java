package com.beverage.platform.order.facade;

import java.math.BigDecimal;

/**
 * 订单支付状态回写 Facade（供 Task 1.5 payment 回调调用；order 不反向依赖 payment）。
 */
public interface OrderPaymentFacade {

    OrderPaymentSnapshot getOrderForPayment(Long orderId);

    /** 锁定订单行（SELECT ... FOR UPDATE）并返回最新快照；必须在调用方事务内使用（支付创建/回调入账与取消互斥）；不存在 404 ORDER_404_001 */
    OrderPaymentSnapshot lockOrderForPayment(Long orderId);

    /** 线上支付成功：仅 WAIT_PAY，金额必须等于 total_amount；WAIT_PAY -> PAID_WAIT_PICK */
    void markPaid(Long orderId, String payChannel, BigDecimal paidAmount, String thirdTxnNo);

    /** 对上回单上传后：仅 WAIT_PAY + OFFLINE_TRANSFER，置 offline_verify_status = WAIT_VERIFY */
    void markOfflineVerifying(Long orderId);

    /** 财务核销对公转账：仅 WAIT_PAY + WAIT_VERIFY -> PAID_WAIT_PICK（VERIFIED） */
    void markOfflineVerified(Long orderId, Long operatorId);

    /** 原路退款完成：仅 REFUNDING -> REFUNDED */
    void markRefundCompleted(Long orderId, BigDecimal refundAmount);

    /** 财务驳回对公回单：仅 WAIT_PAY + WAIT_VERIFY -> offline_verify_status = REJECTED（允许重提回单/改用线上支付） */
    void markOfflineRejected(Long orderId);

    /** 赊销出库切账：绑定订单所属月结账单（仅 bill_id IS NULL 时写入；同账单重复调用幂等） */
    void bindCreditBill(Long orderId, Long billId, String billMonth);
}
