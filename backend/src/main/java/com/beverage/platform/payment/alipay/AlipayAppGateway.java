package com.beverage.platform.payment.alipay;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.payment.config.AlipayProperties;
import com.beverage.platform.payment.error.PaymentErrorCode;
import com.beverage.platform.payment.gateway.GatewayRefundState;
import com.beverage.platform.payment.gateway.GatewayTradeState;
import com.beverage.platform.payment.gateway.PayCreateCommand;
import com.beverage.platform.payment.gateway.PayCreateResult;
import com.beverage.platform.payment.gateway.PayGateway;
import com.beverage.platform.payment.gateway.PayOrderQueryResult;
import com.beverage.platform.payment.gateway.PayRefundCommand;
import com.beverage.platform.payment.gateway.PayRefundQueryResult;
import com.beverage.platform.payment.gateway.PayRefundResult;
import com.beverage.platform.payment.support.PaymentAmounts;
import com.beverage.platform.payment.support.PaymentCrypto;
import com.beverage.platform.payment.support.PaymentTimes;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 支付宝 App 网关（RSA2 自实现，不依赖旧版 SDK）：
 * - 沙箱/正式网关由 alipay.gateway-url 配置切换；
 * - createPay 本地生成 alipay.trade.app.pay 已签名 orderStr；其余方法调用开放平台同步网关并验签响应；
 * - 异步通知按剔除 sign/sign_type 后 ASCII 升序拼接、用支付宝公钥 SHA256withRSA 验签。
 */
@Component
public class AlipayAppGateway implements PayGateway {

    private static final DateTimeFormatter ALIPAY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private final AlipayProperties props;
    private final JsonMapper jsonMapper;
    private final HttpClient httpClient;

    private volatile PrivateKey cachedMerchantKey;
    private volatile String cachedMerchantKeyText;
    private volatile PublicKey cachedAlipayKey;
    private volatile String cachedAlipayKeyText;

