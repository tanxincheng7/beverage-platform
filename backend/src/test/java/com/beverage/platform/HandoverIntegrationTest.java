package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 6：离职一键交接（门店域）——管理员豁免跨区迁移 + biz_handover_log 审计 + 非管理员 403 + 非法请求回滚。
 */
class HandoverIntegrationTest extends CustomerIntegrationTestSupport {

    @Test
    void handoverMigratesStoresWritesAuditLog_andNonAdminIsDenied() throws Exception {
        long boss = 9120;
        long from = 9121;
        long to = 9122;
        long adminOnly = 9123;
        long manager = 9124;
        createUser(boss, "13900009120", "交接老板", null);
        createUser(from, "13900009121", "离职业务员", "330000", "SALESMAN");
        // 接收业务员在 310000 区域：交接必须豁免跨区校验
        createUser(to, "13900009122", "接收业务员", "310000", "SALESMAN");
        createUser(adminOnly, "13900009123", "后台管理员", null, "ADMIN");
        createUser(manager, "13900009124", "销售经理", null, "SALES_MANAGER");
        createStore(9230, "IT-交接门店1", boss, "APPROVED", "330000", "330100",
                from, LocalDateTime.now().minusDays(20), null);
        createStore(9231, "IT-交接门店2", boss, "APPROVED", "330000", "330100",
                from, LocalDateTime.now().minusDays(20), null);

        // 非管理员（离职业务员本人）调用 → 403
        String fromToken = loginAndGetToken("13900009121");
        HttpResponse<String> deniedBySalesman = postJson("/api/v1/admin/customers/handover",
                "{\"fromSalesmanId\":9121,\"toSalesmanId\":9122}", fromToken);
        assertEquals(403, deniedBySalesman.statusCode(), deniedBySalesman.body());

        // ADMIN 角色不在允许列表（仅 SUPER_ADMIN / SALES_MANAGER）→ 403
        String adminToken = loginAndGetToken("13900009123");
        HttpResponse<String> deniedByAdmin = postJson("/api/v1/admin/customers/handover",
                "{\"fromSalesmanId\":9121,\"toSalesmanId\":9122}", adminToken);
        assertEquals(403, deniedByAdmin.statusCode(), deniedByAdmin.body());

        // SALES_MANAGER 全量交接（storeIds 不传）→ 迁移全部 2 家，豁免跨区
        String managerToken = loginAndGetToken("13900009124");
        HttpResponse<String> resp = postJson("/api/v1/admin/customers/handover",
                "{\"fromSalesmanId\":9121,\"toSalesmanId\":9122,\"remark\":\"离职交接\"}", managerToken);
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode data = parse(resp.body()).path("data");
        assertEquals(2, data.path("transferCount").asInt());
        long handoverLogId = data.path("handoverLogId").asLong();

        assertEquals(Long.valueOf(to), salesmanIdOf(9230));
        assertEquals(Long.valueOf(to), salesmanIdOf(9231));

        // biz_handover_log 审计记录
        Map<String, Object> logRow = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_handover_log WHERE id = ?", handoverLogId);
        assertEquals("STORE", logRow.get("biz_type"));
        assertEquals(from, ((Number) logRow.get("from_user_id")).longValue());
        assertEquals(to, ((Number) logRow.get("to_user_id")).longValue());
        assertEquals(manager, ((Number) logRow.get("operator_id")).longValue());
        assertEquals(2, ((Number) logRow.get("transfer_count")).intValue());
        String snapshot = String.valueOf(logRow.get("snapshot"));
        String bizIds = String.valueOf(logRow.get("biz_ids"));
        JsonNode snapshotNode = parse(snapshot);
        assertTrue(snapshotNode.path("regionBypass").asBoolean(), "快照必须记录 regionBypass=true: " + snapshot);
        assertEquals(2, snapshotNode.path("stores").size(), "快照应包含 2 家迁移门店: " + snapshot);
        assertTrue(bizIds.contains("9230") && bizIds.contains("9231"), "biz_ids 应包含两家门店: " + bizIds);

        // 指定 storeIds 的局部交接：为离职业务员新增一家门店后，仅交接该店
        createStore(9233, "IT-交接门店3", boss, "APPROVED", "330000", "330100",
                from, LocalDateTime.now().minusDays(1), null);
        HttpResponse<String> partial = postJson("/api/v1/admin/customers/handover",
                "{\"fromSalesmanId\":9121,\"toSalesmanId\":9122,\"storeIds\":[9233]}", managerToken);
        assertEquals(200, partial.statusCode(), partial.body());
        assertEquals(1, parse(partial.body()).path("data").path("transferCount").asInt());
        assertEquals(Long.valueOf(to), salesmanIdOf(9233));

        // storeIds 包含非 from 名下门店 → 422 STORE_422_001（整体回滚，不改归属）
        createStore(9232, "IT-他店", boss, "APPROVED", "310000", "310100",
                to, LocalDateTime.now(), null);
        HttpResponse<String> invalid = postJson("/api/v1/admin/customers/handover",
                "{\"fromSalesmanId\":9121,\"toSalesmanId\":9122,\"storeIds\":[9232]}", managerToken);
        assertEquals(422, invalid.statusCode(), invalid.body());
        assertEquals("STORE_422_001", parse(invalid.body()).path("code").asText());
        assertEquals(Long.valueOf(to), salesmanIdOf(9232));

        // from == to → 422
        HttpResponse<String> sameUser = postJson("/api/v1/admin/customers/handover",
                "{\"fromSalesmanId\":9122,\"toSalesmanId\":9122}", managerToken);
        assertEquals(422, sameUser.statusCode(), sameUser.body());
        assertEquals("STORE_422_001", parse(sameUser.body()).path("code").asText());
    }
}
