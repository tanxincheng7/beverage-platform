package com.beverage.platform.order.support;

import java.util.List;

import tools.jackson.databind.json.JsonMapper;

/** 退货 JSON 列（evidence_images / image_urls）序列化辅助（静态持有共享 JsonMapper）。 */
public final class ReturnJson {

    private static volatile JsonMapper jsonMapper;

    private ReturnJson() {
    }

    public static void setJsonMapper(JsonMapper mapper) {
        jsonMapper = mapper;
    }

    public static String writeList(List<String> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        return jsonMapper.writeValueAsString(values);
    }

    public static List<String> parseList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            String[] parsed = jsonMapper.readValue(json, String[].class);
            return parsed == null ? List.of() : List.of(parsed);
        } catch (RuntimeException e) {
            return List.of();
        }
    }
}
