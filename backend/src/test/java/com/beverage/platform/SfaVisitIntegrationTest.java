package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 验收场景 1：SFA 0 元拜访打卡——
 * 500m 内 NORMAL + 后端时间水印（像素变化/原图与水印图双存）；超距无说明拒绝/有说明 PENDING_REVIEW 主管审批；
 * 非归属业务员 403 SFA_403_001；恶意非图片拒绝；同日同店幂等；MANUAL 降级标记 degraded_flag=1 且强制待审；
 * APP_ONLY 拒绝降级；门店首次坐标提报审核通过才锁定、不得覆盖已锁坐标。
 */
class SfaVisitIntegrationTest extends SfaInvoiceExportTestSupport {

    private static final long SALESMAN_ID = 9111L;
    private static final String SALESMAN_PHONE = "13900009111";
    private static final long OTHER_SALESMAN_ID = 9112L;
    private static final String OTHER_SALESMAN_PHONE = "13900009112";
    private static final long MANAGER_ID = 9113L;
    private static final String MANAGER_PHONE = "13900009113";
    private static final long STORE_ID = 9230L;

    private void seedSfaBase() {
        seedCreditBase();
        createUser(SALESMAN_ID, SALESMAN_PHONE, "拜访业务员", "330000", "SALESMAN");
        createUser(OTHER_SALESMAN_ID, OTHER_SALESMAN_PHONE, "其他业务员", "330000", "SALESMAN");
        createUser(MANAGER_ID, MANAGER_PHONE, "销售主管", null, "SALES_MANAGER");
        createStore(STORE_ID, "IT-拜访门店", 9681L, "APPROVED", "330000", "330100",
                SALESMAN_ID, LocalDateTime.now().minusDays(20), null);
    }

    private Map<String, String> checkInFields(long storeId, String lng, String lat) {
        Map<String, String> fields = new HashMap<>();
        fields.put("storeId", String.valueOf(storeId));
        fields.put("lng", lng);
        fields.put("lat", lat);
        fields.put("coordinateSource", "GPS");
        fields.put("clientType", "APP");
        return fields;
    }

