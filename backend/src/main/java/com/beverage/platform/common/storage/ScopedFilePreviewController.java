package com.beverage.platform.common.storage;

import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.exception.AuthErrorCode;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.storage.SecureFilePreviewService.PreviewFile;

import cn.dev33.satoken.stp.StpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 门店/业务员端受控文件预览：需登录 + key 白名单校验（400）+ 记录归属校验（403 AUTH_403_001）。
 * 未命中归属或前缀不开放统一返回 403 并记录安全告警，避免通过错误码枚举他人对象 key。
 */
@Tag(name = "File 门店/业务员端受控文件预览")
@RestController
@RequestMapping("/api/v1/files")
public class ScopedFilePreviewController {

    private static final Logger log = LoggerFactory.getLogger(ScopedFilePreviewController.class);

    private final SecureFilePreviewService secureFilePreviewService;
    private final StoreFileOwnershipService ownershipService;

    public ScopedFilePreviewController(SecureFilePreviewService secureFilePreviewService,
                                       StoreFileOwnershipService ownershipService) {
        this.secureFilePreviewService = secureFilePreviewService;
        this.ownershipService = ownershipService;
    }

    @Operation(summary = "门店/业务员受控文件预览（按数据库记录归属校验；未命中归属统一 403）")
    @GetMapping("/preview")
    public ResponseEntity<byte[]> preview(@RequestParam("key") String key) {
        Long userId = StpUtil.getLoginIdAsLong();
        String validatedKey = secureFilePreviewService.validateKeyForPreview(key);
        boolean allowed = ownershipService.canAccess(userId, validatedKey);
        if (!allowed) {
            log.warn("security alert file preview denied userId={} prefix={}",
                    userId, StoreFileOwnershipService.prefixOf(validatedKey));
            throw new BizException(AuthErrorCode.NO_PERMISSION);
        }
        PreviewFile file = secureFilePreviewService.loadByValidatedKey(validatedKey);
        ContentDisposition disposition = (file.inline() ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(file.filename(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore())
                .body(file.content());
    }
}
