package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.beverage.platform.payment.config.AlipayProperties;
import com.beverage.platform.payment.config.PaymentProperties;
import com.beverage.platform.payment.config.ProdPaymentConfigValidator;
import com.beverage.platform.payment.config.WechatPayProperties;

/**
 * M4 红队 MAJOR：prod Profile 启动期支付配置强校验——逐项违规配置拒绝启动，完整合规配置通过，
 * 且报错信息不泄露任何密钥值或片段。
 */
class ProdPaymentConfigValidatorTest {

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
        w.setMerchantPrivateKey("PROD-MERCHANT-PRIVATE-MATERIAL");
        w.setPlatformPublicKey("PROD-PLATFORM-PUBLIC-MATERIAL");
        w.setApiV3Key("0123456789ABCDEF0123456789ABCDEF");
        w.setNotifyUrl("https://pay.example.com/api/v1/payments/notify/wechat");
        w.setRefundNotifyUrl("https://pay.example.com/api/v1/payments/notify/wechat/refund");
        return w;
    }

    private static AlipayProperties validAlipay() {
        AlipayProperties a = new AlipayProperties();
        a.setAppId("2021000000000001");
        a.setGatewayUrl("https://openapi.alipay.com/gateway.do");
        a.setNotifyUrl("https://pay.example.com/api/v1/payments/notify/alipay");
        a.setMerchantPrivateKey("ALIPAY-MERCHANT-PRIVATE-MATERIAL");
        a.setAlipayPublicKey("ALIPAY-PUBLIC-MATERIAL");
        return a;
    }

    private static void assertRejected(PaymentProperties pay, WechatPayProperties w, AlipayProperties a,
                                       String expectedFragment) {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> ProdPaymentConfigValidator.validate(pay, w, a));
        assertTrue(ex.getMessage().contains(expectedFragment), "unexpected message: " + ex.getMessage());
    }

    @Test
    void validProdConfigPasses() {
        assertDoesNotThrow(() -> ProdPaymentConfigValidator.validate(validPay(), validWechat(), validAlipay()));
        // 官方基址带路径前缀亦合法
        WechatPayProperties w = validWechat();
        w.setBaseUrl("https://api.mch.weixin.qq.com/v3");
        assertDoesNotThrow(() -> ProdPaymentConfigValidator.validate(validPay(), w, validAlipay()));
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
    void notifyUrlRejectsNonHttpsAndPrivateHosts() {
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
        }
        // 172.15/172.32 非私网段（仅验证校验器不会误杀全部 172.*）
        WechatPayProperties public172 = validWechat();
        public172.setNotifyUrl("https://172.32.0.1/notify");
        assertDoesNotThrow(() -> ProdPaymentConfigValidator.validate(validPay(), public172, validAlipay()));
    }

    @Test
    void apiV3KeyLengthAndPlaceholderFeaturesAreChecked() {
        for (String badKey : new String[] {"0123456789ABCDEF0123456789ABCDE", "0123456789ABCDEF0123456789ABCDEFG",
                "test-apiv3-key-32bytes-000000000", "MOCK-APIv3-KEY-0123456789ABCDEF0"}) {
            WechatPayProperties w = validWechat();
            w.setApiV3Key(badKey);
            assertRejected(validPay(), w, validAlipay(), "wechat.pay.api-v3-key");
        }
        WechatPayProperties blank = validWechat();
        blank.setApiV3Key(" ");
        assertRejected(validPay(), blank, validAlipay(), "wechat.pay.api-v3-key");
    }

    @Test
    void wechatRequiredFieldsAndTestSerialAreRejected() {
        WechatPayProperties noMch = validWechat();
        noMch.setMchid(" ");
        assertRejected(validPay(), noMch, validAlipay(), "wechat.pay.mchid");
        WechatPayProperties noSerial = validWechat();
        noSerial.setMerchantSerialNo("");
        assertRejected(validPay(), noSerial, validAlipay(), "wechat.pay.merchant-serial-no");
        WechatPayProperties noPrivate = validWechat();
        noPrivate.setMerchantPrivateKey(null);
        assertRejected(validPay(), noPrivate, validAlipay(), "wechat.pay.merchant-private-key");
        WechatPayProperties noPlatformSerial = validWechat();
        noPlatformSerial.setPlatformSerialNo("");
        assertRejected(validPay(), noPlatformSerial, validAlipay(), "wechat.pay.platform-serial-no");
        WechatPayProperties testPlatformSerial = validWechat();
        testPlatformSerial.setPlatformSerialNo("PUB_KEY_ID_TEST0001");
        assertRejected(validPay(), testPlatformSerial, validAlipay(), "wechat.pay.platform-serial-no");
        WechatPayProperties noPlatformKey = validWechat();
        noPlatformKey.setPlatformPublicKey(" ");
        assertRejected(validPay(), noPlatformKey, validAlipay(), "wechat.pay.platform-public-key");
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
    void errorMessagesNeverLeakSecretValues() {
        WechatPayProperties blankMch = validWechat();
        blankMch.setMchid("");
        blankMch.setMerchantPrivateKey("TOP-SECRET-PRIVATE-KEY-VALUE-9988");
        try {
            ProdPaymentConfigValidator.validate(validPay(), blankMch, validAlipay());
            throw new AssertionError("expected IllegalStateException");
        } catch (IllegalStateException e) {
            assertFalse(e.getMessage().contains("TOP-SECRET"));
            assertFalse(e.getMessage().contains("9988"));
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