    @Test
    void normalCheckInGeneratesWatermarkWithServerTimeAndIsIdempotentSameDay() throws Exception {
        seedSfaBase();
        String token = loginAndGetToken(SALESMAN_PHONE);
        byte[] original = makeImage("jpg", 320, 240, 0xAA5533);
        Map<String, String> fields = checkInFields(STORE_ID, "121.550300", "29.880200");
        fields.put("punchTime", "2000-01-01 00:00:00");

        LocalDateTime before = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).minusSeconds(2);
        HttpResponse<String> resp = postMultipart("/api/v1/sfa/visits/check-in", token, fields, "photo",
                "visit.jpg", "image/jpeg", original);
        assertEquals(200, resp.statusCode(), resp.body());
        JsonNode data = parse(resp.body()).path("data");
        LocalDateTime after = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).plusSeconds(2);
        long visitId = data.path("id").asLong();
        assertEquals("NORMAL", data.path("status").asText());
        assertEquals("gcj02", data.path("coordinateSystem").asText());
        assertEquals("GPS", data.path("coordinateSource").asText());
        assertEquals(0, data.path("degradedFlag").asInt());
        assertTrue(data.path("distanceM").asInt() >= 0 && data.path("distanceM").asInt() <= 500);
        assertEquals(500, data.path("thresholdM").asInt());
        assertEquals("visit:9111:9230:" + todayText(), data.path("idempotentKey").asText());
        String photoKey = data.path("photoUrl").asText();
        String originalKey = data.path("originalPhotoUrl").asText();
        assertTrue(photoKey.startsWith("sfa/visits/9111/9230/"));
        assertTrue(originalKey.startsWith("sfa/visits/9111/9230/"));
        assertTrue(photoKey.endsWith("watermarked.jpg"));

        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        LocalDateTime punchTime = LocalDateTime.parse(data.path("punchTime").asText(), fmt);
        LocalDateTime watermarkedAt = LocalDateTime.parse(data.path("watermarkedAt").asText(), fmt);
        assertTrue(!punchTime.isBefore(before) && !punchTime.isAfter(after),
                "punchTime 必须为后端服务器时间，忽略客户端时间: " + punchTime);
        assertEquals(punchTime, watermarkedAt);

        byte[] storedOriginal = objectStorage.getObject(originalKey);
        assertEquals(original.length, storedOriginal.length);
        byte[] storedWatermark = objectStorage.getObject(photoKey);
        assertTrue(storedWatermark.length > 0);
        BufferedImage wm = decodeImage(storedWatermark);
        assertEquals(320, wm.getWidth());
        assertEquals(240, wm.getHeight());
        BufferedImage orig = decodeImage(original);
        boolean changed = false;
        for (int y = 200; y < 240 && !changed; y += 4) {
            for (int x = 0; x < 320; x += 8) {
                if (orig.getRGB(x, y) != wm.getRGB(x, y)) {
                    changed = true;
                    break;
                }
            }
        }
        assertTrue(changed, "水印前后底部区域像素必须发生变化");

        // 同日同店重复打卡幂等：返回同一条记录、不重复落库
        fields.remove("punchTime");
        HttpResponse<String> replay = postMultipart("/api/v1/sfa/visits/check-in", token, fields, "photo",
                "visit.jpg", "image/jpeg", original);
        assertEquals(200, replay.statusCode(), replay.body());
        assertEquals(visitId, parse(replay.body()).path("data").path("id").asLong());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_visit_log WHERE salesman_id = 9111 AND store_id = 9230"));

        // 个人查询与看板
        HttpResponse<String> mine = get("/api/v1/sfa/visits/mine", token);
        assertEquals(200, mine.statusCode(), mine.body());
        assertEquals(1, parse(mine.body()).path("data").size());
        HttpResponse<String> dashboard = get("/api/v1/sfa/visits/dashboard", token);
        assertEquals(200, dashboard.statusCode(), dashboard.body());
        assertEquals(1, parse(dashboard.body()).path("data").path("storeCount").asInt());
        assertEquals(1, parse(dashboard.body()).path("data").path("monthVisitCount").asInt());
        assertEquals(0, parse(dashboard.body()).path("data").path("pendingReviewCount").asInt());
    }

    @Test
    void overDistanceRequiresReasonThenPendingReviewAndManagerAudit() throws Exception {
        seedSfaBase();
        String token = loginAndGetToken(SALESMAN_PHONE);
        String managerToken = loginAndGetToken(MANAGER_PHONE);
        byte[] original = makeImage("jpg", 300, 200, 0x224466);

        Map<String, String> noReason = checkInFields(STORE_ID, "121.600000", "29.930000");
        HttpResponse<String> rejected = postMultipart("/api/v1/sfa/visits/check-in", token, noReason, "photo",
                "far.jpg", "image/jpeg", original);
        assertEquals(400, rejected.statusCode(), rejected.body());
        assertEquals(0, count("SELECT COUNT(*) FROM biz_visit_log WHERE salesman_id = 9111"));

        Map<String, String> withReason = checkInFields(STORE_ID, "121.600000", "29.930000");
        withReason.put("abnormalReason", "门店定位漂移，已实际到店拜访");
        HttpResponse<String> pending = postMultipart("/api/v1/sfa/visits/check-in", token, withReason, "photo",
                "far.jpg", "image/jpeg", original);
        assertEquals(200, pending.statusCode(), pending.body());
        JsonNode data = parse(pending.body()).path("data");
        long visitId = data.path("id").asLong();
        assertEquals("PENDING_REVIEW", data.path("status").asText());
        assertTrue(data.path("distanceM").asInt() > 500);
        assertEquals("门店定位漂移，已实际到店拜访", data.path("abnormalReason").asText());

        HttpResponse<String> denied = get("/api/v1/admin/sfa/visits", token);
        assertEquals(403, denied.statusCode(), denied.body());
        HttpResponse<String> list = get("/api/v1/admin/sfa/visits?status=PENDING_REVIEW&salesmanId=9111",
                managerToken);
        assertEquals(200, list.statusCode(), list.body());
        assertEquals(1, parse(list.body()).path("data").size());

        HttpResponse<String> approved = postJson("/api/v1/admin/sfa/visits/" + visitId + "/audit",
                "{\"status\":\"APPROVED\",\"auditRemark\":\"已核实到店\"}", managerToken);
        assertEquals(200, approved.statusCode(), approved.body());
        JsonNode approvedData = parse(approved.body()).path("data");
        assertEquals("APPROVED", approvedData.path("status").asText());
        assertEquals(MANAGER_ID, approvedData.path("auditBy").asLong());
        assertEquals("已核实到店", approvedData.path("auditRemark").asText());
        assertNotNull(approvedData.path("auditTime").asText());

        // 相同目标状态幂等；已审批完成后再改状态被拒
        HttpResponse<String> replay = postJson("/api/v1/admin/sfa/visits/" + visitId + "/audit",
                "{\"status\":\"APPROVED\"}", managerToken);
        assertEquals(200, replay.statusCode(), replay.body());
        HttpResponse<String> conflict = postJson("/api/v1/admin/sfa/visits/" + visitId + "/audit",
                "{\"status\":\"REJECTED\",\"auditRemark\":\"反悔\"}", managerToken);
        assertEquals(409, conflict.statusCode(), conflict.body());
    }

    @Test
    void ownershipIdorMaliciousFilesAndRoleChecks() throws Exception {
        seedSfaBase();
        String ownerToken = loginAndGetToken(SALESMAN_PHONE);
        String otherToken = loginAndGetToken(OTHER_SALESMAN_PHONE);
        String storeOwnerToken = loginAndGetToken("13900009681");
        byte[] original = makeImage("png", 200, 160, 0x336699);

        HttpResponse<String> idor = postMultipart("/api/v1/sfa/visits/check-in", otherToken,
                checkInFields(STORE_ID, "121.550000", "29.880000"), "photo", "a.png", "image/png", original);
        assertEquals(403, idor.statusCode(), idor.body());
        assertEquals("SFA_403_001", parse(idor.body()).path("code").asText());
        HttpResponse<String> coordIdor = postJson("/api/v1/sfa/stores/" + STORE_ID + "/coordinate-submit",
                "{\"lng\":121.55,\"lat\":29.88}", otherToken);
        assertEquals(403, coordIdor.statusCode(), coordIdor.body());
        assertEquals("SFA_403_001", parse(coordIdor.body()).path("code").asText());

        HttpResponse<String> roleDenied = postMultipart("/api/v1/sfa/visits/check-in", storeOwnerToken,
                checkInFields(STORE_ID, "121.550000", "29.880000"), "photo", "a.png", "image/png", original);
        assertEquals(403, roleDenied.statusCode(), roleDenied.body());

        // 恶意 HTML 伪装 image/jpeg、SVG 均被拒绝
        byte[] html = "<html><script>alert(1)</script></html>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        HttpResponse<String> malicious = postMultipart("/api/v1/sfa/visits/check-in", ownerToken,
                checkInFields(STORE_ID, "121.550000", "29.880000"), "photo", "evil.jpg", "image/jpeg", html);
        assertEquals(400, malicious.statusCode(), malicious.body());
        assertEquals("COMMON_400_001", parse(malicious.body()).path("code").asText());
        HttpResponse<String> svg = postMultipart("/api/v1/sfa/visits/check-in", ownerToken,
                checkInFields(STORE_ID, "121.550000", "29.880000"), "photo", "x.svg", "image/svg+xml",
                "<svg onload=alert(1)></svg>".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(400, svg.statusCode(), svg.body());

        // 空/无文件 → SFA_422_002
        HttpResponse<String> noFile = postMultipart("/api/v1/sfa/visits/check-in", ownerToken,
                checkInFields(STORE_ID, "121.550000", "29.880000"), "photo", "a.jpg", "image/jpeg", new byte[0]);
        assertEquals(422, noFile.statusCode(), noFile.body());
        assertEquals("SFA_422_002", parse(noFile.body()).path("code").asText());
        assertEquals(0, count("SELECT COUNT(*) FROM biz_visit_log WHERE salesman_id = 9111"));
    }

    @Test
    void manualFallbackMarksDegradedPendingReviewAndAppOnlyOrGpsRejectsManual() throws Exception {
        seedSfaBase();
        String token = loginAndGetToken(SALESMAN_PHONE);
        byte[] original = makeImage("jpg", 240, 180, 0x886644);
        setSysConfig("sfa_mp_location_mode", "MANUAL_FALLBACK");

        Map<String, String> manualNoReason = checkInFields(STORE_ID, "121.550100", "29.880100");
        manualNoReason.put("coordinateSource", "MANUAL");
        manualNoReason.put("clientType", "MP_WEIXIN");
        HttpResponse<String> missingReason = postMultipart("/api/v1/sfa/visits/check-in", token, manualNoReason,
                "photo", "m.jpg", "image/jpeg", original);
        assertEquals(400, missingReason.statusCode(), missingReason.body());

        manualNoReason.put("abnormalReason", "小程序定位接口受限，手动选点并拍照");
        HttpResponse<String> degraded = postMultipart("/api/v1/sfa/visits/check-in", token, manualNoReason,
                "photo", "m.jpg", "image/jpeg", original);
        assertEquals(200, degraded.statusCode(), degraded.body());
        JsonNode data = parse(degraded.body()).path("data");
        assertEquals("PENDING_REVIEW", data.path("status").asText());
        assertEquals(1, data.path("degradedFlag").asInt());
        assertEquals("MANUAL", data.path("coordinateSource").asText());
        assertEquals(1, count("SELECT degraded_flag FROM biz_visit_log WHERE id = ?", data.path("id").asLong()));

        // APP_ONLY 模式拒绝小程序端手动降级打卡（即使同日同店已有记录也在模式校验处拒绝）
        setSysConfig("sfa_mp_location_mode", "APP_ONLY");
        HttpResponse<String> appOnlyRejected = postMultipart("/api/v1/sfa/visits/check-in", token, manualNoReason,
                "photo", "m.jpg", "image/jpeg", original);
        assertEquals(400, appOnlyRejected.statusCode(), appOnlyRejected.body());
        assertEquals("COMMON_400_001", parse(appOnlyRejected.body()).path("code").asText());

        // GPS 模式同样拒绝 MANUAL
        createStore(9231L, "IT-拜访门店2", 9681L, "APPROVED", "330000", "330100",
                SALESMAN_ID, LocalDateTime.now().minusDays(10), null);
        setSysConfig("sfa_mp_location_mode", "GPS");
        Map<String, String> gpsManual = checkInFields(9231L, "121.550200", "29.880200");
        gpsManual.put("coordinateSource", "MANUAL");
        gpsManual.put("abnormalReason", "手动选点");
        HttpResponse<String> gpsRejected = postMultipart("/api/v1/sfa/visits/check-in", token, gpsManual,
                "photo", "m.jpg", "image/jpeg", original);
        assertEquals(400, gpsRejected.statusCode(), gpsRejected.body());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_visit_log WHERE salesman_id = 9111"));
    }

    @Test
    void firstStoreCoordinateRequiresAuditApprovalAndCannotOverwriteLockedCoordinate() throws Exception {
        seedSfaBase();
        jdbcTemplate.update("UPDATE biz_store SET lng = NULL, lat = NULL WHERE id = ?", STORE_ID);
        String token = loginAndGetToken(SALESMAN_PHONE);
        String managerToken = loginAndGetToken(MANAGER_PHONE);
        byte[] original = makeImage("jpg", 260, 200, 0x447755);

        // 门店坐标为空且未提供首次坐标提报 → 422 SFA_422_001
        HttpResponse<String> missingStoreCoord = postMultipart("/api/v1/sfa/visits/check-in", token,
                checkInFields(STORE_ID, "121.560000", "29.890000"), "photo", "c.jpg", "image/jpeg", original);
        assertEquals(422, missingStoreCoord.statusCode(), missingStoreCoord.body());
        assertEquals("SFA_422_001", parse(missingStoreCoord.body()).path("code").asText());

        // 首次拜访同时提报门店坐标：坐标仅 PENDING 不落门店，拜访强制 PENDING_REVIEW
        Map<String, String> fields = checkInFields(STORE_ID, "121.560000", "29.890000");
        fields.put("storeLng", "121.560000");
        fields.put("storeLat", "29.890000");
        HttpResponse<String> checkIn = postMultipart("/api/v1/sfa/visits/check-in", token, fields, "photo",
                "c.jpg", "image/jpeg", original);
        assertEquals(200, checkIn.statusCode(), checkIn.body());
        JsonNode visitData = parse(checkIn.body()).path("data");
        assertEquals("PENDING_REVIEW", visitData.path("status").asText());
        assertEquals(0, visitData.path("distanceM").asInt());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_visit_log WHERE id = ? AND abnormal_remark LIKE '%门店首次坐标待审核%'",
                visitData.path("id").asLong()));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_store WHERE id = ? AND lng IS NULL AND lat IS NULL", STORE_ID));
        assertEquals(1, count("SELECT COUNT(*) FROM biz_store_coordinate_submit WHERE store_id = ? AND status = 'PENDING'",
                STORE_ID));

        // 再提报不同候选坐标（同一门店仍待审），审批通过 A 后 B 自动 REJECTED，且已锁坐标不得被覆盖
        HttpResponse<String> submitB = postJson("/api/v1/sfa/stores/" + STORE_ID + "/coordinate-submit",
                "{\"lng\":121.570000,\"lat\":29.900000}", token);
        assertEquals(200, submitB.statusCode(), submitB.body());
        long idB = parse(submitB.body()).path("data").path("id").asLong();
        assertEquals(2, count("SELECT COUNT(*) FROM biz_store_coordinate_submit WHERE store_id = ? AND status = 'PENDING'",
                STORE_ID));
        HttpResponse<String> listPending = get("/api/v1/admin/sfa/store-coordinates?status=PENDING&storeId=" + STORE_ID,
                managerToken);
        assertEquals(200, listPending.statusCode(), listPending.body());
        assertEquals(2, parse(listPending.body()).path("data").size());
        long idA = 0;
        for (JsonNode n : parse(listPending.body()).path("data")) {
            if (n.path("id").asLong() != idB) {
                idA = n.path("id").asLong();
            }
        }
        HttpResponse<String> approveA = postJson("/api/v1/admin/sfa/store-coordinates/" + idA + "/approve", "{}",
                managerToken);
        assertEquals(200, approveA.statusCode(), approveA.body());
        assertEquals("APPROVED", parse(approveA.body()).path("data").path("status").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_store WHERE id = ? AND lng = 121.560000 AND lat = 29.890000",
                STORE_ID));
        assertEquals("REJECTED", jdbcTemplate.queryForObject(
                "SELECT status FROM biz_store_coordinate_submit WHERE id = ?", String.class, idB));

        HttpResponse<String> approveB = postJson("/api/v1/admin/sfa/store-coordinates/" + idB + "/approve", "{}",
                managerToken);
        assertEquals(409, approveB.statusCode(), approveB.body());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_store WHERE id = ? AND lng = 121.560000 AND lat = 29.890000",
                STORE_ID));

        HttpResponse<String> overwrite = postJson("/api/v1/sfa/stores/" + STORE_ID + "/coordinate-submit",
                "{\"lng\":121.580000,\"lat\":29.910000}", token);
        assertEquals(409, overwrite.statusCode(), overwrite.body());
        assertEquals("COMMON_409_001", parse(overwrite.body()).path("code").asText());
        assertEquals(1, count("SELECT COUNT(*) FROM biz_store WHERE id = ? AND lng = 121.560000 AND lat = 29.890000",
                STORE_ID));
    }
}
