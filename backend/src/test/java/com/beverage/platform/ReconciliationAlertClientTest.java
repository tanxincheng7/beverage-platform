package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

import com.beverage.platform.job.reconcile.ReconcileReportVo;
import com.beverage.platform.job.reconcile.ReconciliationAlertClient;

import tools.jackson.databind.json.JsonMapper;

/**
 * 告警默认分支单测：webhook-url 为空时仅返回未送达（由客户端打印 ERROR ALERT 日志），不发起任何 HTTP 调用且不抛异常。
 */
class ReconciliationAlertClientTest {

    @Test
    void emptyWebhookUrlReturnsFalseWithoutThrowing() {
        ReconciliationAlertClient client = new ReconciliationAlertClient(JsonMapper.builder().build(), "   ");
        ReconcileReportVo report = new ReconcileReportVo(LocalDateTime.of(2027, 1, 2, 4, 0, 0),
                1, 0, 0, 0, 0, 0, 0, 1, true, false);
        assertFalse(client.send(report));
    }

    @Test
    void nullWebhookUrlReturnsFalseWithoutThrowing() {
        ReconciliationAlertClient client = new ReconciliationAlertClient(JsonMapper.builder().build(), null);
        ReconcileReportVo report = new ReconcileReportVo(LocalDateTime.of(2027, 1, 2, 4, 0, 0),
                0, 0, 1, 0, 0, 0, 0, 1, true, false);
        assertFalse(client.send(report));
    }
}
