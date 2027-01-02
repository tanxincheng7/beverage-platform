package com.beverage.platform.common.storage;

/**
 * 受控图片上传响应：仅返回服务端生成的对象 key。
 */
public record FileUploadVo(String key) {
}
