package com.beverage.platform.customer.facade;

import java.math.BigDecimal;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class StoreSfaFacadeImpl implements StoreSfaFacade {

    private final JdbcTemplate jdbcTemplate;

    public StoreSfaFacadeImpl(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public long countStoresBySalesman(Long salesmanId) {
        if (salesmanId == null) {
            return 0L;
        }
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_store WHERE salesman_id = ? AND deleted = 0", Long.class, salesmanId);
        return count == null ? 0L : count;
    }

    @Override
    public boolean lockFirstCoordinate(Long storeId, BigDecimal lng, BigDecimal lat) {
        if (storeId == null || lng == null || lat == null) {
            return false;
        }
        int affected = jdbcTemplate.update("""
                UPDATE biz_store
                   SET lng = ?, lat = ?, coordinate_system = 'gcj02', update_time = NOW()
                 WHERE id = ? AND deleted = 0 AND lng IS NULL AND lat IS NULL
                """, lng, lat, storeId);
        return affected == 1;
    }

    @Override
    public boolean lockStoreRow(Long storeId) {
        if (storeId == null) {
            return false;
        }
        return !jdbcTemplate.queryForList(
                "SELECT id FROM biz_store WHERE id = ? AND deleted = 0 FOR UPDATE", Long.class, storeId).isEmpty();
    }
}
