package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;

class ProductAdminCrudIntegrationTest extends ProductIntegrationTestSupport {

    @Test
    void adminCrudCategoriesSpusSkus_andNonAdminForbidden() throws Exception {
        createUser(9601, "13900009601", "商品管理员", null, "ADMIN");
        createUser(9602, "13900009602", "普通老板", null);
        String adminToken = loginAndGetToken("13900009601");
        String ownerToken = loginAndGetToken("13900009602");

        // 非管理员访问后台商品接口 → 403
        HttpResponse<String> denied = get("/api/v1/admin/products/categories", ownerToken);
        assertEquals(403, denied.statusCode(), denied.body());
        assertEquals("AUTH_403_001", parse(denied.body()).path("code").asText());

        // 分类 CRUD
        HttpResponse<String> cResp = postJson("/api/v1/admin/products/categories",
                "{\"name\":\"碳酸饮料\",\"sort\":1}", adminToken);
        assertEquals(200, cResp.statusCode(), cResp.body());
        long categoryId = parse(cResp.body()).path("data").path("id").asLong();
        assertTrue(get("/api/v1/admin/products/categories", adminToken).body().contains("碳酸饮料"));
        HttpResponse<String> cUpd = putJson("/api/v1/admin/products/categories/" + categoryId,
                "{\"name\":\"碳酸饮料2\",\"status\":\"DISABLED\"}", adminToken);
        assertEquals(200, cUpd.statusCode(), cUpd.body());
        assertEquals("DISABLED", parse(cUpd.body()).path("data").path("status").asText());

        // SPU CRUD（默认 OFF_SHELF；重复编码 409；上架）
        String spuJson = "{\"categoryId\":" + categoryId + ",\"spuCode\":\"SPU-ADM-1\",\"name\":\"可乐\",\"brand\":\"XX\","
                + "\"spec\":\"330ml*24\",\"images\":[\"a.jpg\"],\"description\":\"desc\",\"sort\":2}";
        HttpResponse<String> sResp = postJson("/api/v1/admin/products/spus", spuJson, adminToken);
        assertEquals(200, sResp.statusCode(), sResp.body());
        long spuId = parse(sResp.body()).path("data").path("id").asLong();
        assertEquals("OFF_SHELF", parse(sResp.body()).path("data").path("status").asText());
        assertEquals("a.jpg", parse(sResp.body()).path("data").path("images").get(0).asText());
        HttpResponse<String> sDup = postJson("/api/v1/admin/products/spus", spuJson, adminToken);
        assertEquals(409, sDup.statusCode(), sDup.body());
        assertEquals("PRODUCT_409_002", parse(sDup.body()).path("code").asText());
        HttpResponse<String> sUpd = putJson("/api/v1/admin/products/spus/" + spuId,
                spuJson.replace("可乐", "可乐-上架").replace("\"sort\":2", "\"status\":\"ON_SHELF\""), adminToken);
        assertEquals(200, sUpd.statusCode(), sUpd.body());
        assertEquals("ON_SHELF", parse(sUpd.body()).path("data").path("status").asText());

        // SKU CRUD（basePrice 归一到两位小数字符串；重复编码 409；上架）
        String skuJson = "{\"spuId\":" + spuId + ",\"skuCode\":\"SKU-ADM-1\",\"name\":\"可乐330整箱\",\"flavor\":\"原味\","
                + "\"spec\":\"330ml*24\",\"boxQty\":24,\"basePrice\":36.5,\"moq\":2,\"mixGroup\":\"COLA\",\"weight\":13.5,"
                + "\"isGiftOnly\":1}";
        HttpResponse<String> kResp = postJson("/api/v1/admin/products/skus", skuJson, adminToken);
        assertEquals(200, kResp.statusCode(), kResp.body());
        long skuId = parse(kResp.body()).path("data").path("id").asLong();
        assertEquals("36.50", parse(kResp.body()).path("data").path("basePrice").asText());
        assertEquals("OFF_SHELF", parse(kResp.body()).path("data").path("status").asText());
        assertEquals(1, parse(kResp.body()).path("data").path("isGiftOnly").asInt());
        // isGiftOnly 仅允许 0/1：非法值 422 PRODUCT_422_005
        HttpResponse<String> badGiftFlag = postJson("/api/v1/admin/products/skus",
                skuJson.replace("SKU-ADM-1", "SKU-ADM-BADGIFT").replace("\"isGiftOnly\":1", "\"isGiftOnly\":2"),
                adminToken);
        assertEquals(422, badGiftFlag.statusCode(), badGiftFlag.body());
        assertEquals("PRODUCT_422_005", parse(badGiftFlag.body()).path("code").asText());
        HttpResponse<String> kDup = postJson("/api/v1/admin/products/skus", skuJson, adminToken);
        assertEquals(409, kDup.statusCode(), kDup.body());
        assertEquals("PRODUCT_409_002", parse(kDup.body()).path("code").asText());
        HttpResponse<String> kUpd = putJson("/api/v1/admin/products/skus/" + skuId,
                skuJson.replace("\"basePrice\":36.5", "\"basePrice\":36.0")
                        .replace("可乐330整箱", "可乐330整箱-上架")
                        .replace("\"weight\":13.5", "\"weight\":13.5,\"status\":\"ON_SHELF\"")
                        .replace("\"isGiftOnly\":1", "\"isGiftOnly\":0"), adminToken);
        assertEquals(200, kUpd.statusCode(), kUpd.body());
        assertEquals("ON_SHELF", parse(kUpd.body()).path("data").path("status").asText());
        assertEquals("36.00", parse(kUpd.body()).path("data").path("basePrice").asText());
        assertEquals(0, parse(kUpd.body()).path("data").path("isGiftOnly").asInt());

        // 批量删除（deleteByIds 逻辑删除）：临时 SKU
        String sku2Json = skuJson.replace("SKU-ADM-1", "SKU-ADM-2").replace("可乐330整箱", "可乐临时SKU");
        long sku2Id = parse(postJson("/api/v1/admin/products/skus", sku2Json, adminToken).body())
                .path("data").path("id").asLong();
        HttpResponse<String> delSku2 = postJson("/api/v1/admin/products/skus/batch-delete",
                "{\"ids\":[" + sku2Id + "]}", adminToken);
        assertEquals(200, delSku2.statusCode(), delSku2.body());
        assertEquals(1, parse(delSku2.body()).path("data").path("deleted").asInt());
        assertFalse(get("/api/v1/admin/products/skus?spuId=" + spuId, adminToken).body().contains("SKU-ADM-2"));

        // 引用保护：SKU 存在时删 SPU → 409 PRODUCT_409_003；存在子分类时删父分类 → 409
        HttpResponse<String> delSpuBlocked = postJson("/api/v1/admin/products/spus/batch-delete",
                "{\"ids\":[" + spuId + "]}", adminToken);
        assertEquals(409, delSpuBlocked.statusCode(), delSpuBlocked.body());
        assertEquals("PRODUCT_409_003", parse(delSpuBlocked.body()).path("code").asText());
        long childId = parse(postJson("/api/v1/admin/products/categories",
                "{\"parentId\":" + categoryId + ",\"name\":\"子分类\"}", adminToken).body())
                .path("data").path("id").asLong();
        HttpResponse<String> delCatBlocked = postJson("/api/v1/admin/products/categories/batch-delete",
                "{\"ids\":[" + categoryId + "]}", adminToken);
        assertEquals(409, delCatBlocked.statusCode(), delCatBlocked.body());
        assertEquals("PRODUCT_409_003", parse(delCatBlocked.body()).path("code").asText());

        // 依次删除 SKU -> SPU -> 分类
        assertEquals(200, postJson("/api/v1/admin/products/skus/batch-delete", "{\"ids\":[" + skuId + "]}", adminToken).statusCode());
        assertEquals(200, postJson("/api/v1/admin/products/spus/batch-delete", "{\"ids\":[" + spuId + "]}", adminToken).statusCode());
        HttpResponse<String> delCats = postJson("/api/v1/admin/products/categories/batch-delete",
                "{\"ids\":[" + categoryId + "," + childId + "]}", adminToken);
        assertEquals(200, delCats.statusCode(), delCats.body());
        assertEquals(2, parse(delCats.body()).path("data").path("deleted").asInt());
    }
}
