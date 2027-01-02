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
    public java.util.List<StoreSfaBrief> listStores(Long salesmanId, String keyword, int offset, int limit) {
        java.util.List<Object> args = new java.util.ArrayList<>();
        String where = storeFilter(salesmanId, keyword, args);
        String sql = "SELECT id, store_no, store_name, province_code, province_name, city_code, city_name, "
                + "address, auth_status, salesman_id, lng, lat FROM biz_store" + where
                + " ORDER BY id DESC LIMIT ? OFFSET ?";
        args.add(limit);
        args.add(offset);
        return jdbcTemplate.query(sql, (rs, rowNum) -> new StoreSfaBrief(
                rs.getLong("id"),
                rs.getString("store_no"),
                rs.getString("store_name"),
                rs.getString("province_code"),
                rs.getString("province_name"),
                rs.getString("city_code"),
                rs.getString("city_name"),
                rs.getString("address"),
                rs.getString("auth_status"),
                (Long) rs.getObject("salesman_id"),
                rs.getBigDecimal("lng"),
                rs.getBigDecimal("lat")), args.toArray());
    }

    @Override
    public long countStores(Long salesmanId, String keyword) {
        java.util.List<Object> args = new java.util.ArrayList<>();
        String where = storeFilter(salesmanId, keyword, args);
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM biz_store" + where, Long.class,
                args.toArray());
        return count == null ? 0L : count;
    }

    private static String storeFilter(Long salesmanId, String keyword, java.util.List<Object> args) {
        StringBuilder where = new StringBuilder(" WHERE deleted = 0");
        if (salesmanId != null) {
            where.append(" AND salesman_id = ?");
            args.add(salesmanId);
        }
        String kw = keyword == null ? "" : keyword.trim();
        if (!kw.isEmpty()) {
            String pattern = "%" + kw + "%";
            where.append(" AND (store_name LIKE ? OR store_no LIKE ?)");
            args.add(pattern);
            args.add(pattern);
        }
        return where.toString();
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
