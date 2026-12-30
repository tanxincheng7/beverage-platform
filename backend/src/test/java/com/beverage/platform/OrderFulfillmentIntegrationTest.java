package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.beverage.platform.order.facade.OrderPaymentFacade;
import com.beverage.platform.order.service.OrderMaintenanceService;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 6：三种配送出库、三联送货单（241mm×140mm 数据 + print_count 原子递增 + 赠品 0 元行）、
 * 15 天自动收货、自有货车签收回传、门店确认收货。
 */
class OrderFulfillmentIntegrationTest extends OrderIntegrationTestSupport {

    private static final long OWNER = 9681;
    private static final long STORE = 9301;
    private static final long WAREHOUSE_USER = 9680;
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Autowired
    private OrderPaymentFacade orderPaymentFacade;
    @Autowired
    private OrderMaintenanceService orderMaintenanceService;

    private void seedBase() {
        seedWarehouse(WH_DEFAULT, "默认总厂仓", "FACTORY", "330000", "330100", 1, "ENABLED");
        createUser(OWNER, "13900009681", "门店老板", null);
        createUser(WAREHOUSE_USER, "13900009680", "仓库操作员", null, "WAREHOUSE");
        createOwnedStore(STORE, OWNER, "APPROVED", "330000", "330100", "STANDARD", 1);
        seedOrderProduct(8700, "主品饮料", bd("10.00"), 1);
        seedOrderProduct(8705, "赠品饮料", bd("24.00"), 1);
        seedStock(WH_DEFAULT, 8700, 20, 0, 20, 0);
        seedStock(WH_DEFAULT, 8705, 5, 0, 5, 0);
        seedPromoRule(9480, "BUY_X_GIFT_Y", 8700L, 8705, 2, null, 1, 1, null); // 买2送1
    }

    private long createPaidOrder(String ownerToken, int qty, String deliveryType) throws Exception {
        HttpResponse<String> created = postJson("/api/v1/store/orders",
                orderJson(itemsJson(8700, qty), deliveryType, "WECHAT_JSAPI", null, null), ownerToken);
        assertEquals(200, created.statusCode(), created.body());
        JsonNode data = parse(created.body()).path("data");
        long orderId = data.path("id").asLong();
        orderPaymentFacade.markPaid(orderId, "WECHAT_JSAPI", new java.math.BigDecimal(data.path("totalAmount").asText()), "FUL-" + orderId);
        return orderId;
    }

