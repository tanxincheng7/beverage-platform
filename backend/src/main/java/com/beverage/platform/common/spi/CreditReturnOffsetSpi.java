package com.beverage.platform.common.spi;

/**
 * 赊销/预存款售后退货 SPI（common 侧接口，由 credit 模块实现，内部委托 CreditFacade；
 * 防止 order -> credit 反向依赖，credit 已依赖 order）。
 */
public interface CreditReturnOffsetSpi {

    /** 赊销退货冲抵账单欠款（已结清/超出部分由 credit 自动转入预存款，严禁负欠款） */
    void offsetReturnAgainstOrderBill(CreditReturnOffsetCommand command);

    /** 正向预存款入账（幂等键唯一；对公已核销单售后退预存等） */
    void depositToPrepay(CreditPrepayDepositCommand command);
}
