-- =====================================================================
-- V6__s2_credit_extension.sql — Sprint 2 Task 2.1 credit 赊销域增量（纯追加，不改 V1~V5）
-- 原因：
--   1) V1 biz_credit_bill_order 缺少账单结清核销标记 is_paid_off（PART_PAID 不置位，SETTLED 置 1）；
--   2) V1 biz_credit_repayment 缺少线上还款关联支付单 payment_id、线下回单驳回原因 reject_reason、
--      财务审核人/审核时间 verify_by/verify_time，以及 request_no 唯一幂等约束与门店状态查询索引。
-- 对应契约：docs/api/credit.md；枚举与错误码：docs/03-ENUMS-AND-ERRORS.md
-- =====================================================================

ALTER TABLE biz_credit_bill_order
    ADD COLUMN is_paid_off TINYINT NOT NULL DEFAULT 0 COMMENT '账单结清核销标记 0/1（账单 SETTLED 时置 1，PART_PAID 保持 0）',
    ADD KEY idx_bill_order_bill_paid (bill_id, is_paid_off);

ALTER TABLE biz_credit_repayment
    ADD COLUMN payment_id BIGINT NULL COMMENT '线上还款关联支付单ID（biz_payment_record.id，biz_type=CREDIT_REPAY）',
    ADD COLUMN reject_reason VARCHAR(255) NULL COMMENT '线下对公回单财务驳回原因',
    ADD COLUMN verify_by BIGINT NULL COMMENT '线下回单财务审核人',
    ADD COLUMN verify_time DATETIME NULL COMMENT '线下回单财务审核时间',
    ADD UNIQUE KEY uk_repayment_request_no (request_no),
    ADD KEY idx_repayment_payment (payment_id),
    ADD KEY idx_repayment_store_status (store_id, status);
