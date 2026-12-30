package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.warehouse.facade.WarehouseFacade;
import com.beverage.platform.warehouse.facade.WarehouseInfo;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 1、7（部分）：覆盖匹配优先级（市级精确 > 省级通配 > 兜底总厂仓）、仓库/覆盖 CRUD 与角色权限。
 */
class WarehouseCoverageAndCrudIntegrationTest extends WarehouseIntegrationTestSupport {

    @Autowired
    private WarehouseFacade warehouseFacade;

    @Test
    void matchWarehousePriorityCityExactThenProvinceWildcardThenDefaultFactory() {
        seedWarehouse(7001, "总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        seedWarehouse(7002, "浙江省级仓", "REGION", "330000", "330100", 0, "ENABLED");
        seedWarehouse(7003, "杭州城市仓", "REGION", "330000", "330100", 0, "ENABLED");
        // 省级通配优先级更高，但市级精确仍优先
        seedCoverage(7101, 7002, "330000", "", 100);
        seedCoverage(7102, 7003, "330000", "330100", 0);

        WarehouseInfo hz = warehouseFacade.matchWarehouse("330000", "330100");
        assertEquals(7003L, hz.warehouseId());
        assertEquals("REGION", hz.type());

        WarehouseInfo nb = warehouseFacade.matchWarehouse("330000", "330200");
        assertEquals(7002L, nb.warehouseId());

        WarehouseInfo nj = warehouseFacade.matchWarehouse("320000", "320100");
        assertEquals(7001L, nj.warehouseId());
        assertEquals("FACTORY", nj.type());
    }

    @Test
    void adminWarehouseAndCoverageCrudAndRolePermissions() throws Exception {
        seedWarehouse(7001, "总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        seedSku(8001, "测试饮料");
        createUser(9671, "13900009671", "仓储管理员", null, "ADMIN");
        createUser(9670, "13900009670", "仓库操作员", null, "WAREHOUSE");
        createUser(9672, "13900009672", "普通用户", null);
        String adminToken = loginAndGetToken("13900009671");
        String warehouseToken = loginAndGetToken("13900009670");
        String plainToken = loginAndGetToken("13900009672");

        // 角色权限：WAREHOUSE 可读不可写档案；普通用户全部 403
        HttpResponse<String> whCreateForbidden = postJson("/api/v1/admin/warehouses",
                "{\"warehouseNo\":\"WH-X\",\"name\":\"非法仓\"}", warehouseToken);
        assertEquals(403, whCreateForbidden.statusCode(), whCreateForbidden.body());
        assertEquals("AUTH_403_001", parse(whCreateForbidden.body()).path("code").asText());
        assertEquals(200, get("/api/v1/admin/warehouses", warehouseToken).statusCode());
        assertEquals(403, get("/api/v1/admin/warehouses", plainToken).statusCode());

        // 仓库 CRUD
        HttpResponse<String> created = postJson("/api/v1/admin/warehouses",
                "{\"warehouseNo\":\"WH-HZ\",\"name\":\"杭州区域仓\",\"type\":\"REGION\",\"provinceCode\":\"330000\","
                        + "\"cityCode\":\"330100\",\"address\":\"测试地址\",\"isDefault\":false,\"sort\":9}", adminToken);
        assertEquals(200, created.statusCode(), created.body());
        long whId = parse(created.body()).path("data").path("id").asLong();
        assertEquals("ENABLED", parse(created.body()).path("data").path("status").asText());
        assertTrue(get("/api/v1/admin/warehouses", adminToken).body().contains("杭州区域仓"));

        // 编号重复 → 409 WAREHOUSE_409_007
        HttpResponse<String> dup = postJson("/api/v1/admin/warehouses",
                "{\"warehouseNo\":\"WH-HZ\",\"name\":\"重复仓\"}", adminToken);
        assertEquals(409, dup.statusCode(), dup.body());
        assertEquals("WAREHOUSE_409_007", parse(dup.body()).path("code").asText());

        // 更新启停
        HttpResponse<String> updated = putJson("/api/v1/admin/warehouses/" + whId,
                "{\"warehouseNo\":\"WH-HZ\",\"name\":\"杭州区域仓-停用\",\"type\":\"REGION\",\"status\":\"DISABLED\"}", adminToken);
        assertEquals(200, updated.statusCode(), updated.body());
        assertEquals("DISABLED", parse(updated.body()).path("data").path("status").asText());

        // 覆盖区域 CRUD
        HttpResponse<String> cov = postJson("/api/v1/admin/warehouses/" + whId + "/coverages",
                "{\"provinceCode\":\"330000\",\"cityCode\":\"\",\"priority\":5}", adminToken);
        assertEquals(200, cov.statusCode(), cov.body());
        long covId = parse(cov.body()).path("data").path("id").asLong();
        HttpResponse<String> covDup = postJson("/api/v1/admin/warehouses/" + whId + "/coverages",
                "{\"provinceCode\":\"330000\",\"cityCode\":\"\"}", adminToken);
        assertEquals(409, covDup.statusCode(), covDup.body());
        assertEquals("WAREHOUSE_409_007", parse(covDup.body()).path("code").asText());
        assertEquals(1, parse(get("/api/v1/admin/warehouses/" + whId + "/coverages", adminToken).body())
                .path("data").size());
        HttpResponse<String> covDel = httpDelete("/api/v1/admin/warehouses/coverages/" + covId, adminToken);
        assertEquals(200, covDel.statusCode(), covDel.body());
        assertEquals(404, httpDelete("/api/v1/admin/warehouses/coverages/" + covId, adminToken).statusCode());

        // 存在覆盖区域时删除仓库被拒绝；删除覆盖后可删
        long cov2Id = parse(postJson("/api/v1/admin/warehouses/" + whId + "/coverages",
                "{\"provinceCode\":\"330000\",\"cityCode\":\"330100\"}", adminToken).body())
                .path("data").path("id").asLong();
        HttpResponse<String> blocked = postJson("/api/v1/admin/warehouses/batch-delete",
                "{\"ids\":[" + whId + "]}", adminToken);
        assertEquals(409, blocked.statusCode(), blocked.body());
        assertEquals("WAREHOUSE_409_006", parse(blocked.body()).path("code").asText());
        assertEquals(200, httpDelete("/api/v1/admin/warehouses/coverages/" + cov2Id, adminToken).statusCode());
        HttpResponse<String> deleted = postJson("/api/v1/admin/warehouses/batch-delete",
                "{\"ids\":[" + whId + "]}", adminToken);
        assertEquals(200, deleted.statusCode(), deleted.body());
        assertEquals(1, parse(deleted.body()).path("data").path("deleted").asInt());

        // WAREHOUSE 角色可执行库存操作（入库）
        JsonNode snap = parse(postJson("/api/v1/admin/warehouses/stocks/purchase-in",
                "{\"warehouseId\":7001,\"skuId\":8001,\"qty\":5,\"bizNo\":\"PERM-IN-1\",\"remark\":\"角色权限验证\"}",
                warehouseToken).body()).path("data");
        assertEquals(5, snap.path("physicalQty").asInt());
        assertEquals(5, snap.path("availableQty").asInt());
    }
}
