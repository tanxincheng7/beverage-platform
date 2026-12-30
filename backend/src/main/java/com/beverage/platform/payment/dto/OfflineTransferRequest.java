package com.beverage.platform.payment.dto;

import java.time.LocalDateTime;
import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 对公转账回单上传请求 */
public record OfflineTransferRequest(
        @NotNull Long orderId,
        @NotEmpty @Size(max = 9) List<@NotBlank @Size(max = 255) String> receiptUrls,
        @Size(max = 128) String payerAccountName,
        @Size(max = 64) String payerAccountNo,
        @NotNull LocalDateTime paidOfflineTime,
        @Size(max = 128) String bankRemark) {
}
