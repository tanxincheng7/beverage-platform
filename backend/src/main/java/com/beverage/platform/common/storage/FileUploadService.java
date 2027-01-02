package com.beverage.platform.common.storage;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.ObjectStorageSpi;

/**
 * 受控图片上传（门店/业务员端，仅登录用户）：
 * - scene 映射固定前缀 store/ payment/ return/ delivery/，对象 key 由服务端 prefix + yyyyMMdd + "/" + UUID + ext 生成；
 * - 严格校验 MIME 与文件魔数（仅 JPEG/PNG/WEBP，拒绝 SVG/HTML/JS/PDF 等），文件大小 <= 5MB；
 * - 忽略客户端原始文件名，严禁路径穿越或前端自定义目录。
 */
@Service
public class FileUploadService {

    private static final long MAX_FILE_SIZE = 5L * 1024 * 1024;
    private static final ZoneId ZONE_SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter DATE_DIR = DateTimeFormatter.BASIC_ISO_DATE;
    private static final String DAILY_QUOTA_KEY_PREFIX = "upload:daily:";
    private static final Duration QUOTA_TTL = Duration.ofDays(2);

    private static final Map<String, String> MIME_TO_EXTENSION = Map.of(
            "image/jpeg", ".jpg",
            "image/png", ".png",
            "image/webp", ".webp");

    private final ObjectStorageSpi objectStorage;
    private final StringRedisTemplate stringRedisTemplate;
    private final int dailyLimit;

    public FileUploadService(ObjectStorageSpi objectStorage, StringRedisTemplate stringRedisTemplate,
                             @Value("${app.upload.daily-limit:200}") int dailyLimit) {
        this.objectStorage = objectStorage;
        this.stringRedisTemplate = stringRedisTemplate;
        this.dailyLimit = dailyLimit;
    }

    public FileUploadVo upload(Long userId, MultipartFile file, String sceneRaw) {
        FileUploadScene scene = parseScene(sceneRaw);
        if (file == null || file.isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "上传文件不能为空");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "文件大小不能超过 5MB");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (java.io.IOException e) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "读取上传文件失败");
        }
        if (bytes.length == 0) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "上传文件不能为空");
        }
        if (bytes.length > MAX_FILE_SIZE) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "文件大小不能超过 5MB");
        }
        String mime = normalizeMime(file.getContentType());
        String expectedExtension = MIME_TO_EXTENSION.get(mime);
        if (expectedExtension == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "仅支持 JPEG/PNG/WEBP 图片");
        }
        String detectedExtension = detectExtension(bytes);
        if (detectedExtension == null || !detectedExtension.equals(expectedExtension)) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "文件内容与类型不符或不受支持");
        }
        String dateDir = LocalDate.now(ZONE_SHANGHAI).format(DATE_DIR);
        enforceDailyQuota(userId, dateDir);
        String filename = UUID.randomUUID().toString().replace("-", "") + detectedExtension;
        String key = scene.prefix() + dateDir + "/" + filename;
        String storedKey;
        try {
            storedKey = objectStorage.putObject(key, bytes, mime);
        } catch (RuntimeException e) {
            // 存储失败回滚本次配额计数，避免用户因平台故障损失当日上传次数
            rollbackQuota(userId, dateDir);
            throw e;
        }
        return new FileUploadVo(storedKey);
    }

    /**
     * 单用户每日上传次数配额（Redis INCR + 2 天 TTL，默认 200 次/日，可配 app.upload.daily-limit）。
     * dailyLimit <= 0 表示不启用配额限制（用于运维显式关闭）。
     */
    private void enforceDailyQuota(Long userId, String dateDir) {
        if (userId == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "无法识别当前登录用户");
        }
        if (dailyLimit <= 0) {
            return;
        }
        String quotaKey = quotaKey(userId, dateDir);
        Long used = stringRedisTemplate.opsForValue().increment(quotaKey);
        if (used != null && used == 1L) {
            stringRedisTemplate.expire(quotaKey, QUOTA_TTL);
        }
        if (used == null || used > dailyLimit) {
            throw new BizException(CommonErrorCode.RATE_LIMITED, "今日上传次数已达上限，请明日再试");
        }
    }

    private void rollbackQuota(Long userId, String dateDir) {
        if (dailyLimit <= 0 || userId == null) {
            return;
        }
        String quotaKey = quotaKey(userId, dateDir);
        Long remaining = stringRedisTemplate.opsForValue().decrement(quotaKey);
        if (remaining == null || remaining <= 0) {
            stringRedisTemplate.delete(quotaKey);
        }
    }

    private static String quotaKey(Long userId, String dateDir) {
        return DAILY_QUOTA_KEY_PREFIX + userId + ":" + dateDir;
    }

    private static FileUploadScene parseScene(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "scene 不能为空");
        }
        try {
            return FileUploadScene.valueOf(raw.trim());
        } catch (IllegalArgumentException e) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "scene 不合法");
        }
    }

    private static String normalizeMime(String contentType) {
        if (contentType == null) {
            return "";
        }
        String mime = contentType.trim().toLowerCase(Locale.ROOT);
        int semicolon = mime.indexOf(';');
        if (semicolon >= 0) {
            mime = mime.substring(0, semicolon).trim();
        }
        return mime;
    }

    private static String detectExtension(byte[] bytes) {
        if (isJpeg(bytes)) {
            return ".jpg";
        }
        if (isPng(bytes)) {
            return ".png";
        }
        if (isWebp(bytes)) {
            return ".webp";
        }
        return null;
    }

    private static boolean isJpeg(byte[] bytes) {
        return bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF;
    }

    private static boolean isPng(byte[] bytes) {
        return bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89
                && bytes[1] == 0x50
                && bytes[2] == 0x4E
                && bytes[3] == 0x47
                && bytes[4] == 0x0D
                && bytes[5] == 0x0A
                && bytes[6] == 0x1A
                && bytes[7] == 0x0A;
    }

    private static boolean isWebp(byte[] bytes) {
        return bytes.length >= 12
                && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P';
    }
}
