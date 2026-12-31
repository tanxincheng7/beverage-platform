package com.beverage.platform.payment.service;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.beverage.platform.common.enums.NotifyStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.payment.entity.NotifyLog;
import com.beverage.platform.payment.mapper.NotifyLogMapper;

/**
 * biz_notify_log 幂等落库（唯一幂等键 pay:notify:*；content 仅存脱敏摘要，禁止密钥/明文手机号）。
 */
@Service
public class NotifyLogService {

    private final NotifyLogMapper notifyLogMapper;

    public NotifyLogService(NotifyLogMapper notifyLogMapper) {
        this.notifyLogMapper = notifyLogMapper;
    }

    public record NotifyLogRecord(NotifyLog log, boolean alreadySuccess) {
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public NotifyLogRecord recordOrGet(String bizType, Long bizId, String channel, String idempotentKey,
                                       String summary) {
        NotifyLog existing = notifyLogMapper.selectByIdempotentKey(idempotentKey);
        if (existing != null) {
            return reuse(existing);
        }
        NotifyLog log = new NotifyLog();
        log.setBizType(bizType);
        log.setBizId(bizId);
        log.setChannel(channel);
        log.setIdempotentKey(idempotentKey);
        log.setContent(truncate(summary, 1000));
        log.setStatus(NotifyStatus.PENDING.name());
        log.setRetryCount(0);
        try {
            notifyLogMapper.insert(log);
            return new NotifyLogRecord(log, false);
        } catch (DuplicateKeyException e) {
            // 并发重复回调：唯一键冲突不是 500，锁定读回既有记录（current read 读取最新已提交行）
            NotifyLog latest = notifyLogMapper.selectByIdempotentKeyForUpdate(idempotentKey);
            if (latest == null) {
                throw new BizException(CommonErrorCode.INTERNAL_ERROR, "回调日志写入冲突");
            }
            return reuse(latest);
        }
    }

    private NotifyLogRecord reuse(NotifyLog existing) {
        if (NotifyStatus.SUCCESS.name().equals(existing.getStatus())) {
            return new NotifyLogRecord(existing, true);
        }
        if (NotifyStatus.FAILED.name().equals(existing.getStatus())) {
            int affected = notifyLogMapper.casResetFailedToPending(existing.getId());
            if (affected == 1) {
                existing.setStatus(NotifyStatus.PENDING.name());
                existing.setErrorMsg(null);
            }
        }
        return new NotifyLogRecord(existing, false);
    }

    @Transactional
    public void markFailed(Long logId, String errorMsg) {
        if (logId != null) {
            notifyLogMapper.markFailed(logId, truncate(errorMsg, 500));
        }
    }

    @Transactional
    public void markSuccess(Long logId) {
        if (logId != null) {
            notifyLogMapper.markSuccess(logId, java.time.LocalDateTime.now());
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
