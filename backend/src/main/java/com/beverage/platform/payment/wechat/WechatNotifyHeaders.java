package com.beverage.platform.payment.wechat;

/** 微信支付回调/应答签名头 */
public record WechatNotifyHeaders(String timestamp, String nonce, String signature, String serial) {
}
