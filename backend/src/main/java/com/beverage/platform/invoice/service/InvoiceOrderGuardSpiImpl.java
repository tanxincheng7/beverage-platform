package com.beverage.platform.invoice.service;

import org.springframework.stereotype.Component;

import com.beverage.platform.common.spi.InvoiceOrderGuardSpi;
import com.beverage.platform.invoice.mapper.InvoiceRequestOrderMapper;

@Component
public class InvoiceOrderGuardSpiImpl implements InvoiceOrderGuardSpi {

    private final InvoiceRequestOrderMapper requestOrderMapper;

    public InvoiceOrderGuardSpiImpl(InvoiceRequestOrderMapper requestOrderMapper) {
        this.requestOrderMapper = requestOrderMapper;
    }

    @Override
    public boolean hasActiveInvoiceRequest(Long orderId) {
        if (orderId == null) {
            return false;
        }
        return requestOrderMapper.countActiveByOrderId(orderId) > 0;
    }
}
