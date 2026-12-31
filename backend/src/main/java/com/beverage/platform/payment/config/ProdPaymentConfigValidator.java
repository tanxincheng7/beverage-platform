package com.beverage.platform.payment.config;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Locale;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * prod Profile 启动期强校验（M4 红队 MAJOR）：任一关键配置不合规直接抛 IllegalStateException 阻止启动。
 * 报错信息只包含字段名与原因，严禁输出任何密钥值或片段。
 */
@Component
@Profile("prod")
public class ProdPaymentConfigValidator implements InitializingBean {

    private static final String WECHAT_OFFICIAL_BASE_URL = "https://api.mch.weixin.qq.com";
    private static final String TEST_PLATFORM_SERIAL = "PUB_KEY_ID_TEST0001";
    private static final String TEST_MCHID = "1900000001";
    private static final String TEST_MERCHANT_SERIAL = "TESTMCHSERIAL001";
    private static final String TEST_WECHAT_APP_ID = "wx0000000000000001";
    private static final String TEST_WECHAT_APP_APP_ID = "wx0000000000000002";
    private static final String TEST_ALIPAY_APP_ID = "2021000000000001";
    private static final int MIN_RSA_MODULUS_BITS = 2048;

    private final PaymentProperties paymentProperties;
    private final WechatPayProperties wechatPayProperties;
    private final AlipayProperties alipayProperties;

    public ProdPaymentConfigValidator(PaymentProperties paymentProperties,
                                      WechatPayProperties wechatPayProperties,
                                      AlipayProperties alipayProperties) {
        this.paymentProperties = paymentProperties;
        this.wechatPayProperties = wechatPayProperties;
        this.alipayProperties = alipayProperties;
    }

    @Override
    public void afterPropertiesSet() {
        validate(paymentProperties, wechatPayProperties, alipayProperties);
    }

    /** 纯校验方法（便于单元测试逐项构造违规配置） */
    public static void validate(PaymentProperties pay, WechatPayProperties wechat, AlipayProperties alipay) {
        if (pay == null || pay.getMock() == null || pay.getMock().isEnabled()) {
            throw new IllegalStateException("prod 环境禁止启用 pay.mock.enabled（MockPayGateway 仅限 dev/test）");
        }
        if (wechat == null) {
            throw new IllegalStateException("prod 环境缺少 wechat.pay 配置");
        }
        if (!"REAL".equals(trim(wechat.getMode()))) {
            throw new IllegalStateException("prod 环境 wechat.pay.mode 必须为 REAL");
        }
        String baseUrl = trim(wechat.getBaseUrl());
        if (!(baseUrl.equals(WECHAT_OFFICIAL_BASE_URL) || baseUrl.startsWith(WECHAT_OFFICIAL_BASE_URL + "/"))) {
            throw new IllegalStateException("prod 环境 wechat.pay.base-url 必须为微信支付官方地址");
        }
        requirePublicHttpsUrl(wechat.getNotifyUrl(), "wechat.pay.notify-url");
        requirePublicHttpsUrl(wechat.getRefundNotifyUrl(), "wechat.pay.refund-notify-url");
        String apiV3Key = wechat.getApiV3Key();
        if (apiV3Key == null || apiV3Key.getBytes(StandardCharsets.UTF_8).length != 32) {
            throw new IllegalStateException("prod 环境 wechat.pay.api-v3-key 必须为 32 字节");
        }
        String lowerKey = apiV3Key.toLowerCase(Locale.ROOT);
        if (lowerKey.contains("test") || lowerKey.contains("mock") || lowerKey.contains("placeholder")) {
            throw new IllegalStateException("prod 环境 wechat.pay.api-v3-key 不得包含测试/占位特征");
        }
        requireNonBlank(wechat.getMchid(), "wechat.pay.mchid");
        if (TEST_MCHID.equals(wechat.getMchid().trim())) {
            throw new IllegalStateException("prod 环境 wechat.pay.mchid 不得使用默认测试占位值");
        }
        requireNonBlank(wechat.getAppId(), "wechat.pay.app-id");
        if (TEST_WECHAT_APP_ID.equals(wechat.getAppId().trim())) {
            throw new IllegalStateException("prod 环境 wechat.pay.app-id 不得使用默认测试占位值");
        }
        requireNonBlank(wechat.getAppAppId(), "wechat.pay.app-app-id");
        if (TEST_WECHAT_APP_APP_ID.equals(wechat.getAppAppId().trim())) {
            throw new IllegalStateException("prod 环境 wechat.pay.app-app-id 不得使用默认测试占位值");
        }
        requireNonBlank(wechat.getMerchantSerialNo(), "wechat.pay.merchant-serial-no");
        if (TEST_MERCHANT_SERIAL.equals(wechat.getMerchantSerialNo().trim())) {
            throw new IllegalStateException("prod 环境 wechat.pay.merchant-serial-no 不得使用默认测试占位值");
        }
        requireNonBlank(wechat.getPlatformSerialNo(), "wechat.pay.platform-serial-no");
        String platformSerial = wechat.getPlatformSerialNo().trim();
        if (TEST_PLATFORM_SERIAL.equals(platformSerial)
                || platformSerial.toUpperCase(Locale.ROOT).contains("TEST")) {
            throw new IllegalStateException("prod 环境 wechat.pay.platform-serial-no 不得使用测试占位值");
        }
        requireNonBlank(wechat.getMerchantPrivateKey(), "wechat.pay.merchant-private-key");
        requireNonBlank(wechat.getPlatformPublicKey(), "wechat.pay.platform-public-key");
        // 真实解析 RSA 密钥并校验模长（>= 2048 位）
        PrivateKey merchantPrivateKey = parseRsaPrivateKey(wechat.getMerchantPrivateKey(),
                "wechat.pay.merchant-private-key");
        PublicKey merchantPlatformPublicKey = parseRsaPublicKey(wechat.getPlatformPublicKey(),
                "wechat.pay.platform-public-key");
        // 商户私钥必须为含公钥指数的完整 RSA CRT 私钥，才能可靠推导公钥做误配校验
        if (!(merchantPrivateKey instanceof RSAPrivateCrtKey crtKey)) {
            throw new IllegalStateException(
                    "prod 环境 wechat.pay.merchant-private-key 必须为完整 RSA CRT 私钥");
        }
        // 证书/密钥不得误配：平台公钥不得等于商户私钥推导出的公钥
        if (merchantPlatformPublicKey instanceof RSAPublicKey platformPub
                && crtKey.getModulus().equals(platformPub.getModulus())
                && crtKey.getPublicExponent().equals(platformPub.getPublicExponent())) {
            throw new IllegalStateException(
                    "prod 环境 wechat.pay.platform-public-key 不得与商户私钥推导出的公钥相同");
        }

        if (alipay == null) {
            throw new IllegalStateException("prod 环境缺少 alipay 配置");
        }
        String gatewayUrl = trim(alipay.getGatewayUrl());
        requireNonBlank(gatewayUrl, "alipay.gateway-url");
        if (!gatewayUrl.startsWith("https://")) {
            throw new IllegalStateException("prod 环境 alipay.gateway-url 必须使用 https");
        }
        String gatewayLower = gatewayUrl.toLowerCase(Locale.ROOT);
        if (gatewayLower.contains("sandbox") || gatewayLower.contains("alipaydev")) {
            throw new IllegalStateException("prod 环境 alipay.gateway-url 不得使用沙箱/仿真网关");
        }
        requireNonBlank(alipay.getAppId(), "alipay.app-id");
        if (TEST_ALIPAY_APP_ID.equals(alipay.getAppId().trim())) {
            throw new IllegalStateException("prod 环境 alipay.app-id 不得使用默认测试占位值");
        }
        requireNonBlank(alipay.getMerchantPrivateKey(), "alipay.merchant-private-key");
        requireNonBlank(alipay.getAlipayPublicKey(), "alipay.alipay-public-key");
        parseRsaPrivateKey(alipay.getMerchantPrivateKey(), "alipay.merchant-private-key");
        parseRsaPublicKey(alipay.getAlipayPublicKey(), "alipay.alipay-public-key");
    }

