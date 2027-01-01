package com.beverage.platform.invoice.service;

import java.util.ArrayList;
import java.util.List;

import com.beverage.platform.invoice.dto.InvoiceRequestVo;
import com.beverage.platform.invoice.entity.InvoiceRequest;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 开票申请视图装配工具 */
final class InvoiceServiceImplSupport {

    private InvoiceServiceImplSupport() {
    }

    static InvoiceRequestVo toVo(InvoiceRequest r, JsonMapper jsonMapper) {
        List<Long> ids = new ArrayList<>();
        if (r.getOrderIds() != null && !r.getOrderIds().isBlank()) {
            try {
                Long[] parsed = jsonMapper.readValue(r.getOrderIds(), Long[].class);
                if (parsed != null) {
                    ids = new ArrayList<>(List.of(parsed));
                }
            } catch (RuntimeException ignored) {
                ids = new ArrayList<>();
            }
        }
        JsonNode titleSnapshot = null;
        if (r.getTitleSnapshot() != null && !r.getTitleSnapshot().isBlank()) {
            try {
                titleSnapshot = jsonMapper.readTree(r.getTitleSnapshot());
            } catch (RuntimeException ignored) {
                titleSnapshot = null;
            }
        }
        return InvoiceRequestVo.from(r, ids, titleSnapshot);
    }
}
