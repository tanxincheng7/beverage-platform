package com.beverage.platform.payment.service;

import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Component;

/**
 * biz_notify_log 幂等写入外层（非事务）：同一幂等键并发插入触发 InnoDB 死锁/瞬时冲突时，
 * 在新事务中短重试；重试时既有记录已提交，直接锁定读回实现幂等。
 */
@Component
public class NotifyLogRecorder {

    private static final int MAX_ATTEMPTS = 5;

    private final NotifyLogService notifyLogService;

    public NotifyLogRecorder(NotifyLogService notifyLogService) {
        this.notifyLogService = notifyLogService;
    }

    public NotifyLogService.NotifyLogRecord recordOrGet(String bizType, Long bizId, String channel,
                                                        String idempotentKey, String summary) {
        TransientDataAccessException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return notifyLogService.recordOrGet(bizType, bizId, channel, idempotentKey, summary);
            } catch (TransientDataAccessException e) {
                last = e;
                try {
                    Thread.sleep(20L * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw last;
                }
            }
        }
        throw last;
    }
}
