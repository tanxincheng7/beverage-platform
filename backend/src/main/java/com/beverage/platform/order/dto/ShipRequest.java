package com.beverage.platform.order.dto;

import jakarta.validation.constraints.Size;

public record ShipRequest(
        @Size(max = 64) String logisticsNo,
        @Size(max = 64) String driverName,
        @Size(max = 32) String driverPlate) {
}
