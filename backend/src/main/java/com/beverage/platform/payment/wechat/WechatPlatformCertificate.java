package com.beverage.platform.payment.wechat;

/** /v3/certificates 解密后的平台证书 */
public record WechatPlatformCertificate(String serialNo, String certificatePem) {
}
