package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.net.http.HttpResponse;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.customer.service.CustomerPublicSeaService;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 4、5：业务员同区域绑定成功 / 跨区域绑定拒绝（STORE_409_002）/ 非归属业务员访问被拒；
 * 90 天公海回收（无订单按 bind_time、有订单按 last_order_at、近 90 天不回收）。
 */
class SalesmanAssignAndPublicSeaIntegrationTest extends CustomerIntegrationTestSupport {

    @Autowired
    private CustomerPublicSeaService customerPublicSeaService;

    @Test
    void salesmanClaimAndAdminAssignEnforceRegion_andNonOwnerDenied() throws Exception {
        long salesman1 = 9110;
        long salesman2 = 9111;
        long manager = 9112;
        long boss = 9113;
        createUser(salesman1, "13900009110", "业务员一", "330000,330100", "SALESMAN");
        createUser(salesman2, "13900009111", "业务员二", "310000", "SALESMAN");
        createUser(manager, "13900009112", "销售经理", null, "SALES_MANAGER");
        createUser(boss, "13900009113", "门店老板", null);
        createStore(9210, "IT-杭州门店", boss, "APPROVED", "330000", "330100", null, null, null);
        createStore(9211, "IT-上海门店", boss, "APPROVED", "310000", "310100", null, null, null);
        createStore(9212, "IT-浙江门店2", boss, "APPROVED", "330000", "330100", null, null, null);
        createMember(9310, 9210, boss, "OWNER", "ENABLED", 1, "");
        createMember(9311, 9211, boss, "OWNER", "ENABLED", 0, "");

        // 业务员一（区域 330000,330100）同区域认领杭州门店成功
        String s1Token = loginAndGetToken("13900009110");
        HttpResponse<String> claim = postJson("/api/v1/customer/stores/9210/claim", "{}", s1Token);
        assertEquals(200, claim.statusCode(), claim.body());
        JsonNode claimData = parse(claim.body()).path("data");
        assertEquals(salesman1, claimData.path("salesmanId").asLong());
        assertEquals(Long.valueOf(salesman1), salesmanIdOf(9210));
        assertNotNull(bindTimeOf(9210));

        // 再次认领已归属门店 → 409 STORE_409_004
        HttpResponse<String> claimAgain = postJson("/api/v1/customer/stores/9210/claim", "{}", s1Token);
        assertEquals(409, claimAgain.statusCode(), claimAgain.body());
        assertEquals("STORE_409_004", parse(claimAgain.body()).path("code").asText());

        // 跨区域认领上海门店 → 409 STORE_409_002
        HttpResponse<String> crossClaim = postJson("/api/v1/customer/stores/9211/claim", "{}", s1Token);
        assertEquals(409, crossClaim.statusCode(), crossClaim.body());
        assertEquals("STORE_409_002", parse(crossClaim.body()).path("code").asText());
        assertNull(salesmanIdOf(9211), "跨区认领失败不得写入归属");

        // 后台分配：销售经理把上海门店分配给业务员二（310000 覆盖）成功
        String managerToken = loginAndGetToken("13900009112");
        HttpResponse<String> assign = postJson("/api/v1/admin/customers/stores/9211/assign-salesman",
                "{\"salesmanId\":9111}", managerToken);
        assertEquals(200, assign.statusCode(), assign.body());
        assertEquals(salesman2, parse(assign.body()).path("data").path("salesmanId").asLong());

        // 后台跨区域分配：把浙江门店(9212)分配给业务员二(310000) → 409 STORE_409_002
        HttpResponse<String> crossAssign = postJson("/api/v1/admin/customers/stores/9212/assign-salesman",
                "{\"salesmanId\":9111}", managerToken);
        assertEquals(409, crossAssign.statusCode(), crossAssign.body());
        assertEquals("STORE_409_002", parse(crossAssign.body()).path("code").asText());
        assertNull(salesmanIdOf(9212), "跨区分配失败不得写入归属");

        // 非归属业务员（业务员二）访问业务员一名下门店 → 403 STORE_403_001
        String s2Token = loginAndGetToken("13900009111");
        HttpResponse<String> denied = get("/api/v1/customer/stores/9210", s2Token);
        assertEquals(403, denied.statusCode(), denied.body());
        assertEquals("STORE_403_001", parse(denied.body()).path("code").asText());

        // 归属业务员访问自己门店成功
        HttpResponse<String> allowed = get("/api/v1/customer/stores/9210", s1Token);
        assertEquals(200, allowed.statusCode(), allowed.body());
        assertEquals(salesman1, parse(allowed.body()).path("data").path("salesmanId").asLong());

        // 非 SALESMAN 角色（无角色老板）认领 → 403 AUTH_403_001
        String bossToken = loginAndGetToken("13900009113");
        HttpResponse<String> notSalesman = postJson("/api/v1/customer/stores/9212/claim", "{}", bossToken);
        assertEquals(403, notSalesman.statusCode(), notSalesman.body());
        assertEquals("AUTH_403_001", parse(notSalesman.body()).path("code").asText());
    }