    /** 真实解析 PKCS#8 RSA 私钥（去 PEM 头尾与空白），并校验模长 >= 2048 位；报错仅含字段名 */
    private static PrivateKey parseRsaPrivateKey(String text, String field) {
        try {
            byte[] der = Base64.getDecoder().decode(stripPem(text));
            PrivateKey key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
            requireMinModulus(key, field);
            return key;
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("prod 环境 " + field + " 无法解析为合法 RSA 私钥");
        }
    }

    /** 真实解析 X.509 RSA 公钥（去 PEM 头尾与空白），并校验模长 >= 2048 位；报错仅含字段名 */
    private static PublicKey parseRsaPublicKey(String text, String field) {
        try {
            byte[] der = Base64.getDecoder().decode(stripPem(text));
            PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
            requireMinModulus(key, field);
            return key;
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("prod 环境 " + field + " 无法解析为合法 RSA 公钥");
        }
    }

    private static void requireMinModulus(java.security.Key key, String field) {
        if (!(key instanceof java.security.interfaces.RSAKey rsaKey)
                || rsaKey.getModulus().bitLength() < MIN_RSA_MODULUS_BITS) {
            throw new IllegalStateException("prod 环境 " + field + " RSA 密钥模长不足 2048 位");
        }
    }

    private static String stripPem(String text) {
        if (text == null) {
            return "";
        }
        return text.replaceAll("-----[A-Z0-9 ]+-----", "").replaceAll("\\s", "");
    }

    private static void requireNonBlank(String value, String field) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalStateException("prod 环境 " + field + " 不能为空");
        }
    }

    private static void requirePublicHttpsUrl(String value, String field) {
        String url = trim(value);
        if (url.isEmpty()) {
            throw new IllegalStateException("prod 环境 " + field + " 不能为空");
        }
        if (!url.startsWith("https://")) {
            throw new IllegalStateException("prod 环境 " + field + " 必须使用 https");
        }
        String lower = url.toLowerCase(Locale.ROOT);
        if (lower.contains("localhost") || lower.contains("127.0.0.1")) {
            throw new IllegalStateException("prod 环境 " + field + " 不得指向 localhost/回环地址");
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("prod 环境 " + field + " URL 不合法");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalStateException("prod 环境 " + field + " URL 缺少主机名");
        }
        String h = host.toLowerCase(Locale.ROOT);
        if (h.equals("localhost") || h.startsWith("127.") || h.equals("0.0.0.0") || h.equals("::1")
                || h.equals("[::1]") || h.startsWith("10.") || h.startsWith("192.168.")
                || h.startsWith("169.254.") || isPrivate172(h)) {
            throw new IllegalStateException("prod 环境 " + field + " 不得指向 localhost 或内网私有地址");
        }
    }

    private static boolean isPrivate172(String host) {
        if (!host.startsWith("172.")) {
            return false;
        }
        String[] parts = host.split("\\.");
        if (parts.length < 2) {
            return false;
        }
        try {
            int second = Integer.parseInt(parts[1]);
            return second >= 16 && second <= 31;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