    @Test
    void thirdPartyShipDeliverySlipPrintCountGiftLineAndAutoReceive() throws Exception {
        seedBase();
        String ownerToken = loginAndGetToken("13900009681");
        String whToken = loginAndGetToken("13900009680");
        // 订单 1：第三方物流，买 2 主品赠 1 赠品；total = 20.00
        long orderId = createPaidOrder(ownerToken, 2, "THIRD_PARTY_LOGISTICS");
        assertEquals(2, intField(stockRow(WH_DEFAULT, 8700), "locked_qty"));
        assertEquals(1, intField(stockRow(WH_DEFAULT, 8705), "locked_qty"));

        // PAID_WAIT_PICK 阶段打印送货单 → 409 ORDER_409_001
        HttpResponse<String> earlySlip = get("/api/v1/admin/orders/" + orderId + "/delivery-slip", whToken);
        assertEquals(409, earlySlip.statusCode(), earlySlip.body());
        assertEquals("ORDER_409_001", parse(earlySlip.body()).path("code").asText());

        // 仓库开始配货 → PICKING；同操作人重复点击幂等
        HttpResponse<String> picking = postEmpty("/api/v1/admin/orders/" + orderId + "/start-picking", whToken);
        assertEquals(200, picking.statusCode(), picking.body());
        JsonNode pickData = parse(picking.body()).path("data");
        assertEquals("PICKING", pickData.path("status").asText());
        assertEquals(WAREHOUSE_USER, pickData.path("pickBy").asLong());
        assertTrue(!pickData.path("pickTime").isNull());
        HttpResponse<String> pickingAgain = postEmpty("/api/v1/admin/orders/" + orderId + "/start-picking", whToken);
        assertEquals(200, pickingAgain.statusCode(), pickingAgain.body());
        assertEquals("PICKING", parse(pickingAgain.body()).path("data").path("status").asText());

        // PICKING 阶段打印送货单 → print_count 1；包含主品与赠品 0 元行
        HttpResponse<String> slip1 = get("/api/v1/admin/orders/" + orderId + "/delivery-slip", whToken);
        assertEquals(200, slip1.statusCode(), slip1.body());
        JsonNode slipData1 = parse(slip1.body()).path("data");
        assertEquals(1, slipData1.path("printCount").asInt());
        assertEquals("默认总厂仓", slipData1.path("warehouseName").asText());
        assertEquals("THIRD_PARTY_LOGISTICS", slipData1.path("deliveryType").asText());
        assertEquals("20.00", slipData1.path("totalAmount").asText());
        assertEquals(2, slipData1.path("items").size());
        JsonNode giftLine = null;
        JsonNode mainLine = null;
        for (JsonNode n : slipData1.path("items")) {
            if ("GIFT".equals(n.path("itemType").asText())) {
                giftLine = n;
            } else {
                mainLine = n;
            }
        }
        assertNotNull(giftLine);
        assertNotNull(mainLine);
        assertEquals("0.00", giftLine.path("unitPrice").asText());
        assertEquals("0.00", giftLine.path("lineAmount").asText());
        assertEquals(1, giftLine.path("qty").asInt());
        assertEquals("10.00", mainLine.path("unitPrice").asText());
        assertEquals("20.00", mainLine.path("lineAmount").asText());

        // 第三方物流未填物流单号 → 422 ORDER_422_003（状态保持 PICKING）
        HttpResponse<String> shipNoLogistics = postJson("/api/v1/admin/orders/" + orderId + "/ship", "{}", whToken);
        assertEquals(422, shipNoLogistics.statusCode(), shipNoLogistics.body());
        assertEquals("ORDER_422_003", parse(shipNoLogistics.body()).path("code").asText());

        // 出库发货：实扣主品+赠品锁定库存、写 shipped_at 与 auto_receive_at(=+15d)
        HttpResponse<String> shippedResp = postJson("/api/v1/admin/orders/" + orderId + "/ship",
                "{\"logisticsNo\":\"SF123456\"}", whToken);
        assertEquals(200, shippedResp.statusCode(), shippedResp.body());
        JsonNode shippedData = parse(shippedResp.body()).path("data");
        assertEquals("SHIPPED", shippedData.path("status").asText());
        assertEquals("SF123456", shippedData.path("logisticsNo").asText());
        LocalDateTime shippedAt = LocalDateTime.parse(shippedData.path("shippedTime").asText(), FMT);
        LocalDateTime autoReceiveAt = LocalDateTime.parse(shippedData.path("autoReceiveAt").asText(), FMT);
        assertEquals(15, Duration.between(shippedAt, autoReceiveAt).toDays());
        // 主品 20→18 可售 18；赠品 5→4 可售 4；锁定归零
        assertEquals(18, intField(stockRow(WH_DEFAULT, 8700), "physical_qty"));
        assertEquals(0, intField(stockRow(WH_DEFAULT, 8700), "locked_qty"));
        assertEquals(18, intField(stockRow(WH_DEFAULT, 8700), "available_qty"));
        assertEquals(4, intField(stockRow(WH_DEFAULT, 8705), "physical_qty"));
        assertEquals(0, intField(stockRow(WH_DEFAULT, 8705), "locked_qty"));

        // SHIPPED 阶段再次打印送货单 → print_count 2，且 shippedAt/logisticsNo 有值
        HttpResponse<String> slip2 = get("/api/v1/admin/orders/" + orderId + "/delivery-slip", whToken);
        assertEquals(200, slip2.statusCode(), slip2.body());
        JsonNode slipData2 = parse(slip2.body()).path("data");
        assertEquals(2, slipData2.path("printCount").asInt());
        assertEquals("SF123456", slipData2.path("logisticsNo").asText());
        assertTrue(!slipData2.path("shippedAt").isNull());

        // 门店确认收货 → RECEIVED
        HttpResponse<String> received = postEmpty("/api/v1/store/orders/" + orderId + "/confirm-receive", ownerToken);
        assertEquals(200, received.statusCode(), received.body());
        JsonNode receivedData = parse(received.body()).path("data");
        assertEquals("RECEIVED", receivedData.path("status").asText());
        assertTrue(!receivedData.path("receivedTime").isNull());

        // 订单 2：门店自提，无需物流单号可出库；15 天后自动收货
        long pickupOrderId = createPaidOrder(ownerToken, 1, "STORE_PICKUP");
        assertEquals(200, postEmpty("/api/v1/admin/orders/" + pickupOrderId + "/start-picking", whToken).statusCode());
        HttpResponse<String> pickupShip = postJson("/api/v1/admin/orders/" + pickupOrderId + "/ship", "{}", whToken);
        assertEquals(200, pickupShip.statusCode(), pickupShip.body());
        assertEquals("SHIPPED", parse(pickupShip.body()).path("data").path("status").asText());

        // 未到期不自动收货
        assertEquals(0, orderMaintenanceService.autoReceiveExpiredOrders(LocalDateTime.now().plusDays(1)));
        // 15 天到期 → 自动 RECEIVED（仅剩订单 2 为 SHIPPED）
        int receivedCount = orderMaintenanceService.autoReceiveExpiredOrders(LocalDateTime.now().plusDays(16));
        assertEquals(1, receivedCount);
        JsonNode pickupAfter = parse(get("/api/v1/store/orders/" + pickupOrderId, ownerToken).body()).path("data");
        assertEquals("RECEIVED", pickupAfter.path("status").asText());
        assertTrue(!pickupAfter.path("receivedTime").isNull());
    }

