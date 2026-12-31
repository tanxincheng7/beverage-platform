package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * 验收场景 3：区域防串货（无规则全国、ALLOW 白名单、DENY 黑名单、DENY 覆盖 ALLOW、市级精确 vs 省级通配、SPU 级规则）。
 */
class ProductAreaRuleIntegrationTest extends ProductIntegrationTestSupport {

    private static final long HZ_STORE = 9720;
    private static final long NJ_STORE = 9721;
    private static final long NB_STORE = 9722;

    @Test
    void areaRulesFilterListAndRejectDetailAndQuote() throws Exception {
        createUser(9620, "13900009620", "华东老板", null);
        createOwnedStore(HZ_STORE, 9620, "APPROVED", "330000", "330100", "STANDARD", 1); // 杭州
        createOwnedStore(NJ_STORE, 9620, "APPROVED", "320000", "320100", "STANDARD", 0); // 南京
        createOwnedStore(NB_STORE, 9620, "APPROVED", "330000", "330200", "STANDARD", 0); // 宁波

        seedCategory(9900, "测试分类");
        seedSpu(9901, 9900, "测试SPU1", "ON_SHELF");
        seedSpu(9902, 9900, "测试SPU2-限售", "ON_SHELF");
        BigDecimal price = new BigDecimal("10.00");
        seedSku(9801, 9901, "无规则SKU", price, 1, null, "ON_SHELF");
        seedSku(9802, 9901, "ALLOW浙江SKU", price, 1, null, "ON_SHELF");
        seedSku(9803, 9901, "DENY杭州SKU", price, 1, null, "ON_SHELF");
        seedSku(9804, 9901, "ALLOW浙江DENY杭州SKU", price, 1, null, "ON_SHELF");
        seedSku(9805, 9901, "ALLOW杭州精确SKU", price, 1, null, "ON_SHELF");
        seedSku(9806, 9902, "SPU级DENY浙江SKU", price, 1, null, "ON_SHELF");

        // 9802：ALLOW 浙江省（省级通配）
        seedAreaRule(9951, "SKU", 9802, "ALLOW", "330000", "");
        // 9803：DENY 杭州市（市级精确）
        seedAreaRule(9952, "SKU", 9803, "DENY", "330000", "330100");
        // 9804：ALLOW 浙江省 + DENY 杭州市（DENY 覆盖 ALLOW）
        seedAreaRule(9953, "SKU", 9804, "ALLOW", "330000", "");
        seedAreaRule(9954, "SKU", 9804, "DENY", "330000", "330100");
        // 9805：ALLOW 杭州市（白名单精确，其他城市不命中）
        seedAreaRule(9955, "SKU", 9805, "ALLOW", "330000", "330100");
        // 9806：SPU 级 DENY 浙江省
        seedAreaRule(9956, "SPU", 9902, "DENY", "330000", "");

        String token = loginAndGetToken("13900009620");

        // 杭州门店可见集合：{9801 无规则, 9802 省 ALLOW 命中, 9805 市 ALLOW 命中}
        switchStore(token, HZ_STORE);
        assertEquals(Set.of(9801L, 9802L, 9805L), visibleSet(token));
        HttpResponse<String> denyDetail = get("/api/v1/store/products/9803", token);
        assertEquals(422, denyDetail.statusCode(), denyDetail.body());
        assertEquals("PRODUCT_422_001", parse(denyDetail.body()).path("code").asText());
        // DENY 覆盖 ALLOW：9804 详情拒绝
        assertEquals(422, get("/api/v1/store/products/9804", token).statusCode());
        // SPU 级 DENY：9806 详情拒绝
        assertEquals(422, get("/api/v1/store/products/9806", token).statusCode());
        // 可见 SKU 详情正常
        assertEquals(200, get("/api/v1/store/products/9801", token).statusCode());

        // 宁波门店（同省不同市）：ALLOW 浙江命中 9802/9804；9803 市 DENY 不命中放行；9805 市 ALLOW 未命中被拒；9806 SPU 省 DENY 被拒
        switchStore(token, NB_STORE);
        assertEquals(Set.of(9801L, 9802L, 9803L, 9804L), visibleSet(token));
        assertEquals(422, get("/api/v1/store/products/9805", token).statusCode());
        assertEquals(422, get("/api/v1/store/products/9806", token).statusCode());

        // 南京门店（不同省）：9802/9804/9805 因 ALLOW 白名单未命中被拒；9803 DENY 不命中放行；9806 SPU DENY 不命中放行
        switchStore(token, NJ_STORE);
        assertEquals(Set.of(9801L, 9803L, 9806L), visibleSet(token));
        assertEquals(200, get("/api/v1/store/products/9803", token).statusCode());
        HttpResponse<String> njDenyDetail = get("/api/v1/store/products/9802", token);
        assertEquals(422, njDenyDetail.statusCode());
        assertEquals("PRODUCT_422_001", parse(njDenyDetail.body()).path("code").asText());
        assertEquals(422, get("/api/v1/store/products/9805", token).statusCode());

        // 报价同样拦截区域不可售：南京门店报价 9802 → 422
        HttpResponse<String> njQuote = postJson("/api/v1/store/products/quote", quoteBody(9802, 1), token);
        assertEquals(422, njQuote.statusCode(), njQuote.body());
        assertEquals("PRODUCT_422_001", parse(njQuote.body()).path("code").asText());
        // 南京门店报价 9801 正常
        assertEquals(200, postJson("/api/v1/store/products/quote", quoteBody(9801, 1), token).statusCode());

        // 杭州门店报价 SPU 限售 SKU 9806 → 422
        switchStore(token, HZ_STORE);
        HttpResponse<String> hzQuote = postJson("/api/v1/store/products/quote", quoteBody(9806, 1), token);
        assertEquals(422, hzQuote.statusCode(), hzQuote.body());
        assertEquals("PRODUCT_422_001", parse(hzQuote.body()).path("code").asText());
    }

    private Set<Long> visibleSet(String token) throws Exception {
        HttpResponse<String> resp = get("/api/v1/store/products", token);
        assertEquals(200, resp.statusCode(), resp.body());
        List<Long> ids = skuIds(parse(resp.body()).path("data"));
        return new HashSet<>(ids);
    }
}
