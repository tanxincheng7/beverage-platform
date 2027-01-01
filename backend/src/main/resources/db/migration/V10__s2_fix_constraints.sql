-- =====================================================================
-- V10__s2_fix_constraints.sql — Sprint 2 Kimi 红队修复约束（纯追加，不改 V1~V9）
-- 原因：多级分销组织树深度不限，ancestor_path 原 VARCHAR(512) 在深层节点会溢出；
--       扩展为 VARCHAR(2048)，并在应用层 createNode/reparent 前置校验返回 422 而非 SQL 500。
-- 对应契约：docs/api/dist.md
-- =====================================================================

ALTER TABLE biz_dist_relation
    MODIFY COLUMN ancestor_path VARCHAR(2048) NOT NULL
    COMMENT '从根到父节点的路径，首尾斜杠（根=/；根的子节点=/{rootId}/）';
