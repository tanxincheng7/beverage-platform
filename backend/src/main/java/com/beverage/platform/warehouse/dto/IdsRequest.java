package com.beverage.platform.warehouse.dto;

import java.util.List;

import jakarta.validation.constraints.NotEmpty;

public record IdsRequest(
        @NotEmpty(message = "ids 不能为空") List<Long> ids) {
}
