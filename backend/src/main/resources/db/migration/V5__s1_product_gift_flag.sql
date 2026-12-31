-- V5__s1_product_gift_flag.sql
-- Sprint 1 Task 1.6 纯增量扩展（严禁修改 V1~V4）：
-- biz_product_sku 新增 is_gift_only：仅在无独立“仅赠品”标识列时追加。
-- 语义：1 = 赠品专用 SKU，不可作为普通商品直接购买/报价/下单（422 PRODUCT_422_004），仅可经买赠规则发放；
--       0 = 正常在售商品，既可正常售卖，也可同时作为买赠规则赠品发放。

ALTER TABLE biz_product_sku
    ADD COLUMN is_gift_only TINYINT NOT NULL DEFAULT 0
        COMMENT '是否赠品专用（1=仅作赠品不可单独购买/报价/下单；0=正常商品可售卖且可兼作赠品）' AFTER status;
