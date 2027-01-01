package com.beverage.platform.invoice.service;

import java.time.LocalDateTime;
import java.time.ZoneId;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.beverage.platform.common.enums.InvoiceRequestStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.invoice.dto.InvoiceRequestVo;
import com.beverage.platform.invoice.entity.InvoiceRequest;
import com.beverage.platform.invoice.error.InvoiceErrorCode;
import com.beverage.platform.invoice.mapper.InvoiceRequestMapper;

import tools.jackson.databind.json.JsonMapper;

/**
 * 开票申请终态落库短事务（独立 Service 保证 @Transactional 代理生效；对象存储上传在事务之外完成）。
 * ISSUED 为终态，任何再次开票操作一律 409 INVOICE_409_001。
 */
@Service
public class InvoiceTxService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final InvoiceRequestMapper requestMapper;
    private final InvoiceOrderAmountGuard orderAmountGuard;
    private final JsonMapper jsonMapper;

    public InvoiceTxService(InvoiceRequestMapper requestMapper, InvoiceOrderAmountGuard orderAmountGuard,
                            JsonMapper jsonMapper) {
        this.requestMapper = requestMapper;
        this.orderAmountGuard = orderAmountGuard;
        this.jsonMapper = jsonMapper;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InvoiceRequestVo markIssued(Long requestId, String invoiceNo, String invoicePdfKey, Long operatorId) {
        InvoiceRequest req = requestId == null ? null : requestMapper.selectByIdForUpdate(requestId);
        if (req == null) {
            throw new BizException(InvoiceErrorCode.TITLE_NOT_FOUND, "开票申请不存在");
        }
        if (!InvoiceRequestStatus.PROCESSING.name().equals(req.getStatus())) {
            throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID);
        }
        orderAmountGuard.ensureStillInvoiceable(req);
        int affected = requestMapper.markIssued(req.getId(), InvoiceRequestStatus.PROCESSING.name(),
                InvoiceRequestStatus.ISSUED.name(), invoiceNo, invoicePdfKey, operatorId, LocalDateTime.now(ZONE));
        if (affected != 1) {
            throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID);
        }
        return InvoiceServiceImplSupport.toVo(requestMapper.selectById(req.getId()), jsonMapper);
    }
}
