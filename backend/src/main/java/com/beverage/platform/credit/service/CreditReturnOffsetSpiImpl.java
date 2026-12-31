package com.beverage.platform.credit.service;

import org.springframework.stereotype.Service;

import com.beverage.platform.common.spi.CreditPrepayDepositCommand;
import com.beverage.platform.common.spi.CreditReturnOffsetCommand;
import com.beverage.platform.common.spi.CreditReturnOffsetSpi;
import com.beverage.platform.credit.facade.CreditFacade;
import com.beverage.platform.credit.facade.PrepayDepositCommand;
import com.beverage.platform.credit.facade.ReturnOffsetCommand;

/**
 * CreditReturnOffsetSpi 实现：内部委托 CreditFacade.offsetReturnAgainstOrderBill 与 depositToPrepay，
 * 供 order 售后退货模块通过 common.spi 调用（避免 order -> credit 循环依赖）。
 */
@Service
public class CreditReturnOffsetSpiImpl implements CreditReturnOffsetSpi {

    private final CreditFacade creditFacade;

    public CreditReturnOffsetSpiImpl(CreditFacade creditFacade) {
        this.creditFacade = creditFacade;
    }

    @Override
    public void offsetReturnAgainstOrderBill(CreditReturnOffsetCommand command) {
        creditFacade.offsetReturnAgainstOrderBill(new ReturnOffsetCommand(command.returnId(), command.orderId(),
                command.storeId(), command.amount(), command.operatorId(), command.remark()));
    }

    @Override
    public void depositToPrepay(CreditPrepayDepositCommand command) {
        creditFacade.depositToPrepay(new PrepayDepositCommand(command.storeId(), command.amount(),
                command.bizType(), command.bizId(), command.bizNo(), command.operatorId(), command.remark(),
                command.idempotentKey()));
    }
}
