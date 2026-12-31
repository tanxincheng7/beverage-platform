-- =====================================================================
-- V8__s2_dist_extension.sql — Sprint 2 Task 2.3 分销佣金域增量（纯追加，不改 V1~V7）
-- 原因：
--   1) V1 biz_order 缺少售后期满时间 after_sale_expire_at，佣金定时解锁任务需按 order.after_sale_expire_at < NOW() 判定；
--   2) 佣金流水解锁扫描需要 (status, after_sale_expire_at) 组合索引；
--   3) 提现表缺少银行打款凭证号 payout_voucher_no（与回单图 receipt_url 分离审计）。
-- 对应契约：docs/api/dist.md；枚举与错误码：docs/03-ENUMS-AND-ERRORS.md
-- =====================================================================

ALTER TABLE biz_order
    ADD COLUMN after_sale_expire_at DATETIME NULL COMMENT '售后期满时间（出库后计算，供佣金解锁判定）',
    ADD KEY idx_order_after_sale_expire (after_sale_expire_at);

ALTER TABLE biz_dist_commission_ledger
    ADD KEY idx_commission_ledger_unlock (status, after_sale_expire_at);

ALTER TABLE biz_commission_withdraw
    ADD COLUMN payout_voucher_no VARCHAR(64) NULL COMMENT '银行打款凭证号/流水号';
