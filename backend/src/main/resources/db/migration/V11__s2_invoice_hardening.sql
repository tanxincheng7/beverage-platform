-- =====================================================================
-- V11__s2_invoice_hardening.sql — Sprint 2 封板前 M4 异构狙击修复（纯追加，不改 V1~V10）
-- 原因：
--   1) 蓝字发票号（invoice_no）与红字发票号（red_invoice_no）需数据库级唯一约束防重复开票/重复红冲；
--   2) 开票申请需在提交时快照抬头完整信息（title_snapshot JSON），避免抬头后续修改影响已提交申请。
-- 说明：MySQL 8 UNIQUE 索引允许多个 NULL，未开票/未红冲行不受影响。
-- 对应契约：docs/api/invoice-and-export.md
-- =====================================================================

ALTER TABLE biz_invoice_request
    ADD COLUMN title_snapshot JSON NULL COMMENT '开票抬头快照（提交申请时的抬头完整信息）' AFTER title_id,
    ADD COLUMN red_invoice_no VARCHAR(64) NULL COMMENT '红字发票号码（财务红冲时写入）' AFTER invoice_no,
    ADD UNIQUE KEY uk_invoice_no (invoice_no),
    ADD UNIQUE KEY uk_red_invoice_no (red_invoice_no);
