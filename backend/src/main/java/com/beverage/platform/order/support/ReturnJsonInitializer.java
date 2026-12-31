package com.beverage.platform.order.support;

import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

/** 将共享 JsonMapper 注入 ReturnJson 静态辅助（VO 静态 from 方法使用）。 */
@Component
public class ReturnJsonInitializer {

    public ReturnJsonInitializer(JsonMapper jsonMapper) {
        ReturnJson.setJsonMapper(jsonMapper);
    }
}
