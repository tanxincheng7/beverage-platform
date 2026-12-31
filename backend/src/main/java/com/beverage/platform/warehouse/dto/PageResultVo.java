package com.beverage.platform.warehouse.dto;

import java.util.List;

public record PageResultVo<T>(List<T> records, long total, int page, int size) {
}
