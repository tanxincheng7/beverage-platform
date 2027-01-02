package com.beverage.platform.common.storage;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.beverage.platform.common.api.ApiResult;

import cn.dev33.satoken.stp.StpUtil;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 受控图片上传接口（需登录；全局 Sa-Token 拦截器校验）。场景固定前缀，校验 MIME + 魔数，≤5MB。
 */
@Tag(name = "File Upload 受控图片上传")
@RestController
@RequestMapping("/api/v1/files")
public class FileUploadController {

    private final FileUploadService fileUploadService;

    public FileUploadController(FileUploadService fileUploadService) {
        this.fileUploadService = fileUploadService;
    }

    @Operation(summary = "受控图片上传（scene=STORE_CERT/PAYMENT_PROOF/RETURN_DAMAGE/DELIVERY_PROOF，仅 JPEG/PNG/WEBP ≤5MB）")
    @PostMapping("/upload")
    public ApiResult<FileUploadVo> upload(@RequestParam(value = "file", required = false) MultipartFile file,
                                          @RequestParam(value = "scene", required = false) String scene) {
        return ApiResult.ok(fileUploadService.upload(StpUtil.getLoginIdAsLong(), file, scene));
    }
}
