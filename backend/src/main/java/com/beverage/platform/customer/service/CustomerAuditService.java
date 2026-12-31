package com.beverage.platform.customer.service;

import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.CustomerAuditBizType;
import com.beverage.platform.customer.entity.CustomerAuditLog;
import com.beverage.platform.customer.mapper.CustomerAuditLogMapper;

import tools.jackson.databind.json.JsonMapper;

/**
 * 客户域操作审计写入（biz_customer_audit_log 只增不删）。
 */
@Component
public class CustomerAuditService {

    private final CustomerAuditLogMapper customerAuditLogMapper;
    private final JsonMapper jsonMapper;

    public CustomerAuditService(CustomerAuditLogMapper customerAuditLogMapper, JsonMapper jsonMapper) {
        this.customerAuditLogMapper = customerAuditLogMapper;
        this.jsonMapper = jsonMapper;
    }

    public void record(CustomerAuditBizType bizType, Long storeId, Long targetUserId, Long operatorId, Object detail) {
        CustomerAuditLog log = new CustomerAuditLog();
        log.setId(IdWorker.getId());
        log.setBizType(bizType.name());
        log.setStoreId(storeId);
        log.setTargetUserId(targetUserId);
        log.setOperatorId(operatorId);
        log.setDetail(detail == null ? null : jsonMapper.writeValueAsString(detail));
        customerAuditLogMapper.insert(log);
    }
}
