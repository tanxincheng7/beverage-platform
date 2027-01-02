package com.beverage.platform.common.storage;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.beverage.platform.common.enums.RoleCode;
import com.beverage.platform.common.exception.AuthErrorCode;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.storage.SecureFilePreviewService.PreviewFile;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.annotation.SaMode;
import cn.dev33.satoken.stp.StpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 后台业务对象安全预览/下载接口：必须登录且具备后台读取角色；白名单前缀/扩展名校验 + 路径穿越防护 + nosniff。
 */
@Tag(name = "Admin File 安全文件预览")
@RestController
@RequestMapping("/api/v1/admin/files")
public class AdminFilePreviewController {

    private final SecureFilePreviewService secureFilePreviewService;

    public AdminFilePreviewController(SecureFilePreviewService secureFilePreviewService) {
        this.secureFilePreviewService = secureFilePreviewService;
    }

    @Operation(summary = "业务对象安全预览/下载（按对象前缀校验最小角色矩阵；图片 inline、PDF 等 attachment，禁用 MIME 嗅探）")
    @SaCheckRole(value = {"SUPER_ADMIN", "ADMIN", "FINANCE", "WAREHOUSE", "SALES_MANAGER"}, mode = SaMode.OR)
    @GetMapping("/preview")
    public ResponseEntity<byte[]> preview(@RequestParam("key") String key) {
        String validatedKey = secureFilePreviewService.validateKeyForPreview(key);
        Set<RoleCode> requiredRoles = secureFilePreviewService.requiredRolesForKey(validatedKey);
        boolean allowed = requiredRoles.stream().anyMatch(role -> StpUtil.hasRole(role.name()));
        if (!allowed) {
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