    @Test
    void ownDeliveryShipWithDriverConfirmDeliveryProofAndTypeChecks() throws Exception {
        seedBase();
        String ownerToken = loginAndGetToken("13900009681");
        String whToken = loginAndGetToken("13900009680");
        long orderId = createPaidOrder(ownerToken, 1, "OWN_DELIVERY");
        assertEquals(200, postEmpty("/api/v1/admin/orders/" + orderId + "/start-picking", whToken).statusCode());

        // 自有货车：可填司机/车牌，无需物流单号
        HttpResponse<String> shipped = postJson("/api/v1/admin/orders/" + orderId + "/ship",
                "{\"driverName\":\"王师傅\",\"driverPlate\":\"浙A12345\"}", whToken);
        assertEquals(200, shipped.statusCode(), shipped.body());
        JsonNode data = parse(shipped.body()).path("data");
        assertEquals("SHIPPED", data.path("status").asText());
        assertEquals("王师傅", data.path("driverName").asText());
        assertEquals("浙A12345", data.path("driverPlate").asText());

        // 签收回传缺凭证 → 422 ORDER_422_003
        HttpResponse<String> missingProof = postJson("/api/v1/admin/orders/" + orderId + "/confirm-delivery",
                "{}", whToken);
        assertEquals(422, missingProof.statusCode(), missingProof.body());
        assertEquals("ORDER_422_003", parse(missingProof.body()).path("code").asText());

        // 正常回传签收单 → RECEIVED
        HttpResponse<String> confirmed = postJson("/api/v1/admin/orders/" + orderId + "/confirm-delivery",
                "{\"deliveryProofUrl\":\"oss://proof/order-1.jpg\"}", whToken);
        assertEquals(200, confirmed.statusCode(), confirmed.body());
        JsonNode confirmedData = parse(confirmed.body()).path("data");
        assertEquals("RECEIVED", confirmedData.path("status").asText());
        assertEquals("oss://proof/order-1.jpg", confirmedData.path("deliveryProofUrl").asText());
        assertTrue(!confirmedData.path("receivedTime").isNull());

        // 非自有货车订单不能走签收回传：STORE_PICKUP 出库后 confirm-delivery → 422 ORDER_422_002
        long pickupId = createPaidOrder(ownerToken, 1, "STORE_PICKUP");
        assertEquals(200, postEmpty("/api/v1/admin/orders/" + pickupId + "/start-picking", whToken).statusCode());
        assertEquals(200, postJson("/api/v1/admin/orders/" + pickupId + "/ship", "{}", whToken).statusCode());
        HttpResponse<String> wrongType = postJson("/api/v1/admin/orders/" + pickupId + "/confirm-delivery",
                "{\"deliveryProofUrl\":\"oss://proof/x.jpg\"}", whToken);
        assertEquals(422, wrongType.statusCode(), wrongType.body());
        assertEquals("ORDER_422_002", parse(wrongType.body()).path("code").asText());
    }
}
