-- =====================================================================
-- V9__s2_sfa_invoice_extension.sql — Sprint 2 Task 2.4 SFA 坐标提报审核 + 发票申请订单关联（纯追加，不改 V1~V8）
-- 原因：
--   1) V1 无门店坐标提报审核留痕表，需 biz_store_coordinate_submit 支持首次坐标提报/审核锁定；
--   2) V1 biz_invoice_request 仅有 order_ids JSON，无法用唯一约束防止同一订单被并发/重复开票，
--      新增 biz_invoice_request_order(order_id UNIQUE) 关联表；驳回时删除关联行释放订单；
--   3) V1 biz_invoice_request 无独立驳回原因列，新增 reject_reason。
-- 对应契约：docs/api/sfa.md、docs/api/invoice-and-export.md
-- =====================================================================

CREATE TABLE biz_store_coordinate_submit (
    id                  BIGINT        NOT NULL,
    store_id            BIGINT        NOT NULL COMMENT '门店ID',
    salesman_id         BIGINT        NOT NULL COMMENT '提报业务员ID（门店归属业务员）',
    lng                 DECIMAL(10,6) NOT NULL COMMENT '提报经度（gcj02）',
    lat                 DECIMAL(10,6) NOT NULL COMMENT '提报纬度（gcj02）',
    coordinate_system   VARCHAR(10)   NOT NULL DEFAULT 'gcj02' COMMENT '坐标系固定 gcj02',
    status              VARCHAR(16)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/APPROVED/REJECTED',
    audit_by            BIGINT        NULL,
    audit_time          DATETIME      NULL,
    audit_remark        VARCHAR(255)  NULL,
    idempotent_key      VARCHAR(128)  NOT NULL COMMENT '幂等键：store-coord:{storeId}:{salesmanId}:{lng}:{lat}',
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_store_coord_idempotent (idempotent_key),
    KEY idx_store_coord_store_status (store_id, status),
    KEY idx_store_coord_salesman (salesman_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='门店首次坐标提报审核';

CREATE TABLE biz_invoice_request_order (
    id                  BIGINT        NOT NULL,
    request_id          BIGINT        NOT NULL COMMENT '开票申请ID',
    order_id            BIGINT        NOT NULL COMMENT '订单ID（唯一：同一订单仅可处于一条有效申请）',
    store_id            BIGINT        NOT NULL,
    invoiced_amount     DECIMAL(12,2) NOT NULL COMMENT '该订单可开票金额快照（total_amount - refunded_amount）',
    create_time         DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_invoice_request_order (order_id),
    KEY idx_invoice_request_order_req (request_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='开票申请-订单关联（防重复开票）';

ALTER TABLE biz_invoice_request
    ADD COLUMN reject_reason VARCHAR(255) NULL COMMENT '财务驳回原因' AFTER remark;
