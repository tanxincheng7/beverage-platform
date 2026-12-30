package com.beverage.platform.testsupport;

import java.math.BigInteger;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.test.context.DynamicPropertyRegistry;

import com.beverage.platform.payment.support.PaymentCrypto;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.http.Request;
import com.github.tomakehurst.wiremock.matching.MatchResult;

import tools.jackson.databind.json.JsonMapper;

/**
 * 支付协议测试环境（仅测试 classpath）：
 * - RSA 密钥对（商户/平台/支付宝）全部在测试进程启动时通过 KeyPairGenerator 内存动态生成，绝不落盘/入库；
 * - 32 字节 APIv3Key 同样在测试进程内通过 SecureRandom 动态生成（不硬编码、不落盘）；
 * - 单例 WireMock 服务在 Spring 上下文创建前启动，所有集成测试共享同一 Spring 上下文与同一 WireMock 端口；
 * - 提供微信 APIv3 真签名/真 AES-256-GCM 加密与支付宝 RSA2 签名辅助，测试绝不绕过加解密。
 */
public final class PaymentTestEnvironment {

    public static final String MCHID = "1900000001";
    public static final String APP_ID = "wx0000000000000001";
    public static final String APP_APP_ID = "wx0000000000000002";
    public static final String MERCHANT_SERIAL = "TESTMCHSERIAL001";
    public static final String PLATFORM_SERIAL = "PUB_KEY_ID_TEST0001";
    public static final String ALIPAY_APP_ID = "2021000000000001";
    public static final String ALIPAY_GATEWAY_PATH = "/gateway.do";

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final SecureRandom RANDOM = new SecureRandom();

    /** 32 字节测试 APIv3Key：测试进程内 SecureRandom 动态生成（AES-256-GCM 加解密两侧共用同一值） */
    public static final String API_V3_KEY = generateApiV3Key();

    public static final KeyPair MERCHANT_KEY_PAIR = generateKeyPair();
    public static final KeyPair PLATFORM_KEY_PAIR = generateKeyPair();
    public static final KeyPair ALIPAY_MERCHANT_KEY_PAIR = generateKeyPair();
    public static final KeyPair ALIPAY_PLATFORM_KEY_PAIR = generateKeyPair();
    private static final WireMockServer WIREMOCK;

    static {
        WIREMOCK = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        WIREMOCK.start();
        Runtime.getRuntime().addShutdownHook(new Thread(WIREMOCK::stop));
    }

    private PaymentTestEnvironment() {
    }

