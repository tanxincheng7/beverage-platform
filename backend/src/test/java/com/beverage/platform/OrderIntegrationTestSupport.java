package com.beverage.platform;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

/**
 * Task 1.4 order 集成测试支撑：每用例前清空订单/购物车/商品测试种子与 9680-9689 用户、9300-9319 门店等。
 */
public abstract class OrderIntegrationTestSupport extends WarehouseIntegrationTestSupport {

    protected static final long WH_DEFAULT = 7001;

    @BeforeEach
    void cleanOrderFixtures() {
        cleanCreditFixtures();
        cleanReturnFixtures();
        cleanDistFixtures();
        cleanSfaInvoiceFixtures();
        jdbcTemplate.update("DELETE FROM biz_refund_record");
        jdbcTemplate.update("DELETE FROM biz_payment_record");
        jdbcTemplate.update("DELETE FROM biz_notify_log");
        Set<String> payKeys = stringRedisTemplate.keys("pay:*");
        if (payKeys != null && !payKeys.isEmpty()) {
            stringRedisTemplate.delete(payKeys);
        }
        jdbcTemplate.update("DELETE FROM biz_order_item");
        jdbcTemplate.update("DELETE FROM biz_order");
        jdbcTemplate.update("DELETE FROM biz_store_favorite");
        jdbcTemplate.update("DELETE FROM biz_sku_ladder_price");
        jdbcTemplate.update("DELETE FROM biz_sku_tier_region_price");
        jdbcTemplate.update("DELETE FROM biz_sku_store_price");
        jdbcTemplate.update("DELETE FROM biz_sku_area_rule");
        jdbcTemplate.update("DELETE FROM biz_promo_gift_rule");
        jdbcTemplate.update("DELETE FROM biz_product_sku");
        jdbcTemplate.update("DELETE FROM biz_product_spu");
        jdbcTemplate.update("DELETE FROM biz_category");
        jdbcTemplate.update("""
                DELETE FROM biz_customer_audit_log
                 WHERE store_id BETWEEN 9300 AND 9319 OR target_user_id BETWEEN 9680 AND 9689
                    OR operator_id BETWEEN 9680 AND 9689
                """);
        jdbcTemplate.update("DELETE FROM biz_store_member WHERE store_id BETWEEN 9300 AND 9319 OR user_id BETWEEN 9680 AND 9689");
        jdbcTemplate.update("DELETE FROM biz_store WHERE id BETWEEN 9300 AND 9319 OR owner_user_id BETWEEN 9680 AND 9689");
        jdbcTemplate.update("DELETE FROM sys_user_role WHERE user_id BETWEEN 9680 AND 9689");
        jdbcTemplate.update("DELETE FROM sys_user WHERE id BETWEEN 9680 AND 9689");
        Set<String> cartKeys = stringRedisTemplate.keys("cart:*");
        if (cartKeys != null && !cartKeys.isEmpty()) {
            stringRedisTemplate.delete(cartKeys);
        }
    }

    @AfterEach
    void cleanOrderRowsAfterEach() {
        cleanCreditFixtures();
        cleanReturnFixtures();
        cleanDistFixtures();
        cleanSfaInvoiceFixtures();
        jdbcTemplate.update("DELETE FROM biz_refund_record");
        jdbcTemplate.update("DELETE FROM biz_payment_record");
        jdbcTemplate.update("DELETE FROM biz_notify_log");
        Set<String> payKeys = stringRedisTemplate.keys("pay:*");
        if (payKeys != null && !payKeys.isEmpty()) {
            stringRedisTemplate.delete(payKeys);
        }
        jdbcTemplate.update("DELETE FROM biz_order_item");
        jdbcTemplate.update("DELETE FROM biz_order");
        Set<String> cartKeys = stringRedisTemplate.keys("cart:*");
        if (cartKeys != null && !cartKeys.isEmpty()) {
            stringRedisTemplate.delete(cartKeys);
        }
    }

    protected BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    /** 清理售后/退货全部测试数据与退货完成钩子记录（须在订单/明细删除前执行） */
    protected void cleanReturnFixtures() {
        jdbcTemplate.update("DELETE FROM biz_return_gift_debt");
        jdbcTemplate.update("DELETE FROM biz_return_gift_deduct");
        jdbcTemplate.update("DELETE FROM biz_return_item");
        jdbcTemplate.update("DELETE FROM biz_return_order");
        com.beverage.platform.testsupport.TestOrderReturnCompletedHookRecorder.reset();
    }

    /** 清理赊销/预存全部测试数据与测试钩子记录（集成测试串行共享单库） */
    protected void cleanCreditFixtures() {
        jdbcTemplate.update("DELETE FROM biz_credit_ledger");
        jdbcTemplate.update("DELETE FROM biz_credit_bill_order");
        jdbcTemplate.update("DELETE FROM biz_credit_bill");
        jdbcTemplate.update("DELETE FROM biz_credit_repayment");
        jdbcTemplate.update("DELETE FROM biz_credit_account");
        jdbcTemplate.update("DELETE FROM biz_prepay_ledger");
        jdbcTemplate.update("DELETE FROM biz_prepay_account");
        com.beverage.platform.testsupport.TestCreditBillSettledHookRecorder.reset();
    }

    protected void cleanSfaInvoiceFixtures() {
        jdbcTemplate.update("DELETE FROM biz_visit_log");
        jdbcTemplate.update("DELETE FROM biz_store_coordinate_submit");
        jdbcTemplate.update("DELETE FROM biz_invoice_request_order");
        jdbcTemplate.update("DELETE FROM biz_invoice_request");
        jdbcTemplate.update("DELETE FROM biz_invoice_title");
    }

