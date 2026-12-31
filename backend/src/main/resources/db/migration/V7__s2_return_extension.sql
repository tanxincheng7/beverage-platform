-- =====================================================================
-- V7__s2_return_extension.sql — Sprint 2 Task 2.2 售后退货域增量（纯追加，不改 V1~V6）
-- 原因：
--   1) V1 biz_return_order 缺少买赠退货处理方式 gift_refund_mode 与线下人工退款回单号 manual_refund_voucher_no；
--   2) V1 biz_return_item 缺少赠品处理标记 refund_deduct_type（GIFT_RETURNED）；
--   3) V1 biz_return_gift_debt 缺少手动标记操作人 operator_id 审计字段；
--   4) 按订单聚合历史/占用退货箱数需要 (order_id, status) 组合索引。
-- 对应契约：docs/api/return.md；枚举与错误码：docs/03-ENUMS-AND-ERRORS.md
-- =====================================================================

ALTER TABLE biz_return_order
    ADD COLUMN gift_refund_mode VARCHAR(24) NULL COMMENT '买赠退货处理方式：RETURN_GIFT/DEDUCT_REFUND',
    ADD COLUMN manual_refund_voucher_no VARCHAR(64) NULL COMMENT '线下人工退款网银回单号/流水号',
    ADD KEY idx_return_order_order_status (order_id, status);

ALTER TABLE biz_return_item
    ADD COLUMN refund_deduct_type VARCHAR(24) NULL COMMENT '赠品处理标记：GIFT_RETURNED（退回赠品不扣钱）';

ALTER TABLE biz_return_gift_debt
    ADD COLUMN operator_id BIGINT NULL COMMENT '赠品欠款手动标记/冲抵操作人';
