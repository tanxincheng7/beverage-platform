package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.RSAPrivateKeySpec;
import java.util.Base64;

import org.junit.jupiter.api.Test;

import com.beverage.platform.payment.config.AlipayProperties;
import com.beverage.platform.payment.config.PaymentProperties;
import com.beverage.platform.payment.config.ProdPaymentConfigValidator;
import com.beverage.platform.payment.config.WechatPayProperties;

/**
 * M4 红队 MAJOR：prod Profile 启动期支付配置强校验——
 * 动态生成真实 RSA 密钥（2048/1024）验证解析、模长、商户/平台密钥误配，占位值黑名单、
 * refund-notify-url 公网 https、异常信息不泄露任何密钥文本。
 */
class ProdPaymentConfigValidatorTest {

    private static final KeyPair MERCHANT = generateKeyPair(2048);
    private static final KeyPair PLATFORM = generateKeyPair(2048);
    private static final KeyPair ALIPAY_MERCHANT = generateKeyPair(2048);
    private static final KeyPair ALIPAY_PLATFORM = generateKeyPair(2048);
    private static final KeyPair WEAK_1024 = generateKeyPair(1024);
    private static final String VALID_API_V3_KEY = "abcdefghijklmnopqrstuvwxyz012345";

    private static KeyPair generateKeyPair(int bits) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(bits);
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException("test RSA key generation failed", e);
        }
    }

    private static String b64Private(PrivateKey key) {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }

    private static String b64Public(PublicKey key) {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }

    private static String pem(String type, String base64) {
        StringBuilder sb = new StringBuilder("-----BEGIN ").append(type).append("-----\r\n");
        for (int i = 0; i < base64.length(); i += 64) {
            sb.append(base64, i, Math.min(base64.length(), i + 64)).append("\r\n");
        }
        sb.append("-----END ").append(type).append("-----\r\n");
        return sb.toString();
    }

    private static String key32(String prefix) {
        return prefix + "0".repeat(32 - prefix.length());
    }

    private static PaymentProperties validPay() {
        PaymentProperties p = new PaymentProperties();
        p.getMock().setEnabled(false);
        return p;
    }

    private static WechatPayProperties validWechat() {
        WechatPayProperties w = new WechatPayProperties();
        w.setMode("REAL");
        w.setBaseUrl("https://api.mch.weixin.qq.com");
        w.setMchid("PROD-MCH-001");
        w.setAppId("wxprod000000000001");
        w.setAppAppId("wxprod000000000002");
        w.setMerchantSerialNo("PROD-SERIAL-001");
        w.setPlatformSerialNo("PUB_KEY_ID_PROD0001");
        w.setMerchantPrivateKey(b64Private(MERCHANT.getPrivate()));
        w.setPlatformPublicKey(b64Public(PLATFORM.getPublic()));
        w.setApiV3Key(VALID_API_V3_KEY);
        w.setNotifyUrl("https://pay.example.com/api/v1/payments/notify/wechat");
        w.setRefundNotifyUrl("https://pay.example.com/api/v1/payments/notify/wechat/refund");
        return w;
    }

    private static AlipayProperties validAlipay() {
        AlipayProperties a = new AlipayProperties();
        a.setAppId("2021000000000099");
        a.setGatewayUrl("https://openapi.alipay.com/gateway.do");
        a.setNotifyUrl("https://pay.example.com/api/v1/payments/notify/alipay");
        a.setMerchantPrivateKey(b64Private(ALIPAY_MERCHANT.getPrivate()));
        a.setAlipayPublicKey(b64Public(ALIPAY_PLATFORM.getPublic()));
        return a;
    }

    private static void assertRejected(PaymentProperties pay, WechatPayProperties w, AlipayProperties a,
                                       String expectedFragment) {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> ProdPaymentConfigValidator.validate(pay, w, a));
        assertTrue(ex.getMessage().contains(expectedFragment), "unexpected message: " + ex.getMessage());
    }

    @Test
    void validProdConfigPassesIncludingPemHeadersAndWhitespace() {
        assertDoesNotThrow(() -> ProdPaymentConfigValidator.validate(validPay(), validWechat(), validAlipay()));
        WechatPayProperties w = validWechat();
        w.setBaseUrl("https://api.mch.weixin.qq.com/v3");
        w.setMerchantPrivateKey(pem("PRIVATE KEY", b64Private(MERCHANT.getPrivate())));
        w.setPlatformPublicKey(pem("PUBLIC KEY", b64Public(PLATFORM.getPublic())));
        AlipayProperties a = validAlipay();
        a.setMerchantPrivateKey(pem("PRIVATE KEY", b64Private(ALIPAY_MERCHANT.getPrivate())));
        a.setAlipayPublicKey(pem("PUBLIC KEY", b64Public(ALIPAY_PLATFORM.getPublic())));
        assertDoesNotThrow(() -> ProdPaymentConfigValidator.validate(validPay(), w, a));
    }

    @Test
    void mockAndWechatModeBaseUrlAreStrictlyChecked() {
        PaymentProperties pay = validPay();
        pay.getMock().setEnabled(true);
        assertRejected(pay, validWechat(), validAlipay(), "pay.mock.enabled");

        WechatPayProperties mockMode = validWechat();
        mockMode.setMode("MOCK");
        assertRejected(validPay(), mockMode, validAlipay(), "wechat.pay.mode");

        for (String badBase : new String[] {"http://api.mch.weixin.qq.com", "https://api.mch.weixin.qq.com.evil.com",
                "https://127.0.0.1:8089", "http://127.0.0.1:8089"}) {
            WechatPayProperties w = validWechat();
            w.setBaseUrl(badBase);
            assertRejected(validPay(), w, validAlipay(), "wechat.pay.base-url");
        }
    }

    @Test
    void notifyAndRefundNotifyUrlsRejectNonHttpsAndPrivateHosts() {
        for (String bad : new String[] {
                "http://pay.example.com/notify",
                "https://localhost/notify",
                "https://127.0.0.1/notify",
                "https://10.1.2.3/notify",
                "https://192.168.1.10/notify",
                "https://172.16.0.5/notify",
                "https://172.31.255.1/notify",
                "https://169.254.169.254/notify",
                "https://0.0.0.0/notify"}) {
            WechatPayProperties w = validWechat();
            w.setNotifyUrl(bad);
            assertRejected(validPay(), w, validAlipay(), "wechat.pay.notify-url");
            WechatPayProperties w2 = validWechat();
            w2.setRefundNotifyUrl(bad);
            assertRejected(validPay(), w2, validAlipay(), "wechat.pay.refund-notify-url");
        }
        WechatPayProperties blankRefundNotify = validWechat();
        blankRefundNotify.setRefundNotifyUrl(" ");
        assertRejected(validPay(), blankRefundNotify, validAlipay(), "wechat.pay.refund-notify-url");
    }

    @Test
    void apiV3KeyLengthAndPlaceholderFeaturesAreChecked() {
        for (String badKey : new String[] {"0123456789ABCDEF0123456789ABCDE", "0123456789ABCDEF0123456789ABCDEFG",
                key32("test-key-"), key32("mock-key-"), key32("placeholder-"), " ", null}) {
            WechatPayProperties w = validWechat();
            w.setApiV3Key(badKey);
            assertRejected(validPay(), w, validAlipay(), "wechat.pay.api-v3-key");
        }
    }

    @Test
    void nonCrtMerchantPrivateKeyIsRejected() {
        try {
            RSAPrivateCrtKey crt = (RSAPrivateCrtKey) MERCHANT.getPrivate();
            PrivateKey nonCrt = KeyFactory.getInstance("RSA")
                    .generatePrivate(new RSAPrivateKeySpec(crt.getModulus(), crt.getPrivateExponent()));
            assertFalse(nonCrt instanceof RSAPrivateCrtKey, "测试夹具必须构造非 RSAPrivateCrtKey 私钥");
            WechatPayProperties w = validWechat();
            w.setMerchantPrivateKey(b64Private(nonCrt));
            assertRejected(validPay(), w, validAlipay(), "必须为完整 RSA CRT 私钥");
        } catch (Exception e) {
            throw new IllegalStateException("构造非 CRT RSA 私钥失败", e);
        }
    }

    @Test
    void defaultPlaceholdersAreRejectedForAllIdentifiers() {
        WechatPayProperties mch = validWechat();
        mch.setMchid("1900000001");
        assertRejected(validPay(), mch, validAlipay(), "wechat.pay.mchid");
        WechatPayProperties serial = validWechat();
        serial.setMerchantSerialNo("TESTMCHSERIAL001");
        assertRejected(validPay(), serial, validAlipay(), "wechat.pay.merchant-serial-no");
        for (String badPlatformSerial : new String[] {"PUB_KEY_ID_TEST0001", "PUB_KEY_ID_TEST9999"}) {
            WechatPayProperties p = validWechat();
            p.setPlatformSerialNo(badPlatformSerial);
            assertRejected(validPay(), p, validAlipay(), "wechat.pay.platform-serial-no");
        }
        WechatPayProperties appId = validWechat();
        appId.setAppId("wx0000000000000001");
        assertRejected(validPay(), appId, validAlipay(), "wechat.pay.app-id");
        WechatPayProperties appAppId = validWechat();
        appAppId.setAppAppId("wx0000000000000002");
        assertRejected(validPay(), appAppId, validAlipay(), "wechat.pay.app-app-id");
        AlipayProperties alipayApp = validAlipay();
        alipayApp.setAppId("2021000000000001");
        assertRejected(validPay(), validWechat(), alipayApp, "alipay.app-id");
        // 必填项空白亦拒绝
        WechatPayProperties blankApp = validWechat();
        blankApp.setAppId(" ");
        assertRejected(validPay(), blankApp, validAlipay(), "wechat.pay.app-id");
        WechatPayProperties blankAppApp = validWechat();
        blankAppApp.setAppAppId("");
        assertRejected(validPay(), blankAppApp, validAlipay(), "wechat.pay.app-app-id");
    }

    @Test
    void rsaKeysMustBeRealParsableAndAtLeast2048Bits() {
        String garbage = "NOT-A-VALID-RSA-KEY-SECRET-9988";
        WechatPayProperties badMerchant = validWechat();
        badMerchant.setMerchantPrivateKey(garbage);
        assertRejected(validPay(), badMerchant, validAlipay(), "wechat.pay.merchant-private-key");
        WechatPayProperties badPlatform = validWechat();
        badPlatform.setPlatformPublicKey(garbage);
        assertRejected(validPay(), badPlatform, validAlipay(), "wechat.pay.platform-public-key");
        AlipayProperties badAlipayPrivate = validAlipay();
        badAlipayPrivate.setMerchantPrivateKey(garbage);
        assertRejected(validPay(), validWechat(), badAlipayPrivate, "alipay.merchant-private-key");
        AlipayProperties badAlipayPublic = validAlipay();
        badAlipayPublic.setAlipayPublicKey(garbage);
        assertRejected(validPay(), validWechat(), badAlipayPublic, "alipay.alipay-public-key");

        // 密钥类型错配（把公钥塞进私钥字段）同样解析失败
        WechatPayProperties swapped = validWechat();
        swapped.setMerchantPrivateKey(b64Public(MERCHANT.getPublic()));
        assertRejected(validPay(), swapped, validAlipay(), "wechat.pay.merchant-private-key");

        // 1024-bit 弱密钥四个位置全部拒绝
        WechatPayProperties weakMerchant = validWechat();
        weakMerchant.setMerchantPrivateKey(b64Private(WEAK_1024.getPrivate()));
        assertRejected(validPay(), weakMerchant, validAlipay(), "2048");
        WechatPayProperties weakPlatform = validWechat();
        weakPlatform.setPlatformPublicKey(b64Public(WEAK_1024.getPublic()));
        assertRejected(validPay(), weakPlatform, validAlipay(), "2048");
        AlipayProperties weakAlipayPrivate = validAlipay();
        weakAlipayPrivate.setMerchantPrivateKey(b64Private(WEAK_1024.getPrivate()));
        assertRejected(validPay(), validWechat(), weakAlipayPrivate, "2048");
        AlipayProperties weakAlipayPublic = validAlipay();
        weakAlipayPublic.setAlipayPublicKey(b64Public(WEAK_1024.getPublic()));
        assertRejected(validPay(), validWechat(), weakAlipayPublic, "2048");
    }

    @Test
    void platformPublicKeyMustNotMatchPublicKeyDerivedFromMerchantPrivateKey() {
        WechatPayProperties misconfigured = validWechat();
        // 平台公钥误配成商户密钥对自身的公钥 → 拒绝
        misconfigured.setPlatformPublicKey(b64Public(MERCHANT.getPublic()));
        assertRejected(validPay(), misconfigured, validAlipay(), "wechat.pay.platform-public-key");

        // 对照：不同密钥对可通过
        WechatPayProperties distinct = validWechat();
        distinct.setMerchantPrivateKey(b64Private(MERCHANT.getPrivate()));
        distinct.setPlatformPublicKey(b64Public(PLATFORM.getPublic()));
        assertDoesNotThrow(() -> ProdPaymentConfigValidator.validate(validPay(), distinct, validAlipay()));
    }

    @Test
    void alipayGatewayAndCredentialsAreChecked() {
        for (String bad : new String[] {
                "http://openapi.alipay.com/gateway.do",
                "https://openapi-sandbox.dl.alipaydev.com/gateway.do",
                "https://openapi.alipaydev.com/gateway.do",
                "https://sandbox.alipay.com/gateway.do"}) {
            AlipayProperties a = validAlipay();
            a.setGatewayUrl(bad);
            assertRejected(validPay(), validWechat(), a, "alipay.gateway-url");
        }
        AlipayProperties noApp = validAlipay();
        noApp.setAppId("");
        assertRejected(validPay(), validWechat(), noApp, "alipay.app-id");
        AlipayProperties noPrivate = validAlipay();
        noPrivate.setMerchantPrivateKey(null);
        assertRejected(validPay(), validWechat(), noPrivate, "alipay.merchant-private-key");
        AlipayProperties noPublic = validAlipay();
        noPublic.setAlipayPublicKey(" ");
        assertRejected(validPay(), validWechat(), noPublic, "alipay.alipay-public-key");
    }

    @Test
    void requiredFieldsAndNonPrivate172BoundaryAreChecked() {
        // 172.32.* 不在私网段（172.16-31），合法公网地址应通过
        WechatPayProperties public172 = validWechat();
        public172.setNotifyUrl("https://172.32.0.1/notify");
        assertDoesNotThrow(() -> ProdPaymentConfigValidator.validate(validPay(), public172, validAlipay()));
        // 必填项空白拒绝
        WechatPayProperties blankMch = validWechat();
        blankMch.setMchid(" ");
        assertRejected(validPay(), blankMch, validAlipay(), "wechat.pay.mchid");
        WechatPayProperties blankSerial = validWechat();
        blankSerial.setMerchantSerialNo("");
        assertRejected(validPay(), blankSerial, validAlipay(), "wechat.pay.merchant-serial-no");
        WechatPayProperties blankPlatformSerial = validWechat();
        blankPlatformSerial.setPlatformSerialNo(" ");
        assertRejected(validPay(), blankPlatformSerial, validAlipay(), "wechat.pay.platform-serial-no");
        WechatPayProperties nullPrivate = validWechat();
        nullPrivate.setMerchantPrivateKey(null);
        assertRejected(validPay(), nullPrivate, validAlipay(), "wechat.pay.merchant-private-key");
        WechatPayProperties blankPlatformKey = validWechat();
        blankPlatformKey.setPlatformPublicKey(" ");
        assertRejected(validPay(), blankPlatformKey, validAlipay(), "wechat.pay.platform-public-key");
    }

    @Test
    void errorMessagesNeverLeakSecretValues() {
        String secretGarbage = "TOP-SECRET-PRIVATE-KEY-VALUE-9988";
        WechatPayProperties badKey = validWechat();
        badKey.setMerchantPrivateKey(secretGarbage);
        try {
            ProdPaymentConfigValidator.validate(validPay(), badKey, validAlipay());
            throw new AssertionError("expected IllegalStateException");
        } catch (IllegalStateException e) {
            assertFalse(e.getMessage().contains("TOP-SECRET"));
            assertFalse(e.getMessage().contains("9988"));
        }
        String weakSecret = b64Private(WEAK_1024.getPrivate());
        WechatPayProperties weak = validWechat();
        weak.setMerchantPrivateKey(weakSecret);
        try {
            ProdPaymentConfigValidator.validate(validPay(), weak, validAlipay());
            throw new AssertionError("expected IllegalStateException");
        } catch (IllegalStateException e) {
            assertFalse(e.getMessage().contains(weakSecret.substring(0, 16)));
        }
        WechatPayProperties shortKey = validWechat();
        shortKey.setApiV3Key("SHORT-SECRET-APIv3");
        try {
            ProdPaymentConfigValidator.validate(validPay(), shortKey, validAlipay());
            throw new AssertionError("expected IllegalStateException");
        } catch (IllegalStateException e) {
            assertFalse(e.getMessage().contains("SHORT-SECRET"));
            assertFalse(e.getMessage().contains("APIv3"));
        }
    }
}
