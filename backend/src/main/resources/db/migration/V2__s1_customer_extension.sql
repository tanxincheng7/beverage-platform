-- =====================================================================
-- V2__s1_customer_extension.sql — Sprint 1 Task 1.1 customer 门店域增量
-- 说明：
--   1. 仅追加（ADD COLUMN / ADD KEY / CREATE TABLE），绝不修改 V1__init.sql 既有定义
--   2. V1 缺失列：业务员负责区域编码（跨区绑定校验）与 STAFF 权限位；补充公海回收审计表与扫描索引
--   3. 对应滚动契约：docs/api/customer.md；枚举与错误码：docs/03-ENUMS-AND-ERRORS.md
-- =====================================================================

ALTER TABLE sys_user
    ADD COLUMN sales_region_code VARCHAR(64) NULL COMMENT '业务员负责区域编码（逗号分隔省/市编码，如 330000,330100；* 表示全部；空=无覆盖）' AFTER remark;

ALTER TABLE biz_store_member
    ADD COLUMN permissions VARCHAR(255) NOT NULL DEFAULT '' COMMENT 'STAFF 权限位（逗号分隔：ORDER_VIEW,ORDER_PLACE）' AFTER member_role;

ALTER TABLE biz_store
    ADD KEY idx_store_salesman_bind_time (salesman_id, bind_time);

CREATE TABLE biz_customer_audit_log (
    id                  BIGINT       NOT NULL COMMENT '主键（MyBatis-Plus 雪花）',
    biz_type            VARCHAR(32)  NOT NULL COMMENT 'RECLAIM_PUBLIC_SEA / STORE_AUDIT / ASSIGN_SALESMAN / MEMBER_ADD / MEMBER_UPDATE',
    store_id            BIGINT       NULL COMMENT '门店ID',
    target_user_id      BIGINT       NULL COMMENT '目标用户ID（如被回收的原业务员、被新增的子账号）',
    operator_id         BIGINT       NULL COMMENT '操作人用户ID（系统任务为 NULL 或 0）',
    detail              JSON         NULL COMMENT '操作明细快照（JSON）',
    create_time         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_customer_audit_store (store_id),
    KEY idx_customer_audit_type_time (biz_type, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='客户域操作审计日志（只增不删）';
