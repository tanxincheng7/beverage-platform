-- =====================================================================
-- V12__s3_mobile_support.sql — Sprint 3 移动端上线支持增量（纯追加，不改 V1~V11）
-- 说明：
--   1. sys_user 追加 deleted_at 记录自助账号注销时间；注销时 status='DELETED'、
--      phone 匿名化为 DEL+base36(id)（≤20 字符，释放手机号唯一键），历史订单/账本保留不变。
-- =====================================================================
ALTER TABLE sys_user
    ADD COLUMN deleted_at DATETIME NULL COMMENT '账号注销时间（status=DELETED）' AFTER status;
