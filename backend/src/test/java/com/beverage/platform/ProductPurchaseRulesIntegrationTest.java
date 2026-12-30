package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 5：MOQ（单品起订量 422 PRODUCT_422_002）与跨口味混批（同 mix_group 合计 422 PRODUCT_422_003）。
 */
class ProductPurchaseRulesIntegrationTest extends ProductIntegrationTestSupport {

    private static final long STORE = 9740;
    private static final long SKU_PLAIN = 9820;
    private static final long SKU_COLA_A = 9821;
    private static final long SKU_COLA_B = 9822;
    private static final long SKU_OTHER = 9823;

    @Test
    void moqAndMixGroupRulesAreEnforcedOnQuote() throws Exception {
        createUser(9640, "13900009640", "规则老板", null);
        createOwnedStore(STORE, 9640, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedCategory(9900, "测试分类");
        seedSpu(9901, 9900, "测试SPU", "ON_SHELF");
        BigDecimal price10 = new BigDecimal("10.00");
        BigDecimal price12 = new BigDecimal("12.00");
        seedSku(SKU_PLAIN, 9901, "单品无混批", price10, 3, null, "ON_SHELF");
        seedSku(SKU_COLA_A, 9901, "可乐原味", price10, 5, "COLA", "ON_SHELF");
        seedSku(SKU_COLA_B, 9901, "可乐无糖", price10, 5, "COLA", "ON_SHELF");
        seedSku(SKU_OTHER, 9901, "其他口味", price12, 4, "OTHER", "ON_SHELF");
        String token = loginAndGetToken("13900009640");

        // 单品低于 MOQ → 422 PRODUCT_422_002
        HttpResponse<String> belowMoq = postJson("/api/v1/store/products/quote", quoteBody(SKU_PLAIN, 2), token);
        assertEquals(422, belowMoq.statusCode(), belowMoq.body());
        assertEquals("PRODUCT_422_002", parse(belowMoq.body()).path("code").asText());

        // 单品达到 MOQ → 200
        assertEquals(200, postJson("/api/v1/store/products/quote", quoteBody(SKU_PLAIN, 3), token).statusCode());

        // 重复 skuId 行先合并再校验：2 + 2 = 4 >= 3 → 200，且合并为单行 qty=4
        HttpResponse<String> mergedResp = postJson("/api/v1/store/products/quote",
                "{\"items\":[{\"skuId\":9820,\"qty\":2},{\"skuId\":9820,\"qty\":2}]}", token);
        assertEquals(200, mergedResp.statusCode(), mergedResp.body());
        JsonNode mergedItems = parse(mergedResp.body()).path("data").path("items");
        assertEquals(1, mergedItems.size());
        assertEquals(4, mergedItems.get(0).path("qty").asInt());
        assertEquals("40.00", parse(mergedResp.body()).path("data").path("goodsAmount").asText());

        // 同 mix_group 单品不足 MOQ → 422 PRODUCT_422_003
        HttpResponse<String> mixFail1 = postJson("/api/v1/store/products/quote", quoteBody(SKU_COLA_A, 3), token);
        assertEquals(422, mixFail1.statusCode(), mixFail1.body());
        assertEquals("PRODUCT_422_003", parse(mixFail1.body()).path("code").asText());

        // 跨口味混批满足：3 + 2 = 5 >= max(moq=5) → 200
        HttpResponse<String> mixOk = postJson("/api/v1/store/products/quote",
                "{\"items\":[{\"skuId\":9821,\"qty\":3},{\"skuId\":9822,\"qty\":2}]}", token);
        assertEquals(200, mixOk.statusCode(), mixOk.body());
        JsonNode okData = parse(mixOk.body()).path("data");
        assertEquals(2, okData.path("items").size());
        assertEquals("50.00", okData.path("goodsAmount").asText());

        // 跨口味混批不满足：2 + 2 = 4 < 5 → 422 PRODUCT_422_003
        HttpResponse<String> mixFail2 = postJson("/api/v1/store/products/quote",
                "{\"items\":[{\"skuId\":9821,\"qty\":2},{\"skuId\":9822,\"qty\":2}]}", token);
        assertEquals(422, mixFail2.statusCode(), mixFail2.body());
        assertEquals("PRODUCT_422_003", parse(mixFail2.body()).path("code").asText());

        // 不同 mix_group 不可互相混算：OTHER 组 3 < 4 → 422 PRODUCT_422_003
        HttpResponse<String> mixFail3 = postJson("/api/v1/store/products/quote",
                "{\"items\":[{\"skuId\":9821,\"qty\":5},{\"skuId\":9823,\"qty\":3}]}", token);
        assertEquals(422, mixFail3.statusCode(), mixFail3.body());
        assertEquals("PRODUCT_422_003", parse(mixFail3.body()).path("code").asText());
    }
}
