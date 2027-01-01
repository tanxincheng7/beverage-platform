package com.beverage.platform.common.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.ObjectStorageSpi;

/**
 * 对象存储本地磁盘实现：dev/test 写临时目录；prod 未配置真实 OSS 时仅告警并回退本地目录。
 * 严禁硬编码任何云 OSS 密钥；key 必须为相对路径且经规范化后位于存储根目录内，防止路径穿越。
 */
@Component
public class LocalDiskObjectStorageImpl implements ObjectStorageSpi {

    private static final Logger log = LoggerFactory.getLogger(LocalDiskObjectStorageImpl.class);

    private final Path rootDir;

    public LocalDiskObjectStorageImpl(
            @Value("${app.storage.local-dir:${java.io.tmpdir}/beverage-platform-objects}") String localDir,
            @Value("${app.storage.type:local}") String storageType) {
        if (storageType != null && !storageType.isBlank() && !"local".equalsIgnoreCase(storageType.trim())) {
            log.warn("object storage type {} is not configured with real OSS credentials, fallback to local disk",
                    storageType);
        }
        this.rootDir = Paths.get(localDir).toAbsolutePath().normalize();
    }

    @Override
    public String putObject(String key, byte[] bytes, String contentType) {
        Path target = resolveSafe(key);
        if (bytes == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "对象内容不能为空");
        }
        try {
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.write(target, bytes);
            return normalizeKey(key);
        } catch (IOException e) {
            log.error("object storage write failed key={}", key, e);
            throw new BizException(CommonErrorCode.INTERNAL_ERROR, "文件存储失败");
        }
    }

    @Override
    public byte[] getObject(String key) {
        Path target = resolveSafe(key);
        if (!Files.exists(target) || !Files.isRegularFile(target)) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "对象不存在");
        }
        try {
            return Files.readAllBytes(target);
        } catch (IOException e) {
            log.error("object storage read failed key={}", key, e);
            throw new BizException(CommonErrorCode.INTERNAL_ERROR, "文件读取失败");
        }
    }

    @Override
    public void deleteObject(String key) {
        Path target = resolveSafe(key);
        try {
            // 文件不存在视为幂等成功
            Files.deleteIfExists(target);
        } catch (IOException e) {
            log.error("object storage delete failed key={}", key, e);
            throw new BizException(CommonErrorCode.INTERNAL_ERROR, "文件删除失败");
        }
    }

    private Path resolveSafe(String key) {
        String normalized = normalizeKey(key);
        Path target = rootDir.resolve(normalized).normalize();
        if (!target.startsWith(rootDir)) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "非法对象路径");
        }
        return target;
    }

    private static String normalizeKey(String key) {
        if (key == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "对象 key 不能为空");
        }
        String trimmed = key.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("/") || trimmed.contains("\\") || trimmed.contains(":")
                || trimmed.contains("..")) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "非法对象路径");
        }
        for (String segment : trimmed.split("/")) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "非法对象路径");
            }
        }
        return trimmed;
    }
}
