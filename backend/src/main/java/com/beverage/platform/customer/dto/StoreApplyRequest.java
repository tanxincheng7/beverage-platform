package com.beverage.platform.customer.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 门店入驻提交请求（坐标统一 gcj02；coordinateSystem 仅允许缺省或显式 gcj02）。
 */
public record StoreApplyRequest(
        @NotBlank(message = "门店名称不能为空") @Size(max = 128) String storeName,
        @Size(max = 64) String contactName,
        @NotBlank(message = "联系电话不能为空") @Size(max = 20) String contactPhone,
        @NotBlank(message = "省份编码不能为空") @Size(max = 12) String provinceCode,
        @Size(max = 32) String provinceName,
        @NotBlank(message = "城市编码不能为空") @Size(max = 12) String cityCode,
        @Size(max = 32) String cityName,
        @Size(max = 12) String districtCode,
        @Size(max = 32) String districtName,
        @NotBlank(message = "详细地址不能为空") @Size(max = 255) String address,
        @NotNull(message = "经度不能为空") @DecimalMin(value = "-180.0") @DecimalMax(value = "180.0")
        @jakarta.validation.constraints.Digits(integer = 3, fraction = 6) BigDecimal lng,
        @NotNull(message = "纬度不能为空") @DecimalMin(value = "-90.0") @DecimalMax(value = "90.0")
        @jakarta.validation.constraints.Digits(integer = 2, fraction = 6) BigDecimal lat,
        String coordinateSystem,
        @Size(max = 255) String storefrontUrl,
        @Size(max = 255) String licenseUrl) {
}
