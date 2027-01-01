package com.beverage.platform.common.spi;

/**
 * 对象存储 SPI（SFA 拜访照片/水印图、发票 PDF 等二进制对象落盘）。
 * 生产可替换为云 OSS 实现；本地 dev/test 使用 {@code LocalDiskObjectStorageImpl}。
 */
public interface ObjectStorageSpi {

    /**
     * 写入对象并返回对象 key。
     *
     * @param key         相对对象 key（不得包含路径穿越）
     * @param bytes       文件字节
     * @param contentType MIME 类型
     */
    String putObject(String key, byte[] bytes, String contentType);

    /** 读取对象字节；对象不存在抛 404 COMMON_404_001 */
    byte[] getObject(String key);

    /**
     * 删除对象（补偿清理孤儿文件等场景）；对象不存在视为幂等成功、不得抛错。
     * key 仍须通过路径穿越防护校验。
     */
    void deleteObject(String key);
}
