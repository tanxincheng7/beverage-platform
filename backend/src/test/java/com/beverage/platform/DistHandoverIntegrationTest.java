package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 8：离职交接佣金域 Hook——
 * 组织关系树整棵子树挂到接收业务员节点下（防环、无孤儿）、离职节点 DISABLED；
 * 离职业务员负数佣金账户严禁清零，保留负余额并写入 biz_handover_log 审计摘要。
 */
class DistHandoverIntegrationTest extends DistIntegrationTestSupport {

    private String handoverBody(long from, long to, long storeId, String remark) {
        return "{\"fromSalesmanId\":" + from + ",\"toSalesmanId\":" + to + ",\"storeIds\":[" + storeId
                + "],\"mode\":\"RESIGNATION\",\"remark\":\"" + remark + "\"}";
    }

    @Test
    void handoverMigratesRelationSubtreeKeepsNegativeAccountAndWritesAuditSummary() throws Exception {
        seedCreditBase();
        createUser(9110L, "13900009110", "门店老板", null);
        createUser(9111L, "13900009111", "离职业务员", "330000", "SALESMAN");
        createUser(9112L, "13900009112", "接收业务员", "310000", "SALESMAN");
        createUser(9113L, "13900009113", "销售经理", null, "SALES_MANAGER");
        createUser(9114L, "13900009114", "下级业务员", "330000", "SALESMAN");
        createUser(9115L, "13900009115", "下下级业务员", "330000", "SALESMAN");
        createStore(9230L, "IT-交接门店", 9110L, "APPROVED", "330000", "330100",
                9111L, LocalDateTime.now().minusDays(20), null);

        // 关系树：root(9121) -> from(9111) -> child(9114) -> grandchild(9115)；root -> to(9112)
        seedRelation(7040L, 9121L, null, "/", 0, "ACTIVE");
        seedRelation(7041L, 9111L, 7040L, "/7040/", 1, "ACTIVE");
        seedRelation(7042L, 9114L, 7041L, "/7040/7041/", 2, "ACTIVE");
        seedRelation(7043L, 9115L, 7042L, "/7040/7041/7042/", 3, "ACTIVE");
        seedRelation(7044L, 9112L, 7040L, "/7040/", 1, "ACTIVE");
        // 离职业务员负数账户（欠款挂账 30.50）与接收业务员正账户
        seedCommissionAccountWithId(9401L, 9111L, "-30.50", "0.00", "100.00");
        seedCommissionAccountWithId(9402L, 9112L, "12.00", "0.00", "0.00");

        String managerToken = loginAndGetToken("13900009113");
        HttpResponse<String> resp = postJson("/api/v1/admin/customers/handover",
                handoverBody(9111L, 9112L, 9230L, "离职交接"), managerToken);
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode data = parse(resp.body()).path("data");
        assertEquals(1, data.path("transferCount").asInt());
        long handoverLogId = data.path("handoverLogId").asLong();

        // 门店归属迁移
        assertEquals(Long.valueOf(9112L), salesmanIdOf(9230L));

        // 子树整体挂到接收业务员节点 7044 下：路径/深度精确重写，离职节点 DISABLED
        Map<String, Object> fromNode = relationRow(7041L);
        assertEquals(7044L, ((Number) fromNode.get("parent_id")).longValue());
        assertEquals("/7040/7044/", fromNode.get("ancestor_path"));
        assertEquals(2, ((Number) fromNode.get("depth")).intValue());
        assertEquals("DISABLED", fromNode.get("status"));

        Map<String, Object> childNode = relationRow(7042L);
        assertEquals(7041L, ((Number) childNode.get("parent_id")).longValue());
        assertEquals("/7040/7044/7041/", childNode.get("ancestor_path"));
        assertEquals(3, ((Number) childNode.get("depth")).intValue());
        assertEquals("ACTIVE", childNode.get("status"));

        Map<String, Object> grandNode = relationRow(7043L);
        assertEquals(7042L, ((Number) grandNode.get("parent_id")).longValue());
        assertEquals("/7040/7044/7041/7042/", grandNode.get("ancestor_path"));
        assertEquals(4, ((Number) grandNode.get("depth")).intValue());
        assertEquals("ACTIVE", grandNode.get("status"));
        assertEquals(0, count("""
                SELECT COUNT(*) FROM biz_dist_relation c
                  LEFT JOIN biz_dist_relation p ON p.id = c.parent_id
                 WHERE c.parent_id IS NOT NULL AND p.id IS NULL
                """), "迁移后不得留下任何孤儿节点");

        // 离职账户负数保真，严禁清零/删除
        Map<String, Object> fromAccount = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_commission_account WHERE id = 9401");
        assertMoney("-30.50", (BigDecimal) fromAccount.get("available_balance"));
        assertMoney("100.00", (BigDecimal) fromAccount.get("total_withdrawn"));
        assertMoney("12.00", dec("SELECT available_balance FROM biz_commission_account WHERE id = 9402"));

        // 原 STORE 交接日志 snapshot 追加 commission 摘要
        Map<String, Object> storeLog = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_handover_log WHERE id = ?", handoverLogId);
        assertEquals("STORE", storeLog.get("biz_type"));
        JsonNode storeSnapshot = parse(String.valueOf(storeLog.get("snapshot")));
        JsonNode commissionSummary = storeSnapshot.path("commission");
        assertTrue(commissionSummary.isObject(), "原交接日志 snapshot 必须追加 commission 摘要: " + storeLog.get("snapshot"));
        assertEquals(9111L, commissionSummary.path("fromUserId").asLong());
        assertEquals(9112L, commissionSummary.path("toUserId").asLong());
        assertEquals(7041L, commissionSummary.path("relationNodeId").asLong());
        assertEquals("DISABLED", commissionSummary.path("relationStatus").asText());
        assertTrue(commissionSummary.path("retainedNegativeBalance").asBoolean());
        assertMoney("-30.50", bd(commissionSummary.path("negativeBalance").asText()));
        assertTrue(commissionSummary.path("movedNodeIds").size() >= 3);

        // 独立 COMMISSION 域交接审计日志
        Map<String, Object> commissionLog = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_handover_log WHERE from_user_id = 9111 AND to_user_id = 9112 "
                        + "AND biz_type = 'COMMISSION' ORDER BY create_time DESC LIMIT 1");
        assertEquals(9113L, ((Number) commissionLog.get("operator_id")).longValue());
        assertTrue(((Number) commissionLog.get("transfer_count")).intValue() >= 3);
        String remark = String.valueOf(commissionLog.get("remark"));
        assertTrue(remark.contains("-30.50"), "审计摘要 remark 必须记录负数待追偿余额: " + remark);
        JsonNode commissionLogSnapshot = parse(String.valueOf(commissionLog.get("snapshot")));
        assertTrue(commissionLogSnapshot.path("retainedNegativeBalance").asBoolean());
        assertMoney("-30.50", bd(commissionLogSnapshot.path("negativeBalance").asText()));
    }

    @Test
    void handoverRejectsCycleAndCreatesRootNodeForReceiverWithoutRelation() throws Exception {
        seedCreditBase();
        createUser(9110L, "13900009110", "门店老板", null);
        createUser(9111L, "13900009111", "离职业务员", "330000", "SALESMAN");
        createUser(9112L, "13900009112", "接收业务员", "310000", "SALESMAN");
        createUser(9113L, "13900009113", "销售经理", null, "SALES_MANAGER");
        createUser(9114L, "13900009114", "下级业务员", "330000", "SALESMAN");
        createStore(9231L, "IT-交接门店2", 9110L, "APPROVED", "330000", "330100",
                9111L, LocalDateTime.now().minusDays(10), null);

        // from 树：7050 -> 7051；接收业务员 9112 位于 from 子树内（7052 为 7051 的下级）→ 防环拒绝
        seedRelation(7050L, 9111L, null, "/", 0, "ACTIVE");
        seedRelation(7051L, 9114L, 7050L, "/7050/", 1, "ACTIVE");
        seedRelation(7052L, 9112L, 7051L, "/7050/7051/", 2, "ACTIVE");
        String managerToken = loginAndGetToken("13900009113");
        HttpResponse<String> cycle = postJson("/api/v1/admin/customers/handover",
                handoverBody(9111L, 9112L, 9231L, "成环交接"), managerToken);
        assertEquals(409, cycle.statusCode(), cycle.body());
        assertEquals("DIST_409_001", parse(cycle.body()).path("code").asText());
        assertEquals(Long.valueOf(9111L), salesmanIdOf(9231L), "成环失败须整体回滚门店归属");
        assertEquals("/", relationRow(7050L).get("ancestor_path"));
        assertEquals("/7050/7051/", relationRow(7052L).get("ancestor_path"));

        // 消除成环后，接收业务员无任何关系节点：自动建根节点，from 子树挂其下，无孤儿
        jdbcTemplate.update("DELETE FROM biz_dist_relation WHERE id = 7052");
        HttpResponse<String> ok = postJson("/api/v1/admin/customers/handover",
                handoverBody(9111L, 9112L, 9231L, "正常交接"), managerToken);
        assertEquals(200, ok.statusCode(), ok.body());
        assertEquals(Long.valueOf(9112L), salesmanIdOf(9231L));

        Map<String, Object> toRoot = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_dist_relation WHERE user_id = 9112");
        long toNodeId = ((Number) toRoot.get("id")).longValue();
        assertEquals(null, toRoot.get("parent_id"));
        assertEquals("/", toRoot.get("ancestor_path"));
        assertEquals(0, ((Number) toRoot.get("depth")).intValue());
        assertEquals("ACTIVE", toRoot.get("status"));

        Map<String, Object> fromNode = relationRow(7050L);
        assertEquals(toNodeId, ((Number) fromNode.get("parent_id")).longValue());
        assertEquals("/" + toNodeId + "/", fromNode.get("ancestor_path"));
        assertEquals(1, ((Number) fromNode.get("depth")).intValue());
        assertEquals("DISABLED", fromNode.get("status"));

        Map<String, Object> childNode = relationRow(7051L);
        assertEquals(7050L, ((Number) childNode.get("parent_id")).longValue());
        assertEquals("/" + toNodeId + "/7050/", childNode.get("ancestor_path"));
        assertEquals(2, ((Number) childNode.get("depth")).intValue());
        assertEquals(0, count("""
                SELECT COUNT(*) FROM biz_dist_relation c
                  LEFT JOIN biz_dist_relation p ON p.id = c.parent_id
                 WHERE c.parent_id IS NOT NULL AND p.id IS NULL
                """));
        Map<String, Object> log = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_handover_log WHERE from_user_id = 9111 AND to_user_id = 9112 "
                        + "AND biz_type = 'COMMISSION' ORDER BY create_time DESC LIMIT 1");
        assertNotNull(log.get("snapshot"));
        assertEquals("无负数待追偿余额", parse(String.valueOf(log.get("snapshot"))).path("note").asText());
    }

    private Map<String, Object> relationRow(long id) {
        return jdbcTemplate.queryForMap("SELECT * FROM biz_dist_relation WHERE id = ?", id);
    }

    @Test
    void partialStoreTransferDoesNotModifyOrgTreeOrDisableActiveSalesman() throws Exception {
        seedCreditBase();
        createUser(9110L, "13900009110", "门店老板", null);
        createUser(9111L, "13900009111", "在职业务员", "330000", "SALESMAN");
        createUser(9112L, "13900009112", "接收业务员", "310000", "SALESMAN");
        createUser(9113L, "13900009113", "销售经理", null, "SALES_MANAGER");
        createUser(9114L, "13900009114", "下级业务员", "330000", "SALESMAN");
        createStore(9230L, "IT-划转门店1", 9110L, "APPROVED", "330000", "330100",
                9111L, LocalDateTime.now().minusDays(20), null);
        createStore(9231L, "IT-划转门店2", 9110L, "APPROVED", "330000", "330100",
                9111L, LocalDateTime.now().minusDays(20), null);
        createStore(9232L, "IT-划转门店3", 9110L, "APPROVED", "330000", "330100",
                9111L, LocalDateTime.now().minusDays(20), null);

        seedRelation(7060L, 9121L, null, "/", 0, "ACTIVE");
        seedRelation(7061L, 9111L, 7060L, "/7060/", 1, "ACTIVE");
        seedRelation(7062L, 9114L, 7061L, "/7060/7061/", 2, "ACTIVE");
        seedRelation(7063L, 9112L, 7060L, "/7060/", 1, "ACTIVE");
        seedCommissionAccountWithId(9403L, 9111L, "-18.00", "0.00", "0.00");

        String managerToken = loginAndGetToken("13900009113");
        // 传入非空 storeIds 且未显式声明 RESIGNATION → 归为 PARTIAL_STORE_TRANSFER
        HttpResponse<String> partial = postJson("/api/v1/admin/customers/handover",
                "{\"fromSalesmanId\":9111,\"toSalesmanId\":9112,\"storeIds\":[9230],\"remark\":\"仅划转一店\"}",
                managerToken);
        assertEquals(200, partial.statusCode(), partial.body());
        assertEquals(1, parse(partial.body()).path("data").path("transferCount").asInt());
        assertEquals(Long.valueOf(9112L), salesmanIdOf(9230L));
        assertEquals(Long.valueOf(9111L), salesmanIdOf(9231L));
        long handoverLogId = parse(partial.body()).path("data").path("handoverLogId").asLong();
        JsonNode snapshot = parse(String.valueOf(jdbcTemplate.queryForObject(
                "SELECT snapshot FROM biz_handover_log WHERE id = ?", String.class, handoverLogId)));
        assertEquals("PARTIAL_STORE_TRANSFER", snapshot.path("handoverMode").asText());

        // 组织树与在职人员节点分毫未动，不产生 COMMISSION 域交接日志
        Map<String, Object> fromNode = relationRow(7061L);
        assertEquals(7060L, ((Number) fromNode.get("parent_id")).longValue());
        assertEquals("/7060/", fromNode.get("ancestor_path"));
        assertEquals(1, ((Number) fromNode.get("depth")).intValue());
        assertEquals("ACTIVE", fromNode.get("status"));
        Map<String, Object> childNode = relationRow(7062L);
        assertEquals(7061L, ((Number) childNode.get("parent_id")).longValue());
        assertEquals("/7060/7061/", childNode.get("ancestor_path"));
        assertEquals(2, ((Number) childNode.get("depth")).intValue());
        assertEquals("ACTIVE", childNode.get("status"));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_handover_log WHERE from_user_id = 9111 "
                + "AND to_user_id = 9112 AND biz_type = 'COMMISSION'"));
        assertEquals(0, bd("-18.00").compareTo(dec(
                "SELECT available_balance FROM biz_commission_account WHERE id = 9403")));

        // 显式声明 RESIGNATION 但仍有未划转门店 → 422 拒绝，不迁移任何门店
        HttpResponse<String> invalidResignation = postJson("/api/v1/admin/customers/handover",
                "{\"fromSalesmanId\":9111,\"toSalesmanId\":9112,\"storeIds\":[9231],"
                        + "\"mode\":\"RESIGNATION\"}", managerToken);
        assertEquals(422, invalidResignation.statusCode(), invalidResignation.body());
        assertEquals("STORE_422_001", parse(invalidResignation.body()).path("code").asText());
        assertEquals(Long.valueOf(9111L), salesmanIdOf(9231L));
        assertEquals(Long.valueOf(9111L), salesmanIdOf(9232L));
    }
}
