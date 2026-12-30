package com.beverage.platform.payment.wechat;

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
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.payment.config.WechatPayProperties;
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
 * 微信支付 APIv3 协议网关（JDK 21 java.net.http.HttpClient 自封装，禁止引入旧版重型 SDK）：
 * - 请求签名 WECHATPAY2-SHA256-RSA2048（method\nurl\ntimestamp\nnonce\nbody\n）；
 * - 应答/回调验签（时间戳 ±300s 防重放 + Wechatpay-Serial 核对）；
 * - AES-256-GCM 解密（32 字节 APIv3Key、12 字节 ASCII nonce、associated_data 作为 AAD）；
 * - 覆盖 jsapi/app 下单、out-trade-no 查单/关单、refunds 退款/查单、/v3/certificates。
 */
@Component
public class WechatPayV3Gateway implements PayGateway {

    private static final String REAL_BASE_URL = "https://api.mch.weixin.qq.com";
    private static final long MAX_CLOCK_SKEW_SECONDS = 300L;
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private final WechatPayProperties props;
    private final JsonMapper jsonMapper;
    private final HttpClient httpClient;

    private volatile PrivateKey cachedMerchantKey;
    private volatile String cachedMerchantKeyText;
    private volatile PublicKey cachedPlatformKey;
    private volatile String cachedPlatformKeyText;

    public WechatPayV3Gateway(WechatPayProperties props, JsonMapper jsonMapper) {
        this.props = props;
        this.jsonMapper = jsonMapper;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @Override
    public boolean supports(PaymentChannel channel) {
        return channel == PaymentChannel.WECHAT_JSAPI || channel == PaymentChannel.WECHAT_APP;
    }

    @Override
    public PayCreateResult createPay(PayCreateCommand command) {
        if (!supports(command.channel())) {
            throw new BizException(PaymentErrorCode.CHANNEL_PARAM_INVALID, "微信网关不支持该渠道");
        }
        boolean jsapi = command.channel() == PaymentChannel.WECHAT_JSAPI;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("appid", jsapi ? props.getAppId() : props.getAppAppId());
        body.put("mchid", props.getMchid());
        body.put("description", truncate(command.description() == null ? "订单支付" : command.description(), 127));
        body.put("out_trade_no", command.outTradeNo());
        body.put("notify_url", props.getNotifyUrl());
        Map<String, Object> amount = new LinkedHashMap<>();
        amount.put("total", PaymentAmounts.toCents(command.amount()));
        amount.put("currency", "CNY");
        body.put("amount", amount);
        if (jsapi) {
            Map<String, Object> payer = new LinkedHashMap<>();
            payer.put("openid", command.openid() == null || command.openid().isBlank()
                    ? "o_sim_openid" : command.openid().trim());
            body.put("payer", payer);
        }
        String path = jsapi ? "/v3/pay/transactions/jsapi" : "/v3/pay/transactions/app";
        WechatResponse response = send("POST", path, jsonMapper.writeValueAsString(body));
        if (response.status != 200) {
            throw channelError("下单", response);
        }
        String prepayId = textOrNull(jsonMapper.readTree(response.body), "prepay_id");
        if (prepayId == null) {
            throw new BizException(CommonErrorCode.EXTERNAL_CHANNEL_ERROR, "微信支付下单未返回 prepay_id");
        }
        return new PayCreateResult(prepayId, buildPayParams(command.channel(), prepayId));
    }

    @Override
    public PayOrderQueryResult queryOrder(String outTradeNo) {
        String path = "/v3/pay/transactions/out-trade-no/" + encodePathSegment(outTradeNo)
                + "?mchid=" + urlEncode(props.getMchid());
        WechatResponse response = send("GET", path, "");
        if (response.status == 404) {
            return new PayOrderQueryResult(GatewayTradeState.NOTPAY, null, null, null);
        }
        if (response.status != 200) {
            throw channelError("查单", response);
        }
        JsonNode node = jsonMapper.readTree(response.body);
        GatewayTradeState state = mapTradeState(textOrNull(node, "trade_state"));
        String transactionId = textOrNull(node, "transaction_id");
        JsonNode totalNode = node.path("amount").path("total");
        BigDecimal amount = totalNode.isNumber() ? PaymentAmounts.fromCents(totalNode.asLong()) : null;
        LocalDateTime successTime = PaymentTimes.parseOrNull(textOrNull(node, "success_time"));
        return new PayOrderQueryResult(state, transactionId, amount, successTime);
    }

    @Override
    public void closeOrder(String outTradeNo) {
        String path = "/v3/pay/transactions/out-trade-no/" + encodePathSegment(outTradeNo) + "/close";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mchid", props.getMchid());
        WechatResponse response = send("POST", path, jsonMapper.writeValueAsString(body));
        if (response.status != 204 && response.status != 200) {
            throw channelError("关单", response);
        }
    }

    @Override
    public PayRefundResult refund(PayRefundCommand command) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("out_trade_no", command.outTradeNo());
        body.put("out_refund_no", command.outRefundNo());
        if (command.reason() != null && !command.reason().isBlank()) {
            body.put("reason", truncate(command.reason().trim(), 80));
        }
        body.put("notify_url", props.getRefundNotifyUrl());
        Map<String, Object> amount = new LinkedHashMap<>();
        amount.put("refund", PaymentAmounts.toCents(command.refundAmount()));
        amount.put("total", PaymentAmounts.toCents(command.totalAmount()));
        amount.put("currency", "CNY");
        body.put("amount", amount);
        WechatResponse response = send("POST", "/v3/refund/domestic/refunds", jsonMapper.writeValueAsString(body));
        if (response.status != 200) {
            throw channelError("退款", response);
        }
        JsonNode node = jsonMapper.readTree(response.body);
        String refundId = textOrNull(node, "refund_id");
        String outRefundNo = textOrNull(node, "out_refund_no");
        GatewayRefundState state = mapRefundState(textOrNull(node, "status"));
        JsonNode refundNode = node.path("amount").path("refund");
        BigDecimal refundAmount = refundNode.isNumber()
                ? PaymentAmounts.fromCents(refundNode.asLong()) : PaymentAmounts.scale(command.refundAmount());
        LocalDateTime successTime = PaymentTimes.parseOrNull(textOrNull(node, "success_time"));
        return new PayRefundResult(refundId, outRefundNo == null ? command.outRefundNo() : outRefundNo,
                state, refundAmount, successTime);
    }

