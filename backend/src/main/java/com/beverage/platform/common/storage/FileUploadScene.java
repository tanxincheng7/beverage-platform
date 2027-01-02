package com.beverage.platform.common.storage;

/**
 * 受控图片上传场景：场景与固定对象前缀一一映射，前端不得自定义目录或文件名。
 */
public enum FileUploadScene {

    STORE_CERT("store/"),
    PAYMENT_PROOF("payment/"),
    RETURN_DAMAGE("return/"),
    DELIVERY_PROOF("delivery/");

    private final String prefix;

    FileUploadScene(String prefix) {
        this.prefix = prefix;
    }

    public String prefix() {
        return prefix;
    }
}