    private static String generateApiV3Key() {
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        StringBuilder sb = new StringBuilder(32);
        for (int i = 0; i < 32; i++) {
            sb.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    private static KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048, RANDOM);
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException("test RSA keypair generation failed", e);
        }
    }

    /** 在 BaseIntegrationTest 的 @DynamicPropertySource 中注册支付协议测试配置 */
    public static void register(DynamicPropertyRegistry registry) {
        registry.add("pay.mock.enabled", () -> "false");
        registry.add("wechat.pay.mode", () -> "MOCK");
        registry.add("wechat.pay.base-url", PaymentTestEnvironment::wireMockBaseUrl);
        registry.add("wechat.pay.mchid", () -> MCHID);
        registry.add("wechat.pay.app-id", () -> APP_ID);
        registry.add("wechat.pay.app-app-id", () -> APP_APP_ID);
        registry.add("wechat.pay.merchant-serial-no", () -> MERCHANT_SERIAL);
        registry.add("wechat.pay.platform-serial-no", () -> PLATFORM_SERIAL);
        registry.add("wechat.pay.merchant-private-key",
                () -> base64PrivateKey(MERCHANT_KEY_PAIR.getPrivate()));
        registry.add("wechat.pay.platform-public-key",
                () -> base64PublicKey(PLATFORM_KEY_PAIR.getPublic()));
        registry.add("wechat.pay.api-v3-key", () -> API_V3_KEY);
        registry.add("wechat.pay.notify-url", () -> "http://127.0.0.1/api/v1/payments/notify/wechat");
        registry.add("wechat.pay.refund-notify-url", () -> "http://127.0.0.1/api/v1/payments/notify/wechat/refund");
        registry.add("alipay.app-id", () -> ALIPAY_APP_ID);
        registry.add("alipay.gateway-url", () -> wireMockBaseUrl() + ALIPAY_GATEWAY_PATH);
        registry.add("alipay.notify-url", () -> "http://127.0.0.1/api/v1/payments/notify/alipay");
        registry.add("alipay.merchant-private-key",
                () -> base64PrivateKey(ALIPAY_MERCHANT_KEY_PAIR.getPrivate()));
        registry.add("alipay.alipay-public-key",
                () -> base64PublicKey(ALIPAY_PLATFORM_KEY_PAIR.getPublic()));
    }

    public static WireMockServer wireMock() {
        return WIREMOCK;
    }

    public static String wireMockBaseUrl() {
        return WIREMOCK.baseUrl();
    }

    public static void resetWireMock() {
        WIREMOCK.resetAll();
    }

    public static String base64PrivateKey(PrivateKey key) {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }

    public static String base64PublicKey(PublicKey key) {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }

    public static String rsaSign(PrivateKey key, String content) {
        try {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(key);
            signature.update(content.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(signature.sign());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static boolean rsaVerify(PublicKey key, String content, String signatureBase64) {
        try {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initVerify(key);
            signature.update(content.getBytes(StandardCharsets.UTF_8));
            return signature.verify(Base64.getDecoder().decode(signatureBase64));
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------- 微信 APIv3 辅助 -------------------------

    /** 构造平台签名的微信应答头（当前时间戳） */
    public static Map<String, String> wechatResponseHeaders(String body) {
        return wechatResponseHeaders(body, java.time.Instant.now().getEpochSecond());
    }

    public static Map<String, String> wechatResponseHeaders(String body, long timestamp) {
        String ts = String.valueOf(timestamp);
        String nonce = PaymentCrypto.randomNonce(16);
        String message = ts + "\n" + nonce + "\n" + body + "\n";
        String sig = rsaSign(PLATFORM_KEY_PAIR.getPrivate(), message);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Wechatpay-Timestamp", ts);
        headers.put("Wechatpay-Nonce", nonce);
        headers.put("Wechatpay-Signature", sig);
        headers.put("Wechatpay-Serial", PLATFORM_SERIAL);
        return headers;
    }

    /** 构造平台签名的微信回调请求头（可指定时间戳用于防重放测试） */
    public static Map<String, String> wechatCallbackHeaders(String body, long timestamp) {
        return wechatResponseHeaders(body, timestamp);
    }

    /** WireMock 应答：带平台真实签名的 JSON 响应 */
    public static ResponseDefinitionBuilder signedResponse(String body, int status) {
        ResponseDefinitionBuilder builder = WireMock.aResponse()
                .withStatus(status)
                .withHeader("Content-Type", "application/json")
                .withBody(body);
        wechatResponseHeaders(body).forEach(builder::withHeader);
        return builder;
    }

    /** 校验商户请求 Authorization 签名（WireMock 桩内使用：method\nurl\ntimestamp\nnonce\nbody\n） */
    public static boolean verifyMerchantAuthorization(Request request) {
        String authorization = request.getHeader("Authorization");
        if (authorization == null || !authorization.startsWith("WECHATPAY2-SHA256-RSA2048 ")) {
            return false;
        }
        Map<String, String> parts = new HashMap<>();
        Matcher matcher = Pattern.compile("(\\w+)=\"([^\"]*)\"").matcher(authorization);
        while (matcher.find()) {
            parts.put(matcher.group(1), matcher.group(2));
        }
        if (!MCHID.equals(parts.get("mchid")) || !MERCHANT_SERIAL.equals(parts.get("serial_no"))) {
            return false;
        }
        String timestamp = parts.get("timestamp");
        String nonce = parts.get("nonce_str");
        String signature = parts.get("signature");
        if (timestamp == null || nonce == null || signature == null) {
            return false;
        }
        String message = request.getMethod().value() + "\n" + request.getUrl() + "\n" + timestamp + "\n"
                + nonce + "\n" + request.getBodyAsString() + "\n";
        return rsaVerify(MERCHANT_KEY_PAIR.getPublic(), message, signature);
    }

    /** 注册 POST 桩：强制校验商户 Authorization 签名，返回平台签名的响应 */
    public static void stubWechatPost(String urlPath, int status, String responseBody) {
        WIREMOCK.stubFor(WireMock.post(WireMock.urlPathEqualTo(urlPath))
                .andMatching(request -> MatchResult.of(verifyMerchantAuthorization(request)))
                .willReturn(signedResponse(responseBody, status)));
    }

    /** 注册 POST 桩：使用自定义应答签名头（用于篡改签名/过期时间戳等负向测试） */
    public static void stubWechatPostWithHeaders(String urlPath, int status, String responseBody,
                                                 Map<String, String> headers) {
        WIREMOCK.stubFor(WireMock.post(WireMock.urlPathEqualTo(urlPath))
                .andMatching(request -> MatchResult.of(verifyMerchantAuthorization(request)))
                .willReturn(WireMock.aResponse()
                        .withStatus(status)
                        .withHeader("Content-Type", "application/json")
                        .withHeader("Wechatpay-Timestamp", headers.get("Wechatpay-Timestamp"))
                        .withHeader("Wechatpay-Nonce", headers.get("Wechatpay-Nonce"))
                        .withHeader("Wechatpay-Signature", headers.get("Wechatpay-Signature"))
                        .withHeader("Wechatpay-Serial", headers.get("Wechatpay-Serial"))
                        .withBody(responseBody)));
    }

    /** 注册 GET 桩：强制校验商户 Authorization 签名，返回平台签名的响应 */
    public static void stubWechatGet(String urlPath, int status, String responseBody) {
        WIREMOCK.stubFor(WireMock.get(WireMock.urlPathEqualTo(urlPath))
                .andMatching(request -> MatchResult.of(verifyMerchantAuthorization(request)))
                .willReturn(signedResponse(responseBody, status)));
    }

    public static String aesGcmEncrypt(String nonce, String aad, String plaintext) {
        try {
            byte[] keyBytes = API_V3_KEY.getBytes(StandardCharsets.UTF_8);
            byte[] nonceBytes = nonce.getBytes(StandardCharsets.UTF_8);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keyBytes, "AES"),
                    new GCMParameterSpec(128, nonceBytes));
            if (aad != null && !aad.isEmpty()) {
                cipher.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
            }
            return Base64.getEncoder().encodeToString(cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 构造微信加密回调信封：resource.{ciphertext, associated_data, nonce(12 ASCII 原文)} */
    public static String encryptWechatEnvelope(String eventType, String aad, String resourceJson, String nonce12) {
        Map<String, Object> resource = new LinkedHashMap<>();
        resource.put("original_type", "transaction");
        resource.put("algorithm", "AEAD_AES_256_GCM");
        resource.put("ciphertext", aesGcmEncrypt(nonce12, aad, resourceJson));
        resource.put("associated_data", aad);
        resource.put("nonce", nonce12);
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("id", "EV-" + Math.abs(RANDOM.nextLong()));
        envelope.put("create_time", "2026-12-30T10:00:00+08:00");
        envelope.put("resource_type", "encrypt-resource");
        envelope.put("event_type", eventType);
        envelope.put("summary", "支付成功");
        envelope.put("resource", resource);
        return JSON.writeValueAsString(envelope);
    }

    public static String wechatPaymentResourceJson(String outTradeNo, String transactionId, long totalCents) {
        Map<String, Object> amount = new LinkedHashMap<>();
        amount.put("total", totalCents);
        amount.put("payer_total", totalCents);
        amount.put("currency", "CNY");
        amount.put("payer_currency", "CNY");
        Map<String, Object> payer = new LinkedHashMap<>();
        payer.put("openid", "o_test_openid");
        Map<String, Object> resource = new LinkedHashMap<>();
        resource.put("mchid", MCHID);
        resource.put("appid", APP_ID);
        resource.put("out_trade_no", outTradeNo);
        resource.put("transaction_id", transactionId);
        resource.put("trade_type", "JSAPI");
        resource.put("trade_state", "SUCCESS");
        resource.put("trade_state_desc", "支付成功");
        resource.put("success_time", "2026-12-30T17:00:00+08:00");
        resource.put("payer", payer);
        resource.put("amount", amount);
        return JSON.writeValueAsString(resource);
    }

    public static String wechatRefundResourceJson(String outTradeNo, String transactionId, String outRefundNo,
                                                  String refundId, String refundStatus, long totalCents,
                                                  long refundCents) {
        Map<String, Object> amount = new LinkedHashMap<>();
        amount.put("total", totalCents);
        amount.put("refund", refundCents);
        amount.put("payer_total", totalCents);
        amount.put("payer_refund", refundCents);
        Map<String, Object> resource = new LinkedHashMap<>();
        resource.put("mchid", MCHID);
        resource.put("out_trade_no", outTradeNo);
        resource.put("transaction_id", transactionId);
        resource.put("out_refund_no", outRefundNo);
        resource.put("refund_id", refundId);
        resource.put("refund_status", refundStatus);
        resource.put("success_time", "2026-12-30T18:00:00+08:00");
        resource.put("amount", amount);
        return JSON.writeValueAsString(resource);
    }

    // ------------------------- 支付宝 RSA2 辅助 -------------------------

    /** 支付宝待签串：剔除 sign / sign_type 与空值，按 key ASCII 升序 k=v 以 & 连接 */
    public static String alipaySignContent(Map<String, String> params) {
        return new TreeMap<>(params).entrySet().stream()
                .filter(e -> !"sign".equals(e.getKey()) && !"sign_type".equals(e.getKey()))
                .filter(e -> e.getValue() != null && !e.getValue().isEmpty())
                .map(e -> e.getKey() + "=" + e.getValue())
                .collect(Collectors.joining("&"));
    }

    /** 用支付宝平台私钥对回调参数做 RSA2 签名（模拟支付宝侧） */
    public static String signAlipayNotify(Map<String, String> params) {
        return rsaSign(ALIPAY_PLATFORM_KEY_PAIR.getPrivate(), alipaySignContent(params));
    }

    /** 构造支付宝 TRADE_SUCCESS 通知参数（含正确 sign） */
    public static Map<String, String> alipayNotifyParams(String outTradeNo, String tradeNo, String totalAmount) {
        Map<String, String> params = new TreeMap<>();
        params.put("app_id", ALIPAY_APP_ID);
        params.put("out_trade_no", outTradeNo);
        params.put("trade_no", tradeNo);
        params.put("trade_status", "TRADE_SUCCESS");
        params.put("total_amount", totalAmount);
        params.put("charset", "UTF-8");
        params.put("sign_type", "RSA2");
        params.put("sign", signAlipayNotify(params));
        return params;
    }

    public static String formEncode(Map<String, String> params) {
        return new TreeMap<>(params).entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(e.getValue() == null ? "" : e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    public static String randomNonce(int length) {
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) {
            sb.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    /** 仅用于构造异常/边界测试数据 */
    public static String randomDigits(int length) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) {
            sb.append(RANDOM.nextInt(10));
        }
        return new BigInteger("1" + sb).toString().substring(0, length);
    }
}
