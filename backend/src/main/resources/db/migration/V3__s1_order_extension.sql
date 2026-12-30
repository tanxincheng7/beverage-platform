-- =====================================================================
-- V3__s1_order_extension.sql — Sprint 1 Task 1.4 order 订单域增量（纯追加，不改 V1/V2）
-- 原因：V1 biz_order 缺少自动收货时间、送货单打印次数、改派序号、物流/司机/签收回传字段、
--      模式 A 分享令牌、开始配货操作人（同操作人幂等）；补充自动收货任务扫描索引。
-- 对应契约：docs/api/order.md；枚举与错误码：docs/03-ENUMS-AND-ERRORS.md
-- =====================================================================

ALTER TABLE biz_order
    ADD COLUMN reassign_seq INT NOT NULL DEFAULT 0 COMMENT '改派序号（幂等单号 orderNo:reassign:{seq}）',
    ADD COLUMN pick_by BIGINT NULL COMMENT '开始配货操作人（同操作人重复点击视为幂等）',
    ADD COLUMN auto_receive_at DATETIME NULL COMMENT '自动收货时间（shipped_at + auto_receive_days）',
    ADD COLUMN print_count INT NOT NULL DEFAULT 0 COMMENT '三联送货单打印次数',
    ADD COLUMN logistics_no VARCHAR(64) NULL COMMENT '第三方物流单号（THIRD_PARTY_LOGISTICS 必填）',
    ADD COLUMN driver_name VARCHAR(64) NULL COMMENT '司机姓名（自有货车，可选）',
    ADD COLUMN driver_plate VARCHAR(32) NULL COMMENT '车牌号（自有货车，可选）',
    ADD COLUMN delivery_proof_url VARCHAR(255) NULL COMMENT '签收单回传凭证 URL',
    ADD COLUMN share_token VARCHAR(64) NULL COMMENT '模式A代下单分享确认令牌',
    ADD KEY idx_order_auto_receive (status, auto_receive_at),
    ADD KEY idx_order_share_token (share_token);