    public AlipayAppGateway(AlipayProperties props, JsonMapper jsonMapper) {
        this.props = props;
        this.jsonMapper = jsonMapper;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @Override
    public boolean supports(PaymentChannel channel) {
        return channel == PaymentChannel.ALIPAY_APP;
    }

    @Override
    public PayCreateResult createPay(PayCreateCommand command) {
        if (!supports(command.channel())) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "支付宝网关不支持该渠道");
        }
        Map<String, String> params = new TreeMap<>();
        params.put("app_id", props.getAppId());
        params.put("method", "alipay.trade.app.pay");
        params.put("format", "JSON");
        params.put("charset", "UTF-8");
        params.put("sign_type", "RSA2");
        params.put("timestamp", LocalDateTime.now().format(ALIPAY_TIME));
        params.put("version", "1.0");
        params.put("notify_url", props.getNotifyUrl());
        Map<String, Object> biz = new LinkedHashMap<>();
        biz.put("out_trade_no", command.outTradeNo());
        biz.put("total_amount", PaymentAmounts.scale(command.amount()).toPlainString());
        biz.put("subject", truncate(command.description() == null ? "订单支付" : command.description(), 256));
        biz.put("product_code", "QUICK_MSECURITY_PAY");
        params.put("biz_content", jsonMapper.writeValueAsString(biz));
        String signContent = buildSignContent(params);
        params.put("sign", PaymentCrypto.rsaSign(signContent, merchantPrivateKey()));
        String orderStr = params.entrySet().stream()
                .map(e -> urlEncode(e.getKey()) + "=" + urlEncode(e.getValue()))
                .collect(Collectors.joining("&"));
        return new PayCreateResult(null, Map.of("orderStr", orderStr));
    }

    @Override
    public PayOrderQueryResult queryOrder(String outTradeNo) {
        JsonNode node = callAlipay("alipay.trade.query", Map.of("out_trade_no", outTradeNo));
        String code = node.path("code").asText("");
        if (!"10000".equals(code)) {
            if ("ACQ.TRADE_NOT_EXIST".equals(node.path("sub_code").asText(""))) {
                return new PayOrderQueryResult(GatewayTradeState.NOTPAY, null, null, null);
            }
            throw channelError("查单", code, node.path("sub_msg").asText(""));
        }
        String tradeStatus = node.path("trade_status").asText("");
        GatewayTradeState state = switch (tradeStatus) {
            case "TRADE_SUCCESS", "TRADE_FINISHED" -> GatewayTradeState.SUCCESS;
            case "WAIT_BUYER_PAY" -> GatewayTradeState.NOTPAY;
            case "TRADE_CLOSED" -> GatewayTradeState.CLOSED;
            default -> GatewayTradeState.PROCESSING;
        };
        String tradeNo = textOrNull(node, "trade_no");
        BigDecimal amount = parseDecimalOrNull(textOrNull(node, "total_amount"));
        LocalDateTime successTime = PaymentTimes.parseOrNull(textOrNull(node, "gmt_payment"));
        return new PayOrderQueryResult(state, tradeNo, amount, successTime);
    }

    @Override
    public void closeOrder(String outTradeNo) {
        JsonNode node = callAlipay("alipay.trade.close", Map.of("out_trade_no", outTradeNo));
        String code = node.path("code").asText("");
        if (!"10000".equals(code) && !"ACQ.TRADE_NOT_EXIST".equals(node.path("sub_code").asText(""))) {
            throw channelError("关单", code, node.path("sub_msg").asText(""));
        }
    }

    @Override
    public PayRefundResult refund(PayRefundCommand command) {
        Map<String, Object> biz = new LinkedHashMap<>();
        biz.put("out_trade_no", command.outTradeNo());
        biz.put("refund_amount", PaymentAmounts.scale(command.refundAmount()).toPlainString());
        biz.put("out_request_no", command.outRefundNo());
        if (command.reason() != null && !command.reason().isBlank()) {
            biz.put("refund_reason", truncate(command.reason().trim(), 256));
        }
        JsonNode node = callAlipay("alipay.trade.refund", biz);
        String code = node.path("code").asText("");
        if (!"10000".equals(code)) {
            throw channelError("退款", code, node.path("sub_msg").asText(""));
        }
        String tradeNo = textOrNull(node, "trade_no");
        BigDecimal fee = parseDecimalOrNull(textOrNull(node, "refund_fee"));
        LocalDateTime successTime = PaymentTimes.parseOrNull(textOrNull(node, "gmt_refund_pay"));
        return new PayRefundResult(tradeNo, command.outRefundNo(), GatewayRefundState.SUCCESS,
                PaymentAmounts.scale(fee == null ? command.refundAmount() : fee), successTime);
    }

    @Override
    public PayRefundQueryResult queryRefund(String outRefundNo, String outTradeNo) {
        Map<String, Object> biz = new LinkedHashMap<>();
        biz.put("out_trade_no", outTradeNo);
        biz.put("out_request_no", outRefundNo);
        JsonNode node = callAlipay("alipay.trade.fastpay.refund.query", biz);
        String code = node.path("code").asText("");
        if (!"10000".equals(code)) {
            String subCode = node.path("sub_code").asText("");
            if ("ACQ.TRADE_NOT_EXIST".equals(subCode) || "ACQ.REFUND_NOT_EXIST".equals(subCode)) {
                return new PayRefundQueryResult(null, outRefundNo, GatewayRefundState.NOT_FOUND, null, null);
            }
            throw channelError("退款查询", code, node.path("sub_msg").asText(""));
        }
        String refundStatus = node.path("refund_status").asText("");
        if (!"REFUND_SUCCESS".equals(refundStatus)) {
            return new PayRefundQueryResult(textOrNull(node, "trade_no"), outRefundNo,
                    GatewayRefundState.NOT_FOUND, null, null);
        }
        BigDecimal refundAmount = parseDecimalOrNull(textOrNull(node, "refund_amount"));
        if (refundAmount == null) {
            refundAmount = parseDecimalOrNull(textOrNull(node, "refund_fee"));
        }
        LocalDateTime successTime = PaymentTimes.parseOrNull(textOrNull(node, "gmt_refund_pay"));
        return new PayRefundQueryResult(textOrNull(node, "trade_no"), outRefundNo,
                GatewayRefundState.SUCCESS, refundAmount, successTime);
    }

    /** 支付宝异步通知 RSA2 验签并解析关键字段（失败抛 PAY_422_002） */
    public AlipayNotifyPayload verifyNotify(Map<String, String> params) {
        if (params == null || params.isEmpty()) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "支付宝回调参数为空");
        }
        String sign = params.get("sign");
        if (sign == null || sign.isBlank()) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "支付宝回调缺少签名");
        }
        String content = buildSignContent(params);
        if (!PaymentCrypto.rsaVerify(content, sign, alipayPublicKey())) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "支付宝回调验签失败");
        }
        String appId = params.get("app_id");
        if (props.getAppId() != null && !props.getAppId().isBlank() && !props.getAppId().equals(appId)) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "支付宝回调 app_id 不匹配");
        }
        String totalAmountText = params.get("total_amount");
        if (totalAmountText == null || totalAmountText.isBlank()) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "支付宝回调缺少 total_amount");
        }
        BigDecimal totalAmount;
        try {
            totalAmount = new BigDecimal(totalAmountText.trim());
        } catch (NumberFormatException e) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "支付宝回调 total_amount 不合法");
        }
        return new AlipayNotifyPayload(appId, params.get("out_trade_no"), params.get("trade_no"),
                params.get("trade_status"), totalAmount);
    }

    private JsonNode callAlipay(String method, Map<String, Object> bizContent) {
        Map<String, String> params = new TreeMap<>();
        params.put("app_id", props.getAppId());
        params.put("method", method);
        params.put("format", "JSON");
        params.put("charset", "UTF-8");
        params.put("sign_type", "RSA2");
        params.put("timestamp", LocalDateTime.now().format(ALIPAY_TIME));
        params.put("version", "1.0");
        params.put("biz_content", jsonMapper.writeValueAsString(bizContent));
        params.put("sign", PaymentCrypto.rsaSign(buildSignContent(params), merchantPrivateKey()));
        String formBody = params.entrySet().stream()
                .map(e -> urlEncode(e.getKey()) + "=" + urlEncode(e.getValue()))
                .collect(Collectors.joining("&"));
        HttpRequest request = HttpRequest.newBuilder(URI.create(props.getGatewayUrl()))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(formBody, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException(CommonErrorCode.EXTERNAL_CHANNEL_ERROR, "支付宝请求被中断");
        } catch (IOException e) {
            throw new BizException(CommonErrorCode.EXTERNAL_CHANNEL_ERROR, "支付宝网络异常");
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new BizException(CommonErrorCode.EXTERNAL_CHANNEL_ERROR, "支付宝网关 HTTP " + response.statusCode());
        }
        String rawBody = response.body();
        String nodeName = method.replace('.', '_') + "_response";
        String nodeJson = extractJsonObject(rawBody, nodeName);
        if (nodeJson == null) {
            throw new BizException(CommonErrorCode.EXTERNAL_CHANNEL_ERROR, "支付宝应答格式不合法");
        }
        String sign = jsonMapper.readTree(rawBody).path("sign").asText("");
        if (sign.isEmpty() || !PaymentCrypto.rsaVerify(nodeJson, sign, alipayPublicKey())) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "支付宝同步应答验签失败");
        }
        return jsonMapper.readTree(nodeJson);
    }

    private static String buildSignContent(Map<String, String> params) {
        return params.entrySet().stream()
                .filter(e -> !"sign".equals(e.getKey()) && !"sign_type".equals(e.getKey()))
                .filter(e -> e.getValue() != null && !e.getValue().isEmpty())
                .sorted(Map.Entry.comparingByKey())
                .map(e -> e.getKey() + "=" + e.getValue())
                .collect(Collectors.joining("&"));
    }

    /** 提取同步应答中指定节点的原始 JSON 子串（支付宝签名针对该子串原文） */
    private static String extractJsonObject(String raw, String nodeName) {
        if (raw == null) {
            return null;
        }
        String marker = "\"" + nodeName + "\"";
        int idx = raw.indexOf(marker);
        if (idx < 0) {
            return null;
        }
        int colon = raw.indexOf(':', idx + marker.length());
        if (colon < 0) {
            return null;
        }
        int start = colon + 1;
        while (start < raw.length() && Character.isWhitespace(raw.charAt(start))) {
            start++;
        }
        if (start >= raw.length() || raw.charAt(start) != '{') {
            return null;
        }
        int depth = 0;
        boolean inString = false;
        boolean escape = false;
        for (int i = start; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (inString) {
                if (escape) {
                    escape = false;
                } else if (c == '\\') {
                    escape = true;
                } else if (c == '"') {
                    inString = false;
                }
            } else if (c == '"') {
                inString = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return raw.substring(start, i + 1);
                }
            }
        }
        return null;
    }

    private PrivateKey merchantPrivateKey() {
        String text = props.getMerchantPrivateKey();
        PrivateKey key = cachedMerchantKey;
        if (key == null || !Objects.equals(text, cachedMerchantKeyText)) {
            key = PaymentCrypto.parseRsaPrivateKey(text);
            cachedMerchantKey = key;
            cachedMerchantKeyText = text;
        }
        return key;
    }

    private PublicKey alipayPublicKey() {
        String text = props.getAlipayPublicKey();
        PublicKey key = cachedAlipayKey;
        if (key == null || !Objects.equals(text, cachedAlipayKeyText)) {
            key = PaymentCrypto.parseRsaPublicKey(text);
            cachedAlipayKey = key;
            cachedAlipayKeyText = text;
        }
        return key;
    }

    private BizException channelError(String action, String code, String message) {
        return new BizException(CommonErrorCode.EXTERNAL_CHANNEL_ERROR,
                "支付宝" + action + "失败: " + code + (message == null || message.isBlank() ? "" : " " + message));
    }

    private static BigDecimal parseDecimalOrNull(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(text.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        String text = value.asText();
        return text == null || text.isEmpty() ? null : text;
    }

    private static String urlEncode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
