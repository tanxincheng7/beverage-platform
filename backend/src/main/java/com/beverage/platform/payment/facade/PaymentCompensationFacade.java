package com.beverage.platform.payment.facade;

import java.time.LocalDateTime;

/**
 * 支付补偿任务对外 Facade（供 job 模块定时调度调用；不暴露 payment 内部 service/mapper）。
 */
public interface PaymentCompensationFacade {

    /** 主动查单补偿超 3 分钟 PAYING 支付单（SUCCESS 幂等入账 / CLOSED 关单） */
    int compensateStalePayments(LocalDateTime now);

    /** 查单/重试补偿超 3 分钟 PENDING/PROCESSING 退款单（同一 out_refund_no 绝不重复退款） */
    int compensateStaleRefunds(LocalDateTime now);

    /** 兜底扫描异常支付单（订单已取消或同订单已有更早成功支付单，且无退款记录），幂等补建并退还未处理款项 */
    int compensateLatePaidPaymentsWithoutRefund();
}
