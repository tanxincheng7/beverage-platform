package com.beverage.platform;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;

/**
 * Task 1.3 warehouse 集成测试支撑：每个用例前清空仓储域与商品测试种子（mysql-test 专用测试库）+ Redis 会话。
 */
public abstract class WarehouseIntegrationTestSupport extends CustomerIntegrationTestSupport {

    @BeforeEach
    void cleanWarehouseFixtures() {
        jdbcTemplate.update("DELETE FROM biz_stock_log");
        jdbcTemplate.update("DELETE FROM biz_stock_transfer");
        jdbcTemplate.update("DELETE FROM biz_warehouse_stock");
        jdbcTemplate.update("DELETE FROM biz_warehouse_coverage");
        jdbcTemplate.update("DELETE FROM biz_freight_template");
        jdbcTemplate.update("DELETE FROM biz_warehouse");
        jdbcTemplate.update("DELETE FROM biz_product_sku WHERE id BETWEEN 8000 AND 8099");
        jdbcTemplate.update("DELETE FROM biz_product_spu WHERE id BETWEEN 8000 AND 8099");
        jdbcTemplate.update("DELETE FROM sys_user_role WHERE user_id BETWEEN 9670 AND 9679");
        jdbcTemplate.update("DELETE FROM sys_user WHERE id BETWEEN 9670 AND 9679");
    }

    protected void seedSku(long skuId, String skuName) {
        jdbcTemplate.update("""
                INSERT INTO biz_product_sku (id, spu_id, sku_code, name, box_qty, base_price, moq, status)
                VALUES (?, 1, ?, ?, 24, 10.00, 1, 'ON_SHELF')
                """, skuId, "WSKU" + skuId, skuName);
    }

    protected void seedWarehouse(long id, String name, String type, String provinceCode, String cityCode,
                                 int isDefault, String status) {
        jdbcTemplate.update("""
                INSERT INTO biz_warehouse (id, warehouse_no, name, type, province_code, city_code, is_default, sort, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?)
                """, id, "WH" + id, name, type, provinceCode, cityCode, isDefault, status);
    }

    protected void seedCoverage(long id, long warehouseId, String provinceCode, String cityCode, int priority) {
        jdbcTemplate.update("""
                INSERT INTO biz_warehouse_coverage (id, warehouse_id, province_code, city_code, priority, status)
                VALUES (?, ?, ?, ?, ?, 1)
                """, id, warehouseId, provinceCode, cityCode, priority);
    }

    protected void seedStock(long warehouseId, long skuId, int physical, int locked, int available, int scrap) {
        jdbcTemplate.update("""
                INSERT INTO biz_warehouse_stock
                    (id, warehouse_id, sku_id, physical_qty, locked_qty, available_qty, scrap_qty, version)
                VALUES (?, ?, ?, ?, ?, ?, ?, 0)
                """, warehouseId * 100000L + skuId, warehouseId, skuId, physical, locked, available, scrap);
    }

    protected Map<String, Object> stockRow(long warehouseId, long skuId) {
        return jdbcTemplate.queryForMap(
                "SELECT physical_qty, locked_qty, available_qty, scrap_qty FROM biz_warehouse_stock "
                        + "WHERE warehouse_id = ? AND sku_id = ?", warehouseId, skuId);
    }

    protected int intField(Map<String, Object> row, String column) {
        return ((Number) row.get(column)).intValue();
    }

    protected HttpResponse<String> httpDelete(String path, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url(path))).DELETE();
        if (token != null) {
            builder.header("satoken", token);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }
}
