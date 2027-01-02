package com.beverage.platform.common.api;

import java.util.List;

/**
 * 后台分页响应结构：records 当前页数据，total 满足条件的总记录数，page 从 1 开始。
 */
public record PageResultVo<T>(List<T> records, long total, int page, int size) {
}
