package com.beverage.platform.customer.service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.beverage.platform.common.constant.BusinessConstants;
import com.beverage.platform.common.enums.CustomerAuditBizType;
import com.beverage.platform.customer.facade.CustomerMaintenanceFacade;
import com.beverage.platform.customer.mapper.StoreMapper;

/**
 * 客户公海回收：绑定后 N 天（sys_config.customer_public_sea_days，默认 90）无复购的门店原子回公海。
 * 供后续 job 模块定时调用。
 */
@Service
public class CustomerPublicSeaService implements CustomerMaintenanceFacade {

    private static final Logger log = LoggerFactory.getLogger(CustomerPublicSeaService.class);
    private static final int DEFAULT_PUBLIC_SEA_DAYS = 90;

    private final StoreMapper storeMapper;
    private final JdbcTemplate jdbcTemplate;
    private final CustomerAuditService customerAuditService;

    public CustomerPublicSeaService(StoreMapper storeMapper,
                                    JdbcTemplate jdbcTemplate,
                                    CustomerAuditService customerAuditService) {
        this.storeMapper = storeMapper;
        this.jdbcTemplate = jdbcTemplate;
        this.customerAuditService = customerAuditService;
    }

    private record Candidate(long storeId, long salesmanId) {
    }

    /**
     * 扫描并回收超期未复购门店（V1 列：salesman_id / bind_time / last_order_at）：
     * 有订单：last_order_at < now - days；无订单：bind_time < now - days。
     * 每条候选以条件 UPDATE 原子回收（影响行数 == 1 才计成功）并写入 biz_customer_audit_log。
     *
     * @param now 基准时间（由调用方传入，便于测试与定时任务统一时间口径）
     * @return 本次实际回收门店数
     */
    @Override
    @Transactional
    public int reclaimExpiredStores(LocalDateTime now) {
        int days = readPublicSeaDays();
        LocalDateTime cutoff = now.minusDays(days);
        List<Candidate> candidates = jdbcTemplate.query("""
                SELECT id, salesman_id
                  FROM biz_store
                 WHERE deleted = 0
                   AND salesman_id IS NOT NULL
                   AND ((last_order_at IS NOT NULL AND last_order_at < ?)
                        OR (last_order_at IS NULL AND bind_time IS NOT NULL AND bind_time < ?))
                """, (rs, i) -> new Candidate(rs.getLong("id"), rs.getLong("salesman_id")), cutoff, cutoff);

        int reclaimed = 0;
        for (Candidate candidate : candidates) {
            int affected = storeMapper.reclaimStore(candidate.storeId(), candidate.salesmanId(), cutoff);
            if (affected == 1) {
                reclaimed++;
                Map<String, Object> detail = new LinkedHashMap<>();
                detail.put("cutoff", cutoff.toString());
                detail.put("days", days);
                customerAuditService.record(CustomerAuditBizType.RECLAIM_PUBLIC_SEA,
                        candidate.storeId(), candidate.salesmanId(), null, detail);
            }
        }
        log.info("public sea reclaim done now={} days={} candidates={} reclaimed={}",
                now, days, candidates.size(), reclaimed);
        return reclaimed;
    }

    private int readPublicSeaDays() {
        List<String> values = jdbcTemplate.queryForList(
                "SELECT config_value FROM sys_config WHERE config_key = ?",
                String.class, BusinessConstants.ConfigKey.CUSTOMER_PUBLIC_SEA_DAYS);
        if (values.isEmpty() || values.get(0) == null) {
            return DEFAULT_PUBLIC_SEA_DAYS;
        }
        try {
            int days = Integer.parseInt(values.get(0).trim());
            return days > 0 ? days : DEFAULT_PUBLIC_SEA_DAYS;
        } catch (NumberFormatException e) {
            log.warn("invalid customer_public_sea_days config, fallback to {}", DEFAULT_PUBLIC_SEA_DAYS);
            return DEFAULT_PUBLIC_SEA_DAYS;
        }
    }
}
