package com.beverage.platform.credit.facade;

import java.util.List;

import org.springframework.stereotype.Service;

import com.beverage.platform.credit.service.PrepayService;
import com.beverage.platform.credit.service.ReturnOffsetService;

/** CreditFacade 实现：委托 PrepayService / ReturnOffsetService（各自事务边界）。 */
@Service
public class CreditFacadeImpl implements CreditFacade {

    private final PrepayService prepayService;
    private final ReturnOffsetService returnOffsetService;

    public CreditFacadeImpl(PrepayService prepayService, ReturnOffsetService returnOffsetService) {
        this.prepayService = prepayService;
        this.returnOffsetService = returnOffsetService;
    }

    @Override
    public PrepayAccountSnapshot depositToPrepay(PrepayDepositCommand command) {
        return prepayService.deposit(command);
    }

    @Override
    public PrepayAccountSnapshot getPrepayAccount(Long storeId) {
        return prepayService.getAccount(storeId);
    }

    @Override
    public List<PrepayLedgerSnapshot> listPrepayLedgers(Long storeId) {
        return prepayService.listLedgers(storeId);
    }

    @Override
    public ReturnOffsetResult offsetReturnAgainstOrderBill(ReturnOffsetCommand command) {
        return returnOffsetService.offsetReturn(command);
    }
}
