package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 7（补充）：库存入库/盘点 HTTP 接口幂等、分页查询与低库存预警、流水过滤、普通用户 403。
 */
class WarehouseInventoryApiIntegrationTest extends WarehouseIntegrationTestSupport {

    @Test
    void inventoryApisPaginationLowStockAndPermissions() throws Exception {
        seedWarehouse(7040, "查询测试仓", "REGION", "330000", "330100", 0, "ENABLED");
        seedSku(8040, "查询测试饮料");
        createUser(9670, "13900009670", "仓库操作员", null, "WAREHOUSE");
        createUser(9672, "13900009672", "普通用户", null);
        String whToken = loginAndGetToken("13900009670");
        String plainToken = loginAndGetToken("13900009672");

        // 普通用户：库存操作与查询均 403
        assertEquals(403, postJson("/api/v1/admin/warehouses/stocks/purchase-in",
                "{\"warehouseId\":7040,\"skuId\":8040,\"qty\":1,\"bizNo\":\"X\"}", plainToken).statusCode());
        assertEquals(403, get("/api/v1/admin/warehouses/stocks", plainToken).statusCode());
        assertEquals(403, get("/api/v1/admin/warehouses/stock-logs", plainToken).statusCode());

        // HTTP 入库（幂等：同 bizNo 两次只加一次）
        HttpResponse<String> in1 = postJson("/api/v1/admin/warehouses/stocks/purchase-in",
                "{\"warehouseId\":7040,\"skuId\":8040,\"qty\":10,\"bizNo\":\"API-IN-1\",\"remark\":\"期初\"}", whToken);
        assertEquals(200, in1.statusCode(), in1.body());
        JsonNode snap1 = parse(in1.body()).path("data");
        assertEquals(10, snap1.path("physicalQty").asInt());
        assertEquals(10, snap1.path("availableQty").asInt());
        HttpResponse<String> in2 = postJson("/api/v1/admin/warehouses/stocks/purchase-in",
                "{\"warehouseId\":7040,\"skuId\":8040,\"qty\":10,\"bizNo\":\"API-IN-1\",\"remark\":\"期初\"}", whToken);
        assertEquals(200, in2.statusCode(), in2.body());
        assertEquals(10, parse(in2.body()).path("data").path("physicalQty").asInt());

        // 盘点调整 -2 → 8；非法调整 -100 → 409 WAREHOUSE_409_009
        HttpResponse<String> adj = postJson("/api/v1/admin/warehouses/stocks/adjust",
                "{\"warehouseId\":7040,\"skuId\":8040,\"deltaQty\":-2,\"bizNo\":\"API-ADJ-1\",\"remark\":\"盘亏\"}", whToken);
        assertEquals(200, adj.statusCode(), adj.body());
        assertEquals(8, parse(adj.body()).path("data").path("physicalQty").asInt());
        HttpResponse<String> adjBad = postJson("/api/v1/admin/warehouses/stocks/adjust",
                "{\"warehouseId\":7040,\"skuId\":8040,\"deltaQty\":-100,\"bizNo\":\"API-ADJ-2\"}", whToken);
        assertEquals(409, adjBad.statusCode(), adjBad.body());
        assertEquals("WAREHOUSE_409_009", parse(adjBad.body()).path("code").asText());

        // 分页库存查询 + 低库存预警过滤
        HttpResponse<String> lowStock = get("/api/v1/admin/warehouses/stocks?warehouseId=7040&lowStockThreshold=8",
                whToken);
        assertEquals(200, lowStock.statusCode(), lowStock.body());
        JsonNode page = parse(lowStock.body()).path("data");
        assertEquals(1, page.path("total").asInt());
        JsonNode record = page.path("records").get(0);
        assertEquals("查询测试仓", record.path("warehouseName").asText());
        assertEquals(8, record.path("availableQty").asInt());
        assertEquals(0, parse(get("/api/v1/admin/warehouses/stocks?warehouseId=7040&lowStockThreshold=7", whToken).body())
                .path("data").path("total").asInt());
        // 非法分页 → 422
        assertEquals(422, get("/api/v1/admin/warehouses/stocks?page=0", whToken).statusCode());

        // 库存流水过滤
        HttpResponse<String> logs = get("/api/v1/admin/warehouses/stock-logs?warehouseId=7040&logType=PURCHASE_IN&bizNo=API-IN-1",
                whToken);
        assertEquals(200, logs.statusCode(), logs.body());
        JsonNode logPage = parse(logs.body()).path("data");
        assertEquals(1, logPage.path("total").asInt());
        JsonNode log = logPage.path("records").get(0);
        assertEquals("PURCHASE_IN", log.path("logType").asText());
        assertEquals(10, log.path("changeQty").asInt());
        assertEquals(0, log.path("beforeQty").asInt());
        assertEquals(10, log.path("afterQty").asInt());
        assertTrue(log.path("idempotentKey").asText().startsWith("stock:PURCHASE_IN:API-IN-1:7040:8040"));
    }
}
