package com.beverage.platform.credit.facade;

import java.util.List;

/**
 * 赊销/预存款对外 Facade（供后续 return / dist 等模块调用；禁止其他模块直接依赖 credit 内部 service/mapper/entity）。
 */
public interface CreditFacade {

    /** 预存款正向入账（幂等键唯一；重复键幂等返回当前账户） */
    PrepayAccountSnapshot depositToPrepay(PrepayDepositCommand command);

    /** 查询门店预存款账户快照（无账户返回余额 0） */
    PrepayAccountSnapshot getPrepayAccount(Long storeId);

    /** 查询门店预存款流水（按 id DESC，最多 200 条） */
    List<PrepayLedgerSnapshot> listPrepayLedgers(Long storeId);

    /** 赊销退货冲抵原订单账单欠款（防负欠款；已结清或超出部分转预存款；幂等键 credit:return:{returnId}） */
    ReturnOffsetResult offsetReturnAgainstOrderBill(ReturnOffsetCommand command);
}
