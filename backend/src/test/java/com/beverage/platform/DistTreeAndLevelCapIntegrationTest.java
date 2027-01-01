package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.beverage.platform.dist.support.DistTreeExecutor;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 1：物化路径树 4 层不限深度、子树迁移前缀/深度精确重写、迁为根、防成环 409 DIST_409_001；
 * 硬上限 MAX_COMMISSION_LEVEL=2（配置 >2 拒绝 422 DIST_422_001；D 下单出库仅 C(1级)/B(2级) 得佣金，A(3级) 分文不得）。
 */
class DistTreeAndLevelCapIntegrationTest extends DistIntegrationTestSupport {

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private DistTreeExecutor treeExecutor;

    @Test
    void treeLockIsHeldUntilOuterTransactionCommits() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch lockHeld = new CountDownLatch(1);
        CountDownLatch allowOuterFinish = new CountDownLatch(1);
        CountDownLatch secondAcquired = new CountDownLatch(1);
        try {
            Future<?> outer = pool.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                treeExecutor.withTreeLock(() -> {
                    lockHeld.countDown();
                    return null;
                });
                try {
                    allowOuterFinish.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertTrue(lockHeld.await(5, TimeUnit.SECONDS));
            Future<?> second = pool.submit(() -> treeExecutor.withTreeLock(() -> {
                secondAcquired.countDown();
                return null;
            }));
            assertTrue(!secondAcquired.await(500, TimeUnit.MILLISECONDS),
                    "外层事务尚未提交/回滚前，组织树锁必须保持持有");
            allowOuterFinish.countDown();
            assertTrue(secondAcquired.await(10, TimeUnit.SECONDS), "外层事务完成后应释放锁供后继线程获取");
            outer.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        } finally {
            allowOuterFinish.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void fourLevelTreeMoveSubtreeToNewParentAndRootAndRejectCycle() throws Exception {
        seedCreditBase();
        createAdminUser();
        String adminToken = adminToken();

        long nodeA = createRelation(adminToken, 9111L, null);
        assertEquals("/", relationField(nodeA, "ancestor_path"));
        assertEquals(0, intValue(relationRow(nodeA).get("depth")));
        long nodeB = createRelation(adminToken, 9112L, nodeA);
        long nodeC = createRelation(adminToken, 9113L, nodeB);
        long nodeD = createRelation(adminToken, 9114L, nodeC);
        Map<String, Object> rowD = relationRow(nodeD);
        assertEquals("/" + nodeA + "/" + nodeB + "/" + nodeC + "/", rowD.get("ancestor_path"));
        assertEquals(3, ((Number) rowD.get("depth")).intValue(), "组织树不限深度，D 为第 4 层 depth=3");
        long nodeNp = createRelation(adminToken, 9115L, null);

        // 将 B 子树迁至新节点 NP 下：B/C/D 路径与深度全部精确重写
        HttpResponse<String> moved = postJson("/api/v1/admin/dist/relations/" + nodeB + "/reparent",
                "{\"newParentId\":" + nodeNp + "}", adminToken);
        assertEquals(200, moved.statusCode(), moved.body());
        assertEquals(nodeNp, ((Number) relationRow(nodeB).get("parent_id")).longValue());
        assertEquals("/" + nodeNp + "/", relationRow(nodeB).get("ancestor_path"));
        assertEquals(1, ((Number) relationRow(nodeB).get("depth")).intValue());
        assertEquals(nodeB, ((Number) relationRow(nodeC).get("parent_id")).longValue());
        assertEquals("/" + nodeNp + "/" + nodeB + "/", relationRow(nodeC).get("ancestor_path"));
        assertEquals(2, ((Number) relationRow(nodeC).get("depth")).intValue());
        assertEquals(nodeC, ((Number) relationRow(nodeD).get("parent_id")).longValue());
        assertEquals("/" + nodeNp + "/" + nodeB + "/" + nodeC + "/", relationRow(nodeD).get("ancestor_path"));
        assertEquals(3, ((Number) relationRow(nodeD).get("depth")).intValue());

        // 迁为根节点：B parent=null path='/' depth=0；C/D 深度各降 1
        HttpResponse<String> toRoot = postJson("/api/v1/admin/dist/relations/" + nodeB + "/reparent",
                "{\"newParentId\":null}", adminToken);
        assertEquals(200, toRoot.statusCode(), toRoot.body());
        assertEquals(null, relationRow(nodeB).get("parent_id"));
        assertEquals("/", relationRow(nodeB).get("ancestor_path"));
        assertEquals(0, ((Number) relationRow(nodeB).get("depth")).intValue());
        assertEquals("/" + nodeB + "/", relationRow(nodeC).get("ancestor_path"));
        assertEquals(1, ((Number) relationRow(nodeC).get("depth")).intValue());
        assertEquals("/" + nodeB + "/" + nodeC + "/", relationRow(nodeD).get("ancestor_path"));
        assertEquals(2, ((Number) relationRow(nodeD).get("depth")).intValue());

        // 防成环：将 B 挂到其后代 D 下 / 自身下 → 409 DIST_409_001，路径不变
        HttpResponse<String> cycle = postJson("/api/v1/admin/dist/relations/" + nodeB + "/reparent",
                "{\"newParentId\":" + nodeD + "}", adminToken);
        assertEquals(409, cycle.statusCode(), cycle.body());
        assertEquals("DIST_409_001", parse(cycle.body()).path("code").asText());
        HttpResponse<String> self = postJson("/api/v1/admin/dist/relations/" + nodeB + "/reparent",
                "{\"newParentId\":" + nodeB + "}", adminToken);
        assertEquals(409, self.statusCode(), self.body());
        assertEquals("DIST_409_001", parse(self.body()).path("code").asText());
        assertEquals("/", relationRow(nodeB).get("ancestor_path"));
        assertEquals("/" + nodeB + "/" + nodeC + "/", relationRow(nodeD).get("ancestor_path"));
    }

    @Test
    void shippedOrderPaysOnlyLevel1AndLevel2NeverLevel3() throws Exception {
        seedCreditBase();
        createAdminUser();
        String adminToken = adminToken();
        createUser(9121, "13900009121", "A", null);
        createUser(9122, "13900009122", "B", null);
        createUser(9123, "13900009123", "C", null);
        createUser(9124, "13900009124", "D", null);
        createOwnedStore(9220, 9124, "APPROVED", "330000", "330100", "STANDARD", 1);
        long nodeA = createRelation(adminToken, 9121L, null);
        long nodeB = createRelation(adminToken, 9122L, nodeA);
        long nodeC = createRelation(adminToken, 9123L, nodeB);
        createRelation(adminToken, 9124L, nodeC);
        createGlobalRule(adminToken, "一级固定按单", 1, "FIXED_PER_ORDER", "5.00", null, null);
        createGlobalRule(adminToken, "二级固定按单", 2, "FIXED_PER_ORDER", "3.00", null, null);

        String ownerDToken = loginAndGetToken("13900009124");
        String whToken = loginAndGetToken("13900009680");
        long orderId = createPaidAndShipOrder(ownerDToken, whToken, 2);
        assertEquals("SHIPPED", orderStatus(orderId));

        assertEquals(2, count("SELECT COUNT(*) FROM biz_dist_commission_ledger WHERE order_id = ?", orderId),
                "仅 1 级与 2 级得佣金，3 级 A 分文不得");
        Map<String, Object> lvl1 = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_dist_commission_ledger WHERE order_id = ? AND level = 1", orderId);
        assertEquals(9123L, ((Number) lvl1.get("user_id")).longValue(), "D 的直接上级 C 为 1 级");
        assertEquals(0, bd("5.00").compareTo((java.math.BigDecimal) lvl1.get("commission_amount")));
        assertEquals("WAIT_AFTER_SALE", lvl1.get("status"));
        assertEquals("FIXED_PER_ORDER", lvl1.get("rule_type"));
        Map<String, Object> lvl2 = jdbcTemplate.queryForMap(
                "SELECT * FROM biz_dist_commission_ledger WHERE order_id = ? AND level = 2", orderId);
        assertEquals(9122L, ((Number) lvl2.get("user_id")).longValue(), "D 的祖父 B 为 2 级");
        assertEquals(0, bd("3.00").compareTo((java.math.BigDecimal) lvl2.get("commission_amount")));
        assertEquals(0, count("SELECT COUNT(*) FROM biz_dist_commission_ledger WHERE order_id = ? AND user_id = 9121",
                orderId));
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT after_sale_expire_at FROM biz_order WHERE id = ?", java.time.LocalDateTime.class, orderId));
        assertNotNull(lvl1.get("after_sale_expire_at"));
    }

    @Test
    void maxCommissionLevelOverTwoIsRejectedOnUpdateAndRead() throws Exception {
        seedCreditBase();
        createAdminUser();
        String adminToken = adminToken();
        HttpResponse<String> update = putJson("/api/v1/admin/dist/config",
                "{\"maxCommissionLevel\":3}", adminToken);
        assertEquals(422, update.statusCode(), update.body());
        assertEquals("DIST_422_001", parse(update.body()).path("code").asText());
        HttpResponse<String> zeroLevel = putJson("/api/v1/admin/dist/config",
                "{\"maxCommissionLevel\":0}", adminToken);
        assertEquals(422, zeroLevel.statusCode(), zeroLevel.body());
        assertEquals("DIST_422_001", parse(zeroLevel.body()).path("code").asText());

        jdbcTemplate.update("UPDATE sys_config SET config_value = '3' WHERE config_key = 'MAX_COMMISSION_LEVEL'");
        try {
            HttpResponse<String> read = get("/api/v1/admin/dist/config", adminToken);
            assertEquals(422, read.statusCode(), read.body());
            assertEquals("DIST_422_001", parse(read.body()).path("code").asText());
        } finally {
            jdbcTemplate.update("UPDATE sys_config SET config_value = '2' WHERE config_key = 'MAX_COMMISSION_LEVEL'");
        }
        HttpResponse<String> ok = putJson("/api/v1/admin/dist/config",
                "{\"maxCommissionLevel\":2,\"commissionClawbackPolicy\":\"PROPORTIONAL\"}", adminToken);
        assertEquals(200, ok.statusCode(), ok.body());
        JsonNode data = parse(ok.body()).path("data");
        assertEquals(2, data.path("maxCommissionLevel").asInt());
        assertEquals("PROPORTIONAL", data.path("commissionClawbackPolicy").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM biz_dist_commission_rule WHERE level >= 3"));
    }

    @Test
    void ancestorPathLongerThan2048IsRejectedWith422InsteadOfSql500() throws Exception {
        seedCreditBase();
        createAdminUser();
        String adminToken = adminToken();
        String longPath = "/" + "x".repeat(2045) + "/";
        assertEquals(2047, longPath.length());
        seedRelation(7090L, 9190L, null, longPath, 1, "ACTIVE");
        HttpResponse<String> create = postJson("/api/v1/admin/dist/relations",
                "{\"userId\":9191,\"parentId\":7090}", adminToken);
        assertEquals(422, create.statusCode(), create.body());
        assertEquals("DIST_422_003", parse(create.body()).path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM biz_dist_relation WHERE user_id = 9191"));

        seedRelation(7091L, 9192L, null, "/", 0, "ACTIVE");
        HttpResponse<String> reparent = postJson("/api/v1/admin/dist/relations/7091/reparent",
                "{\"newParentId\":7090}", adminToken);
        assertEquals(422, reparent.statusCode(), reparent.body());
        assertEquals("DIST_422_003", parse(reparent.body()).path("code").asText());
        assertEquals("/", relationRow(7091L).get("ancestor_path"));
        assertEquals(null, relationRow(7091L).get("parent_id"));
    }

    private long createRelation(String adminToken, long userId, Long parentId) throws Exception {
        String body = "{\"userId\":" + userId + (parentId == null ? "" : ",\"parentId\":" + parentId) + "}";
        HttpResponse<String> resp = postJson("/api/v1/admin/dist/relations", body, adminToken);
        assertEquals(200, resp.statusCode(), resp.body());
        return parse(resp.body()).path("data").path("id").asLong();
    }

    private Map<String, Object> relationRow(long id) {
        return jdbcTemplate.queryForMap("SELECT * FROM biz_dist_relation WHERE id = ?", id);
    }

    private String relationField(long id, String column) {
        return String.valueOf(relationRow(id).get(column));
    }

    private int intValue(Object value) {
        return ((Number) value).intValue();
    }
}
