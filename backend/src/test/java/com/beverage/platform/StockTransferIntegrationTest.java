package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 5、7（部分）：调拨单全状态流转、并发重复确认仅成功一次、非法跳状态/在途取消拦截、权限 403。
 */
class StockTransferIntegrationTest extends WarehouseIntegrationTestSupport {

    @Test
    void transferLifecycleConcurrencyAndPermissions() throws Exception {
        seedWarehouse(7030, "调出仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        seedWarehouse(7031, "调入仓", "REGION", "330000", "330200", 0, "ENABLED");
        seedSku(8030, "调拨饮料");
        seedStock(7030, 8030, 20, 0, 20, 0);
        createUser(9670, "13900009670", "仓库操作员", null, "WAREHOUSE");
        createUser(9672, "13900009672", "普通用户", null);
        String whToken = loginAndGetToken("13900009670");
        String plainToken = loginAndGetToken("13900009672");

        // 权限：普通用户不可调用库存调整与调拨
        HttpResponse<String> plainAdjust = postJson("/api/v1/admin/warehouses/stocks/adjust",
                "{\"warehouseId\":7030,\"skuId\":8030,\"deltaQty\":-1,\"bizNo\":\"ADJ-X\"}", plainToken);
        assertEquals(403, plainAdjust.statusCode(), plainAdjust.body());
        HttpResponse<String> plainTransfer = postJson("/api/v1/admin/warehouses/transfers",
                "{\"fromWarehouseId\":7030,\"toWarehouseId\":7031,\"items\":[{\"skuId\":8030,\"qty\":1}]}", plainToken);
        assertEquals(403, plainTransfer.statusCode(), plainTransfer.body());

        // 源=目标仓 → 422 WAREHOUSE_422_002
        HttpResponse<String> sameWh = postJson("/api/v1/admin/warehouses/transfers",
                "{\"fromWarehouseId\":7030,\"toWarehouseId\":7030,\"items\":[{\"skuId\":8030,\"qty\":1}]}", whToken);
        assertEquals(422, sameWh.statusCode(), sameWh.body());
        assertEquals("WAREHOUSE_422_002", parse(sameWh.body()).path("code").asText());

        // items 为空由 Bean Validation 拦截 → 400 COMMON_400_001
        HttpResponse<String> emptyItems = postJson("/api/v1/admin/warehouses/transfers",
                "{\"fromWarehouseId\":7030,\"toWarehouseId\":7031,\"items\":[]}", whToken);
        assertEquals(400, emptyItems.statusCode(), emptyItems.body());
        assertEquals("COMMON_400_001", parse(emptyItems.body()).path("code").asText());

        // 创建 WAIT_SHIP 调拨单
        HttpResponse<String> createdResp = postJson("/api/v1/admin/warehouses/transfers",
                "{\"fromWarehouseId\":7030,\"toWarehouseId\":7031,\"items\":[{\"skuId\":8030,\"qty\":8}],\"remark\":\"补货\"}",
                whToken);
        assertEquals(200, createdResp.statusCode(), createdResp.body());
        JsonNode created = parse(createdResp.body()).path("data");
        long transferId = created.path("id").asLong();
        String transferNo = created.path("transferNo").asText();
        assertEquals("WAIT_SHIP", created.path("status").asText());
        assertEquals(8, created.path("totalQty").asInt());
        assertTrue(transferNo.startsWith("TR"));

        // 未调出不能直接入库 → 409 WAREHOUSE_409_005
        HttpResponse<String> earlyReceive = postEmpty("/api/v1/admin/warehouses/transfers/" + transferId + "/receive", whToken);
        assertEquals(409, earlyReceive.statusCode(), earlyReceive.body());
        assertEquals("WAREHOUSE_409_005", parse(earlyReceive.body()).path("code").asText());

        // WAIT_SHIP → CANCELLED（不动库存）；已取消不能再调出/入库
        long create2 = parse(postJson("/api/v1/admin/warehouses/transfers",
                "{\"fromWarehouseId\":7030,\"toWarehouseId\":7031,\"items\":[{\"skuId\":8030,\"qty\":3}]}", whToken).body())
                .path("data").path("id").asLong();
        HttpResponse<String> cancelled = postEmpty("/api/v1/admin/warehouses/transfers/" + create2 + "/cancel", whToken);
        assertEquals(200, cancelled.statusCode(), cancelled.body());
        assertEquals("CANCELLED", parse(cancelled.body()).path("data").path("status").asText());
        assertEquals(20, intField(stockRow(7030, 8030), "physical_qty"));
        assertEquals(409, postEmpty("/api/v1/admin/warehouses/transfers/" + create2 + "/ship", whToken).statusCode());
        assertEquals(409, postEmpty("/api/v1/admin/warehouses/transfers/" + create2 + "/receive", whToken).statusCode());

        // 并发重复点击调出：仅一个成功（200），另一个 409 WAREHOUSE_409_005；源仓仅扣一次
        List<Integer> shipResults = concurrentPost("/api/v1/admin/warehouses/transfers/" + transferId + "/ship", whToken);
        assertEquals(1, shipResults.stream().filter(code -> code == 200).count(), "并发调出仅成功一次: " + shipResults);
        assertEquals(1, shipResults.stream().filter(code -> code == 409).count(), "并发重复调出返回 409: " + shipResults);
        assertEquals(12, intField(stockRow(7030, 8030), "physical_qty"));
        assertEquals(12, intField(stockRow(7030, 8030), "available_qty"));
        assertEquals(1, countLog("TRANSFER_OUT", transferNo));

        // IN_TRANSIT 禁止取消 → 409 WAREHOUSE_409_005
        HttpResponse<String> cancelInTransit = postEmpty("/api/v1/admin/warehouses/transfers/" + transferId + "/cancel", whToken);
        assertEquals(409, cancelInTransit.statusCode(), cancelInTransit.body());
        assertEquals("WAREHOUSE_409_005", parse(cancelInTransit.body()).path("code").asText());

        // 并发重复点收入库：仅一个成功；目标仓仅加一次
        List<Integer> receiveResults = concurrentPost("/api/v1/admin/warehouses/transfers/" + transferId + "/receive", whToken);
        assertEquals(1, receiveResults.stream().filter(code -> code == 200).count(), "并发入库仅成功一次: " + receiveResults);
        assertEquals(1, receiveResults.stream().filter(code -> code == 409).count());
        Map<String, Object> dstStock = stockRow(7031, 8030);
        assertEquals(8, intField(dstStock, "physical_qty"));
        assertEquals(0, intField(dstStock, "locked_qty"));
        assertEquals(8, intField(dstStock, "available_qty"));
        assertEquals(1, countLog("TRANSFER_IN", transferNo));

        HttpResponse<String> detail = get("/api/v1/admin/warehouses/transfers/" + transferId, whToken);
        assertEquals(200, detail.statusCode(), detail.body());
        JsonNode detailData = parse(detail.body()).path("data");
        assertEquals("COMPLETED", detailData.path("status").asText());
        assertNotNull(detailData.path("shippedTime").asText());
        assertTrue(!detailData.path("receivedTime").isNull());

        // 分页查询与不存在 404
        HttpResponse<String> page = get("/api/v1/admin/warehouses/transfers?status=COMPLETED&page=1&size=10", whToken);
        assertEquals(200, page.statusCode(), page.body());
        assertTrue(page.body().contains(transferNo));
        HttpResponse<String> missing = get("/api/v1/admin/warehouses/transfers/999999", whToken);
        assertEquals(404, missing.statusCode(), missing.body());
        assertEquals("WAREHOUSE_404_003", parse(missing.body()).path("code").asText());
    }

    private List<Integer> concurrentPost(String path, String token) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(10, TimeUnit.SECONDS);
                    return postEmpty(path, token).statusCode();
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            List<Integer> codes = new ArrayList<>();
            for (Future<Integer> future : futures) {
                codes.add(future.get(30, TimeUnit.SECONDS));
            }
            return codes;
        } finally {
            pool.shutdownNow();
        }
    }

    private int countLog(String logType, String bizNo) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_stock_log WHERE log_type = ? AND biz_no = ?",
                Integer.class, logType, bizNo);
        return count == null ? 0 : count;
    }
}
