package com.beverage.platform.payment.dto;

/** 微信支付回调应答体：成功 {"code":"SUCCESS","message":"成功"}；失败 {"code":"FAIL","message":"..."} */
public record WechatNotifyAck(String code, String message) {

    public static WechatNotifyAck ok() {
        return new WechatNotifyAck("SUCCESS", "成功");
    }

    public static WechatNotifyAck fail(String message) {
        return new WechatNotifyAck("FAIL", message);
    }
}