    @Test
    void reclaimExpiredStoresByLastOrderOrBindTime() {
        long salesman = 9114;
        long boss = 9115;
        createUser(salesman, "13900009114", "回收业务员", "330000", "SALESMAN");
        createUser(boss, "13900009115", "回收老板", null);
        LocalDateTime now = LocalDateTime.of(2026, 12, 30, 10, 0, 0);

        // R1：无订单，绑定已满 91 天 → 回收
        createStore(9220, "IT-超期无单", boss, "APPROVED", "330000", "330100",
                salesman, now.minusDays(91), null);
        // R2：有订单但最近下单已满 91 天（绑定时间近期）→ 回收
        createStore(9221, "IT-超期有单", boss, "APPROVED", "330000", "330100",
                salesman, now.minusDays(5), now.minusDays(91));
        // R3：有订单且近 30 天下过单（即使绑定很久）→ 不回收
        createStore(9222, "IT-近期有单", boss, "APPROVED", "330000", "330100",
                salesman, now.minusDays(200), now.minusDays(30));
        // R4：无订单，仅绑定 10 天 → 不回收
        createStore(9223, "IT-近期绑定", boss, "APPROVED", "330000", "330100",
                salesman, now.minusDays(10), null);

        int reclaimed = customerPublicSeaService.reclaimExpiredStores(now);
        assertEquals(2, reclaimed, "应恰好回收 2 家超期门店");

        // 回收结果断言（原子清空 salesman_id / bind_time）
        assertNull(salesmanIdOf(9220));
        assertNull(bindTimeOf(9220));
        assertEquals(0L, jdbcTemplate.queryForObject("SELECT update_by FROM biz_store WHERE id = 9220", Long.class));
        assertNull(salesmanIdOf(9221));
        assertEquals(Long.valueOf(salesman), salesmanIdOf(9222));
        assertEquals(Long.valueOf(salesman), salesmanIdOf(9223));

        // 审计记录：仅回收的 2 家落 RECLAIM_PUBLIC_SEA
        Integer auditReclaimed = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM biz_customer_audit_log
                 WHERE biz_type = 'RECLAIM_PUBLIC_SEA' AND store_id IN (9220, 9221)
                """, Integer.class);
        assertEquals(2, auditReclaimed);
        Integer auditKept = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM biz_customer_audit_log
                 WHERE biz_type = 'RECLAIM_PUBLIC_SEA' AND store_id IN (9222, 9223)
                """, Integer.class);
        assertEquals(0, auditKept);

        // 幂等：再次执行不重复回收 / 不重复审计
        assertEquals(0, customerPublicSeaService.reclaimExpiredStores(now));
        Integer auditAfterSecondRun = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM biz_customer_audit_log
                 WHERE biz_type = 'RECLAIM_PUBLIC_SEA' AND store_id IN (9220, 9221)
                """, Integer.class);
        assertEquals(2, auditAfterSecondRun);
    }
}
