package com.beverage.platform.customer.dto;

import jakarta.validation.constraints.Size;

/**
 * 门店资料更新请求（仅本店 OWNER，缺省字段保持不变；不接受 storeId / ownerUserId / authStatus 等归属字段）。
 */
public record StoreUpdateRequest(
        @Size(max = 128) String storeName,
        @Size(max = 64) String contactName,
        @Size(max = 20) String contactPhone,
        @Size(max = 255) String address,
        @Size(max = 255) String storefrontUrl,
        @Size(max = 255) String licenseUrl) {
}