    @Override
    public PayRefundQueryResult queryRefund(String outRefundNo, String outTradeNo) {
        String path = "/v3/refund/domestic/refunds/" + encodePathSegment(outRefundNo);
        WechatResponse response = send("GET", path, "");
        if (response.status == 404) {
            return new PayRefundQueryResult(null, outRefundNo, GatewayRefundState.NOT_FOUND, null, null);
        }
        if (response.status != 200) {
            throw channelError("退款查询", response);
        }
        JsonNode node = jsonMapper.readTree(response.body);
        String refundId = textOrNull(node, "refund_id");
        String respOutRefundNo = textOrNull(node, "out_refund_no");
        GatewayRefundState state = mapRefundState(textOrNull(node, "status"));
        JsonNode refundNode = node.path("amount").path("refund");
        BigDecimal refundAmount = refundNode.isNumber() ? PaymentAmounts.fromCents(refundNode.asLong()) : null;
        LocalDateTime successTime = PaymentTimes.parseOrNull(textOrNull(node, "success_time"));
        return new PayRefundQueryResult(refundId,
                respOutRefundNo == null ? outRefundNo : respOutRefundNo, state, refundAmount, successTime);
    }

    /** 下载并解密 /v3/certificates 平台证书（encrypt_certificate 以空 AAD 的 AES-256-GCM 加密） */
    public List<WechatPlatformCertificate> downloadCertificates() {
        WechatResponse response = send("GET", "/v3/certificates", "");
        if (response.status != 200) {
            throw channelError("证书下载", response);
        }
        JsonNode root = jsonMapper.readTree(response.body);
        List<WechatPlatformCertificate> result = new ArrayList<>();
        for (JsonNode item : root.path("data")) {
            String serialNo = textOrNull(item, "serial_no");
            JsonNode enc = item.path("encrypt_certificate");
            String ciphertext = textOrNull(enc, "ciphertext");
            String nonce = textOrNull(enc, "nonce");
            if (serialNo == null || ciphertext == null || nonce == null) {
                throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "平台证书报文不合法");
            }
            JsonNode aadNode = enc.path("associated_data");
            String associatedData = aadNode.isMissingNode() || aadNode.isNull() ? "" : aadNode.asText();
            String pem = PaymentCrypto.aesGcmDecrypt(props.getApiV3Key(), nonce, associatedData, ciphertext);
            result.add(new WechatPlatformCertificate(serialNo, pem));
        }
        return result;
    }

    /** 回调/应答验签：时间戳 ±300s 防重放 + Wechatpay-Serial 核对 + 平台公钥 SHA256withRSA 验签 */
    public WechatDecryptedResource verifyAndDecryptNotify(WechatNotifyHeaders headers, String rawBody) {
        String body = rawBody == null ? "" : rawBody;
        verifySignature(headers, body);
        JsonNode root = jsonMapper.readTree(body);
        String eventType = textOrNull(root, "event_type");
        JsonNode resource = root.path("resource");
        String algorithm = textOrNull(resource, "algorithm");
        if (algorithm != null && !"AEAD_AES_256_GCM".equals(algorithm)) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "回调解密算法不支持");
        }
        String ciphertext = textOrNull(resource, "ciphertext");
        String nonce = textOrNull(resource, "nonce");
        String associatedData = textOrNull(resource, "associated_data");
        if (ciphertext == null || nonce == null) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "回调密文缺失");
        }
        if (associatedData == null || associatedData.isEmpty()) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "回调缺少 associated_data");
        }
        String plain = PaymentCrypto.aesGcmDecrypt(props.getApiV3Key(), nonce, associatedData, ciphertext);
        return new WechatDecryptedResource(eventType, plain);
    }

    public boolean matchesMchid(String mchid) {
        return mchid != null && mchid.equals(props.getMchid());
    }

    private void verifySignature(WechatNotifyHeaders headers, String body) {
        if (headers == null || headers.timestamp() == null || headers.nonce() == null
                || headers.signature() == null || headers.serial() == null) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "缺少微信支付签名头");
        }
        if (!headers.serial().equals(props.getPlatformSerialNo())) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "微信支付平台序列号不匹配");
        }
        long timestamp;
        try {
            timestamp = Long.parseLong(headers.timestamp().trim());
        } catch (NumberFormatException e) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "微信支付时间戳不合法");
        }
        if (Math.abs(Instant.now().getEpochSecond() - timestamp) > MAX_CLOCK_SKEW_SECONDS) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "微信支付时间戳过期或疑似重放");
        }
        String message = headers.timestamp() + "\n" + headers.nonce() + "\n" + body + "\n";
        if (!PaymentCrypto.rsaVerify(message, headers.signature(), platformPublicKey())) {
            throw new BizException(PaymentErrorCode.SIGNATURE_INVALID, "微信支付验签失败");
        }
    }

    private WechatResponse send(String method, String pathAndQuery, String body) {
        String requestBody = body == null ? "" : body;
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String nonce = PaymentCrypto.randomNonce(32);
        String message = method + "\n" + pathAndQuery + "\n" + timestamp + "\n" + nonce + "\n" + requestBody + "\n";
        String signature = PaymentCrypto.rsaSign(message, merchantPrivateKey());
        String authorization = "WECHATPAY2-SHA256-RSA2048 mchid=\"" + props.getMchid() + "\",nonce_str=\"" + nonce
                + "\",signature=\"" + signature + "\",timestamp=\"" + timestamp + "\",serial_no=\""
                + props.getMerchantSerialNo() + "\"";
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl() + pathAndQuery))
                .timeout(REQUEST_TIMEOUT)
                .header("Authorization", authorization)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("User-Agent", "beverage-platform/1.0");
        if ("GET".equals(method)) {
            builder.GET();
        } else {
            builder.method(method, HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8));
        }
        HttpResponse<byte[]> response;
        try {
            response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException(CommonErrorCode.EXTERNAL_CHANNEL_ERROR, "微信支付请求被中断");
        } catch (IOException e) {
            throw new BizException(CommonErrorCode.EXTERNAL_CHANNEL_ERROR, "微信支付网络异常");
        }
        String responseBody = new String(response.body() == null ? new byte[0] : response.body(), StandardCharsets.UTF_8);
        String respTimestamp = response.headers().firstValue("Wechatpay-Timestamp").orElse(null);
        String respNonce = response.headers().firstValue("Wechatpay-Nonce").orElse(null);
        String respSignature = response.headers().firstValue("Wechatpay-Signature").orElse(null);
        String respSerial = response.headers().firstValue("Wechatpay-Serial").orElse(null);
        verifySignature(new WechatNotifyHeaders(respTimestamp, respNonce, respSignature, respSerial), responseBody);
        return new WechatResponse(response.statusCode(), responseBody);
    }

    private String baseUrl() {
        if ("REAL".equalsIgnoreCase(props.getMode() == null ? "" : props.getMode().trim())) {
            return REAL_BASE_URL;
        }
        String base = props.getBaseUrl();
        if (base == null || base.isBlank()) {
            throw new BizException(CommonErrorCode.EXTERNAL_CHANNEL_ERROR, "微信支付 MOCK 模式缺少 base-url 配置");
        }
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    private PrivateKey merchantPrivateKey() {
        String text = props.getMerchantPrivateKey();
        PrivateKey key = cachedMerchantKey;
        if (key == null || !java.util.Objects.equals(text, cachedMerchantKeyText)) {
            key = PaymentCrypto.parseRsaPrivateKey(text);
            cachedMerchantKey = key;
            cachedMerchantKeyText = text;
        }
        return key;
    }

    private PublicKey platformPublicKey() {
        String text = props.getPlatformPublicKey();
        PublicKey key = cachedPlatformKey;
        if (key == null || !java.util.Objects.equals(text, cachedPlatformKeyText)) {
            key = PaymentCrypto.parseRsaPublicKey(text);
            cachedPlatformKey = key;
            cachedPlatformKeyText = text;
        }
        return key;
    }

    private Map<String, String> buildPayParams(PaymentChannel channel, String prepayId) {
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String nonce = PaymentCrypto.randomNonce(32);
        Map<String, String> params = new LinkedHashMap<>();
        if (channel == PaymentChannel.WECHAT_JSAPI) {
            String packageValue = "prepay_id=" + prepayId;
            String message = props.getAppId() + "\n" + timestamp + "\n" + nonce + "\n" + packageValue + "\n";
            params.put("appId", props.getAppId());
            params.put("timeStamp", timestamp);
            params.put("nonceStr", nonce);
            params.put("package", packageValue);
            params.put("signType", "RSA");
            params.put("paySign", PaymentCrypto.rsaSign(message, merchantPrivateKey()));
        } else {
            String message = props.getAppAppId() + "\n" + timestamp + "\n" + nonce + "\n" + prepayId + "\n";
            params.put("appid", props.getAppAppId());
            params.put("partnerid", props.getMchid());
            params.put("prepayid", prepayId);
            params.put("package", "Sign=WXPay");
            params.put("noncestr", nonce);
            params.put("timestamp", timestamp);
            params.put("sign", PaymentCrypto.rsaSign(message, merchantPrivateKey()));
        }
        return params;
    }

    private BizException channelError(String action, WechatResponse response) {
        String detail = "";
        try {
            JsonNode node = jsonMapper.readTree(response.body);
            String code = textOrNull(node, "code");
            String message = textOrNull(node, "message");
            detail = (code == null ? "" : code + " ") + (message == null ? "" : message);
        } catch (RuntimeException ignored) {
            // 非 JSON 错误应答仅保留 HTTP 状态
        }
        return new BizException(CommonErrorCode.EXTERNAL_CHANNEL_ERROR,
                "微信支付" + action + "失败: HTTP " + response.status + (detail.isEmpty() ? "" : " " + detail));
    }

    private static GatewayTradeState mapTradeState(String tradeState) {
        if (tradeState == null) {
            return GatewayTradeState.PROCESSING;
        }
        return switch (tradeState) {
            case "SUCCESS" -> GatewayTradeState.SUCCESS;
            case "NOTPAY" -> GatewayTradeState.NOTPAY;
            case "CLOSED", "REVOKED" -> GatewayTradeState.CLOSED;
            default -> GatewayTradeState.PROCESSING;
        };
    }

    private static GatewayRefundState mapRefundState(String status) {
        if (status == null) {
            return GatewayRefundState.PROCESSING;
        }
        return switch (status) {
            case "SUCCESS" -> GatewayRefundState.SUCCESS;
            case "PROCESSING" -> GatewayRefundState.PROCESSING;
            case "CLOSED" -> GatewayRefundState.CLOSED;
            case "ABNORMAL" -> GatewayRefundState.ABNORMAL;
            default -> GatewayRefundState.PROCESSING;
        };
    }

    private static String encodePathSegment(String value) {
        // RFC 3986 path segment 允许 ":"（如 out_refund_no = orderNo:cancel），保持原样与微信网关路径一致
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8)
                .replace("+", "%20").replace("%3A", ":");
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

    private static String textOrNull(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        String text = value.asText();
        return text == null || text.isEmpty() ? null : text;
    }

    private record WechatResponse(int status, String body) {
    }
}
