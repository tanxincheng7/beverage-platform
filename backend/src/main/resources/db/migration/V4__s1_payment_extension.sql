-- V4__s1_payment_extension.sql
-- Sprint 1 Task 1.5 payment 纯增量扩展（严禁修改 V1/V2/V3）：
-- 1) biz_payment_record：新增 biz_type（回调业务路由 ORDER/CREDIT_REPAY）、bank_remark（对公打款备注/流水尾号）
--    及查单/补偿扫描索引；
-- 2) biz_refund_record：out_refund_no 唯一索引（同一商户退款单号严禁重复退款）、补偿重试计数与扫描索引。

ALTER TABLE biz_payment_record
    ADD COLUMN biz_type VARCHAR(24) NOT NULL DEFAULT 'ORDER' COMMENT '支付业务类型：ORDER 订单支付 / CREDIT_REPAY 赊销还款（预留）' AFTER store_id,
    ADD COLUMN bank_remark VARCHAR(128) NULL COMMENT '对公转账打款银行备注/流水尾号' AFTER paid_offline_time,
    ADD KEY idx_payment_out_trade_no (out_trade_no),
    ADD KEY idx_payment_status_update (status, update_time);

ALTER TABLE biz_refund_record
    ADD UNIQUE KEY uk_refund_out_refund_no (out_refund_no),
    ADD COLUMN retry_count INT NOT NULL DEFAULT 0 COMMENT '补偿重试次数',
    ADD COLUMN last_retry_time DATETIME NULL COMMENT '最近补偿重试时间',
    ADD KEY idx_refund_status_update (status, update_time);
