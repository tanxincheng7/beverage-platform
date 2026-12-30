package com.beverage.platform.payment.wechat;

/** 微信支付回调验签解密结果：事件类型 + 解密后的资源 JSON 字符串 */
public record WechatDecryptedResource(String eventType, String resourceJson) {
}
