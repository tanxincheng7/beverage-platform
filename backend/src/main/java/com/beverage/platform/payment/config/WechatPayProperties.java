package com.beverage.platform.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 微信支付 APIv3 配置（wechat.pay.*）。密钥仅通过环境变量/本地机密注入，禁止入仓明文。
 */
@Component
@ConfigurationProperties(prefix = "wechat.pay")
public class WechatPayProperties {

    /** MOCK：base-url 指向本地协议仿真（WireMock）；REAL：官方 https://api.mch.weixin.qq.com */
    private String mode = "MOCK";
    private String baseUrl;
    private String mchid;
    /** 小程序 AppID（JSAPI） */
    private String appId;
    /** App AppID */
    private String appAppId;
    private String merchantSerialNo;
    /** 平台证书序列号或 PUB_KEY_ID_* 公钥 ID */
    private String platformSerialNo;
    private String merchantPrivateKey;
    private String platformPublicKey;
    private String apiV3Key;
    private String notifyUrl;
    private String refundNotifyUrl;

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getMchid() {
        return mchid;
    }

    public void setMchid(String mchid) {
        this.mchid = mchid;
    }

    public String getAppId() {
        return appId;
    }

    public void setAppId(String appId) {
        this.appId = appId;
    }

    public String getAppAppId() {
        return appAppId;
    }

    public void setAppAppId(String appAppId) {
        this.appAppId = appAppId;
    }

    public String getMerchantSerialNo() {
        return merchantSerialNo;
    }

    public void setMerchantSerialNo(String merchantSerialNo) {
        this.merchantSerialNo = merchantSerialNo;
    }

    public String getPlatformSerialNo() {
        return platformSerialNo;
    }

    public void setPlatformSerialNo(String platformSerialNo) {
        this.platformSerialNo = platformSerialNo;
    }

    public String getMerchantPrivateKey() {
        return merchantPrivateKey;
    }

    public void setMerchantPrivateKey(String merchantPrivateKey) {
        this.merchantPrivateKey = merchantPrivateKey;
    }

    public String getPlatformPublicKey() {
        return platformPublicKey;
    }

    public void setPlatformPublicKey(String platformPublicKey) {
        this.platformPublicKey = platformPublicKey;
    }

    public String getApiV3Key() {
        return apiV3Key;
    }

    public void setApiV3Key(String apiV3Key) {
        this.apiV3Key = apiV3Key;
    }

    public String getNotifyUrl() {
        return notifyUrl;
    }

    public void setNotifyUrl(String notifyUrl) {
        this.notifyUrl = notifyUrl;
    }

    public String getRefundNotifyUrl() {
        return refundNotifyUrl;
    }

    public void setRefundNotifyUrl(String refundNotifyUrl) {
        this.refundNotifyUrl = refundNotifyUrl;
    }
}
