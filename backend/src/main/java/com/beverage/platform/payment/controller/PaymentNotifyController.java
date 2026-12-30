package com.beverage.platform.payment.controller;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.ErrorCode;
import com.beverage.platform.payment.dto.WechatNotifyAck;
import com.beverage.platform.payment.error.PaymentErrorCode;
import com.beverage.platform.payment.service.PaymentNotifyService;
import com.beverage.platform.payment.wechat.WechatNotifyHeaders;

/**
 * 渠道异步回调入口（免登录，已从 Sa-Token 拦截排除；不返回 ApiResult 包装）：
 * - 微信支付/退款：成功 HTTP 200 {"code":"SUCCESS","message":"成功"}；失败 HTTP 400/500 {"code":"FAIL","message":"..."}；
 * - 支付宝：成功纯文本 success，失败纯文本 failure。
 */
@RestController
@RequestMapping("/api/v1/payments/notify")
public class PaymentNotifyController {

    private static final Logger log = LoggerFactory.getLogger(PaymentNotifyController.class);

    private final PaymentNotifyService paymentNotifyService;

    public PaymentNotifyController(PaymentNotifyService paymentNotifyService) {
        this.paymentNotifyService = paymentNotifyService;
    }

    @PostMapping("/wechat")
    public ResponseEntity<WechatNotifyAck> wechatPaymentNotify(
            @RequestHeader(value = "Wechatpay-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "Wechatpay-Nonce", required = false) String nonce,
            @RequestHeader(value = "Wechatpay-Signature", required = false) String signature,
            @RequestHeader(value = "Wechatpay-Serial", required = false) String serial,
            @RequestBody(required = false) String rawBody) {
        try {
            paymentNotifyService.handleWechatPaymentNotify(
                    new WechatNotifyHeaders(timestamp, nonce, signature, serial), rawBody == null ? "" : rawBody);
            return ResponseEntity.ok(WechatNotifyAck.ok());
        } catch (BizException e) {
            return wechatFailure(e);
        } catch (RuntimeException e) {
            log.warn("wechat payment notify failed: {}", e.getClass().getSimpleName());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(WechatNotifyAck.fail("SYS_500_001 回调处理失败"));
        }
    }

    @PostMapping("/wechat/refund")
    public ResponseEntity<WechatNotifyAck> wechatRefundNotify(
            @RequestHeader(value = "Wechatpay-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "Wechatpay-Nonce", required = false) String nonce,
            @RequestHeader(value = "Wechatpay-Signature", required = false) String signature,
            @RequestHeader(value = "Wechatpay-Serial", required = false) String serial,
            @RequestBody(required = false) String rawBody) {
        try {
            paymentNotifyService.handleWechatRefundNotify(
                    new WechatNotifyHeaders(timestamp, nonce, signature, serial), rawBody == null ? "" : rawBody);
            return ResponseEntity.ok(WechatNotifyAck.ok());
        } catch (BizException e) {
            return wechatFailure(e);
        } catch (RuntimeException e) {
            log.warn("wechat refund notify failed: {}", e.getClass().getSimpleName());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(WechatNotifyAck.fail("SYS_500_001 回调处理失败"));
        }
    }

    @PostMapping(value = "/alipay", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> alipayNotify(@RequestParam Map<String, String> params) {
        try {
            paymentNotifyService.handleAlipayNotify(params);
            return ResponseEntity.ok("success");
        } catch (BizException e) {
            log.warn("alipay notify rejected: {}", e.getErrorCode().code());
            return ResponseEntity.ok("failure");
        } catch (RuntimeException e) {
            log.warn("alipay notify failed: {}", e.getClass().getSimpleName());
            return ResponseEntity.ok("failure");
        }
    }

    private ResponseEntity<WechatNotifyAck> wechatFailure(BizException e) {
        ErrorCode ec = e.getErrorCode();
        int status = 500;
        if (ec == PaymentErrorCode.SIGNATURE_INVALID || ec == PaymentErrorCode.AMOUNT_MISMATCH
                || ec == PaymentErrorCode.CHANNEL_PARAM_INVALID || ec == PaymentErrorCode.RECORD_NOT_FOUND) {
            status = 400;
        }
        log.warn("wechat notify rejected: {}", ec.code());
        String message = e.getMessage() == null ? ec.message() : e.getMessage();
        return ResponseEntity.status(status).body(WechatNotifyAck.fail(ec.code() + " " + message));
    }
}
