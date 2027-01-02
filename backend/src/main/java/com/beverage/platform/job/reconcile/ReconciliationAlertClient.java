package com.beverage.platform.job.reconcile;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

/**
 * 巡检告警发送：ops.alert.webhook-url 为空时仅打印 ERROR ALERT 日志；
 * 配置后以钉钉/企微机器人通用 text 消息 HTTP POST（连接/请求超时 3s），发送失败仅 WARN 不中断巡检。
 * 告警内容只包含巡检计数与时间，绝不包含密钥、token、手机号或对象 key。
 */
@Component
public class ReconciliationAlertClient {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationAlertClient.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(3);

    private final JsonMapper jsonMapper;
    private final String webhookUrl;
    private final HttpClient httpClient;

    public ReconciliationAlertClient(JsonMapper jsonMapper,
                                     @Value("${ops.alert.webhook-url:}") String webhookUrl) {
        this.jsonMapper = jsonMapper;
        this.webhookUrl = webhookUrl == null ? "" : webhookUrl.trim();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /** @return true 表示 Webhook 已配置且收到 2xx 应答；未配置或发送失败返回 false */
    public boolean send(ReconcileReportVo report) {
        String content = buildContent(report);
        if (webhookUrl.isEmpty()) {
            log.error("ERROR ALERT reconciliation anomalies detected total={} detail={}",
                    report.totalAnomalies(), content);
            return false;
        }
        try {
            Map<String, Object> payload = Map.of(
                    "msgtype", "text",
                    "text", Map.of("content", content));
            String body = jsonMapper.writeValueAsString(payload);
            HttpRequest request = HttpRequest.newBuilder(URI.create(webhookUrl))
                    .timeout(TIMEOUT)
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                log.info("reconciliation alert webhook delivered total={} status={}",
                        report.totalAnomalies(), response.statusCode());
                return true;
            }
            log.warn("reconciliation alert webhook failed status={} total={}",
                    response.statusCode(), report.totalAnomalies());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("reconciliation alert webhook interrupted total={}", report.totalAnomalies());
            return false;
        } catch (RuntimeException | java.io.IOException e) {
            log.warn("reconciliation alert webhook failed errorType={} total={}",
                    e.getClass().getSimpleName(), report.totalAnomalies());
            return false;
        }
    }

    private static String buildContent(ReconcileReportVo r) {
        return "【饮料平台资金/库存守恒巡检告警】时间=" + r.checkedAt()
                + "；授信账户守恒异常=" + r.creditAccountConservationAnomalies()
                + "；授信欠款不一致=" + r.creditBillConsistencyAnomalies()
                + "；分仓库存守恒异常=" + r.stockConservationAnomalies()
                + "；佣金账户不一致=" + r.commissionAccountConsistencyAnomalies()
                + "；MANUAL_REFUND待处理=" + r.manualRefundPendingCount()
                + "；REFUNDING超24h=" + r.refundingOver24hCount()
                + "；迟到退款重试耗尽=" + r.lateRefundRetryExhaustedCount()
                + "；合计=" + r.totalAnomalies();
    }
}
