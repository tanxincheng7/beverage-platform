package com.beverage.platform;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;

import tools.jackson.databind.JsonNode;

/**
 * Task 1.2 product 商品域集成测试支撑：每个用例前清空商品域全部测试数据（mysql-test 为专用测试库）+ Redis 会话。
 */
public abstract class ProductIntegrationTestSupport extends CustomerIntegrationTestSupport {

    @BeforeEach
    void cleanProductFixtures() {
        jdbcTemplate.update("DELETE FROM biz_store_favorite");
        jdbcTemplate.update("DELETE FROM biz_sku_ladder_price");
        jdbcTemplate.update("DELETE FROM biz_sku_tier_region_price");
        jdbcTemplate.update("DELETE FROM biz_sku_store_price");
        jdbcTemplate.update("DELETE FROM biz_sku_area_rule");
        jdbcTemplate.update("DELETE FROM biz_promo_gift_rule");
        jdbcTemplate.update("DELETE FROM biz_product_sku");
        jdbcTemplate.update("DELETE FROM biz_product_spu");
        jdbcTemplate.update("DELETE FROM biz_category");
        // 清理商品测试专用用户 9600-9699 / 门店 9700-9799 及其关联
        jdbcTemplate.update("""
                DELETE FROM biz_customer_audit_log
                 WHERE store_id BETWEEN 9700 AND 9799
                    OR target_user_id BETWEEN 9600 AND 9699
                    OR operator_id BETWEEN 9600 AND 9699
                """);
        jdbcTemplate.update("DELETE FROM biz_handover_log WHERE from_user_id BETWEEN 9600 AND 9699 OR to_user_id BETWEEN 9600 AND 9699 OR operator_id BETWEEN 9600 AND 9699");
        jdbcTemplate.update("DELETE FROM biz_store_member WHERE store_id BETWEEN 9700 AND 9799 OR user_id BETWEEN 9600 AND 9699");
        jdbcTemplate.update("DELETE FROM biz_store WHERE id BETWEEN 9700 AND 9799 OR owner_user_id BETWEEN 9600 AND 9699");
        jdbcTemplate.update("DELETE FROM sys_user_role WHERE user_id BETWEEN 9600 AND 9699");
        jdbcTemplate.update("DELETE FROM sys_user WHERE id BETWEEN 9600 AND 9699");
    }

    /** 创建并绑定为 OWNER 的门店（可指定认证状态 / 省市 / 客户等级 / 是否默认门店） */
    protected long createOwnedStore(long storeId, long ownerUserId, String authStatus,
                                    String provinceCode, String cityCode, String customerLevel, int isDefault) {
        createStore(storeId, "IT-店铺" + storeId, ownerUserId, authStatus, provinceCode, cityCode, null, null, null);
        jdbcTemplate.update("UPDATE biz_store SET customer_level = ? WHERE id = ?", customerLevel, storeId);
        createMember(storeId * 10 + 1, storeId, ownerUserId, "OWNER", "ENABLED", isDefault, "");
        return storeId;
    }

    protected void seedCategory(long id, String name) {
        jdbcTemplate.update("INSERT INTO biz_category (id, parent_id, name, sort, status) VALUES (?, 0, ?, 0, 'ENABLED')",
                id, name);
    }

    protected void seedSpu(long id, long categoryId, String name, String status) {
        jdbcTemplate.update("""
                INSERT INTO biz_product_spu (id, category_id, spu_code, name, unit, status)
                VALUES (?, ?, ?, ?, '箱', ?)
                """, id, categoryId, "SPU" + id, name, status);
    }

    protected void seedSku(long id, long spuId, String name, BigDecimal basePrice, int moq,
                           String mixGroup, String status) {
        jdbcTemplate.update("""
                INSERT INTO biz_product_sku (id, spu_id, sku_code, name, flavor, box_qty, base_price, moq, mix_group, status)
                VALUES (?, ?, ?, ?, ?, 24, ?, ?, ?, ?)
                """, id, spuId, "SKU" + id, name, name, basePrice, moq, mixGroup, status);
    }

    /** 便捷：一次性创建 分类 9900 + SPU 9901 + SKU */
    protected void seedSimpleProduct(long skuId, String skuName, BigDecimal basePrice, int moq, String mixGroup) {
        seedCategory(9900, "测试分类");
        seedSpu(9901, 9900, "测试SPU", "ON_SHELF");
        seedSku(skuId, 9901, skuName, basePrice, moq, mixGroup, "ON_SHELF");
    }

    protected void seedAreaRule(long id, String targetType, long targetId, String ruleType,
                                String provinceCode, String cityCode) {
        jdbcTemplate.update("""
                INSERT INTO biz_sku_area_rule (id, target_type, target_id, rule_type, province_code, city_code, status)
                VALUES (?, ?, ?, ?, ?, ?, 1)
                """, id, targetType, targetId, ruleType, provinceCode == null ? "" : provinceCode,
                cityCode == null ? "" : cityCode);
    }

    protected void seedStorePrice(long id, long skuId, long storeId, BigDecimal price,
                                  LocalDateTime start, LocalDateTime end) {
        jdbcTemplate.update("""
                INSERT INTO biz_sku_store_price (id, sku_id, store_id, price, effective_start, effective_end, status)
                VALUES (?, ?, ?, ?, ?, ?, 1)
                """, id, skuId, storeId, price, start, end);
    }

    protected void seedTierPrice(long id, long skuId, String customerLevel, String provinceCode,
                                 String cityCode, BigDecimal price, int priority) {
        jdbcTemplate.update("""
                INSERT INTO biz_sku_tier_region_price
                    (id, sku_id, customer_level, province_code, city_code, price, priority, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, 1)
                """, id, skuId, customerLevel == null ? "" : customerLevel,
                provinceCode == null ? "" : provinceCode, cityCode == null ? "" : cityCode, price, priority);
    }

    protected void seedLadderPrice(long id, long skuId, int minQty, Integer maxQty, BigDecimal price) {
        jdbcTemplate.update("""
                INSERT INTO biz_sku_ladder_price (id, sku_id, min_qty, max_qty, price, status)
                VALUES (?, ?, ?, ?, ?, 1)
                """, id, skuId, minQty, maxQty, price);
    }

    protected void switchStore(String token, long storeId) throws Exception {
        var resp = postJson("/api/v1/auth/switch-store", "{\"storeId\":" + storeId + "}", token);
        if (resp.statusCode() != 200) {
            throw new IllegalStateException("switch-store failed: " + resp.statusCode() + " " + resp.body());
        }
    }

    protected String quoteBody(long skuId, int qty) {
        return "{\"items\":[{\"skuId\":" + skuId + ",\"qty\":" + qty + "}]}";
    }

    protected java.util.List<Long> skuIds(JsonNode dataArray) {
        java.util.List<Long> ids = new java.util.ArrayList<>();
        for (JsonNode node : dataArray) {
            ids.add(node.path("skuId").asLong());
        }
        return ids;
    }
}