    /** 清理分销/佣金/提现全部测试数据 */
    protected void cleanDistFixtures() {
        jdbcTemplate.update("DELETE FROM biz_dist_commission_ledger");
        jdbcTemplate.update("DELETE FROM biz_commission_withdraw");
        jdbcTemplate.update("DELETE FROM biz_commission_account");
        jdbcTemplate.update("DELETE FROM biz_dist_commission_rule");
        jdbcTemplate.update("DELETE FROM biz_dist_relation");
    }

    /** 创建并绑定为 OWNER 的门店（store_name 以 IT- 开头由父清理回收） */
    protected long createOwnedStore(long storeId, long ownerUserId, String authStatus,
                                    String provinceCode, String cityCode, String customerLevel, int isDefault) {
        createStore(storeId, "IT-店铺" + storeId, ownerUserId, authStatus, provinceCode, cityCode, null, null, null);
        jdbcTemplate.update("UPDATE biz_store SET customer_level = ? WHERE id = ?", customerLevel, storeId);
        createMember(storeId * 10 + 1, storeId, ownerUserId, "OWNER", "ENABLED", isDefault, "");
        return storeId;
    }

    /** 确保测试分类 9900 + SPU 9901 存在，并插入 ON_SHELF SKU */
    protected void seedOrderProduct(long skuId, String skuName, BigDecimal basePrice, int moq) {
        jdbcTemplate.update("""
                INSERT IGNORE INTO biz_category (id, parent_id, name, sort, status)
                VALUES (9900, 0, '测试分类', 0, 'ENABLED')
                """);
        jdbcTemplate.update("""
                INSERT IGNORE INTO biz_product_spu (id, category_id, spu_code, name, unit, status)
                VALUES (9901, 9900, 'SPU9901', '测试SPU', '箱', 'ON_SHELF')
                """);
        jdbcTemplate.update("""
                INSERT INTO biz_product_sku (id, spu_id, sku_code, name, box_qty, base_price, moq, status)
                VALUES (?, 9901, ?, ?, 24, ?, ?, 'ON_SHELF')
                """, skuId, "OSKU" + skuId, skuName, basePrice, moq);
    }

    protected void seedStoreAreaRule(long id, long skuId, String ruleType, String province, String city) {
        jdbcTemplate.update("""
                INSERT INTO biz_sku_area_rule (id, target_type, target_id, rule_type, province_code, city_code, status)
                VALUES (?, 'SKU', ?, ?, ?, ?, 1)
                """, id, skuId, ruleType, province == null ? "" : province, city == null ? "" : city);
    }

    protected void seedStoreSpecificPrice(long id, long skuId, long storeId, BigDecimal price) {
        jdbcTemplate.update("""
                INSERT INTO biz_sku_store_price (id, sku_id, store_id, price, status)
                VALUES (?, ?, ?, ?, 1)
                """, id, skuId, storeId, price);
    }

    protected void seedFreightTemplate(long id, String chargeType, BigDecimal baseFee, BigDecimal freeThreshold) {
        jdbcTemplate.update("""
                INSERT INTO biz_freight_template (id, name, charge_type, base_fee, free_threshold, status)
                VALUES (?, ?, ?, ?, ?, 1)
                """, id, "运费模板" + id, chargeType, baseFee, freeThreshold);
    }

    protected void seedPromoRule(long id, String ruleType, Long mainSkuId, long giftSkuId,
                                 Integer thresholdQty, BigDecimal thresholdAmount, int giftQty,
                                 int perTier, Integer maxGiftQty) {
        jdbcTemplate.update("""
                INSERT INTO biz_promo_gift_rule
                    (id, name, rule_type, main_sku_id, gift_sku_id, threshold_qty, threshold_amount,
                     gift_qty, per_tier, max_gift_qty, priority, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 'ENABLED')
                """, id, "测试买赠" + id, ruleType, mainSkuId, giftSkuId, thresholdQty, thresholdAmount,
                giftQty, perTier, maxGiftQty);
    }

    protected String orderJson(String itemsJson, String deliveryType, String payChannel, Long freightTemplateId,
                               String expectedPayableAmount) {
        StringBuilder sb = new StringBuilder("{\"items\":").append(itemsJson)
                .append(",\"deliveryType\":\"").append(deliveryType).append("\"")
                .append(",\"payChannel\":\"").append(payChannel).append("\"");
        if (freightTemplateId != null) {
            sb.append(",\"freightTemplateId\":").append(freightTemplateId);
        }
        if (expectedPayableAmount != null) {
            sb.append(",\"expectedPayableAmount\":\"").append(expectedPayableAmount).append("\"");
        }
        sb.append(",\"receiverName\":\"收货人\",\"receiverPhone\":\"13900000000\",\"receiverAddress\":\"测试收货地址\"}");
        return sb.toString();
    }

    protected String itemsJson(Object... skuQtyPairs) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < skuQtyPairs.length; i += 2) {
            if (i > 0) {
                sb.append(",");
            }
            sb.append("{\"skuId\":").append(skuQtyPairs[i]).append(",\"qty\":").append(skuQtyPairs[i + 1]).append("}");
        }
        return sb.append("]").toString();
    }

    protected HttpResponse<String> postJsonWithHeaders(String path, String jsonBody, String token,
                                                       Map<String, String> headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url(path)))
                .header("Content-Type", "application/json; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
        if (token != null) {
            builder.header("satoken", token);
        }
        if (headers != null) {
            headers.forEach(builder::header);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    protected long orderIdFrom(String body) {
        return org.junit.jupiter.api.Assertions.assertDoesNotThrow(
                () -> parse(body).path("data").path("id").asLong());
    }
}
