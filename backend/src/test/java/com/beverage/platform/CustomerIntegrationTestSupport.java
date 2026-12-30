package com.beverage.platform;

import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * Sprint 1 Task 1.1（customer 门店域）集成测试支撑：
 * 固定测试数据 ID 区间：用户 9100-9199 / 门店 9200-9299 / 成员 9300-9399 / 交接日志 9400-9499；
 * 以及 API 创建（store_name 以 IT- 开头）的门店。每个用例前清理本区间数据，避免相互污染。
 */
public abstract class CustomerIntegrationTestSupport extends BaseIntegrationTest {

    @BeforeEach
    void cleanCustomerFixtures() {
        // 清除 Sa-Token 会话（Redis db15），避免固定测试用户ID的 currentStoreId 跨用例/跨轮次残留
        java.util.Set<String> saKeys = stringRedisTemplate.keys("satoken:*");
        if (saKeys != null && !saKeys.isEmpty()) {
            stringRedisTemplate.delete(saKeys);
        }
        jdbcTemplate.update("""
                DELETE FROM biz_customer_audit_log
                 WHERE store_id IN (SELECT id FROM biz_store WHERE store_name LIKE 'IT-%')
                    OR store_id BETWEEN 9200 AND 9299
                    OR target_user_id BETWEEN 9100 AND 9199
                    OR operator_id BETWEEN 9100 AND 9199
                """);
        jdbcTemplate.update("""
                DELETE FROM biz_handover_log
                 WHERE id BETWEEN 9400 AND 9499
                    OR from_user_id BETWEEN 9100 AND 9199
                    OR to_user_id BETWEEN 9100 AND 9199
                    OR operator_id BETWEEN 9100 AND 9199
                """);
        jdbcTemplate.update("""
                DELETE FROM biz_store_member
                 WHERE store_id BETWEEN 9200 AND 9299
                    OR store_id IN (SELECT id FROM biz_store WHERE store_name LIKE 'IT-%')
                    OR user_id BETWEEN 9100 AND 9199
                """);
        jdbcTemplate.update("""
                DELETE FROM biz_store
                 WHERE id BETWEEN 9200 AND 9299
                    OR store_name LIKE 'IT-%'
                    OR owner_user_id BETWEEN 9100 AND 9199
                """);
        jdbcTemplate.update("DELETE FROM sys_user_role WHERE user_id BETWEEN 9100 AND 9199");
        jdbcTemplate.update("DELETE FROM sys_user WHERE id BETWEEN 9100 AND 9199");
    }

    protected long createUser(long id, String phone, String nickname, String salesRegionCode, String... roleCodes) {
        String hash = new BCryptPasswordEncoder().encode(RAW_PASSWORD);
        jdbcTemplate.update("""
                INSERT INTO sys_user (id, phone, password_hash, nickname, user_type, status, sales_region_code)
                VALUES (?, ?, ?, ?, 'STORE', 'ENABLED', ?)
                """, id, phone, hash, nickname, salesRegionCode);
        for (String roleCode : roleCodes) {
            Long roleId = jdbcTemplate.queryForObject("SELECT id FROM sys_role WHERE code = ?", Long.class, roleCode);
            jdbcTemplate.update("INSERT INTO sys_user_role (id, user_id, role_id) VALUES (?, ?, ?)",
                    id * 1000 + roleId, id, roleId);
        }
        return id;
    }

    protected long createStore(long id, String storeName, Long ownerUserId, String authStatus,
                               String provinceCode, String cityCode, Long salesmanId,
                               LocalDateTime bindTime, LocalDateTime lastOrderAt) {
        jdbcTemplate.update("""
                INSERT INTO biz_store (id, store_no, store_name, owner_user_id, contact_name, contact_phone,
                                       province_code, city_code, address, lng, lat, coordinate_system, auth_status,
                                       customer_level, salesman_id, bind_time, last_order_at, status, create_by, update_by)
                VALUES (?, ?, ?, ?, '联系人', '13900000000', ?, ?, '测试地址', 121.550000, 29.880000, 'gcj02', ?,
                        'STANDARD', ?, ?, ?, 'ACTIVE', ?, ?)
                """, id, "ST" + id, storeName, ownerUserId, provinceCode, cityCode, authStatus,
                salesmanId, bindTime, lastOrderAt, ownerUserId, ownerUserId);
        return id;
    }

    protected long createMember(long id, long storeId, long userId, String role, String status,
                                int isDefault, String permissions) {
        jdbcTemplate.update("""
                INSERT INTO biz_store_member (id, store_id, user_id, member_role, permissions, is_default, status, create_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, id, storeId, userId, role, permissions == null ? "" : permissions, isDefault, status, userId);
        return id;
    }

    protected Long salesmanIdOf(long storeId) {
        return jdbcTemplate.queryForObject("SELECT salesman_id FROM biz_store WHERE id = ?", Long.class, storeId);
    }

    protected LocalDateTime bindTimeOf(long storeId) {
        return jdbcTemplate.queryForObject("SELECT bind_time FROM biz_store WHERE id = ?", LocalDateTime.class, storeId);
    }
}
