package com.beverage.platform.order.dto;

import jakarta.validation.constraints.Size;

public record ConfirmDeliveryRequest(
        @Size(max = 255) String deliveryProofUrl) {
}
