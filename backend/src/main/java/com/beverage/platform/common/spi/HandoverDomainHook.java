package com.beverage.platform.common.spi;

/**
 * 离职一键交接扩展钩子 SPI：Sprint 2 由 order / credit / dist 等模块实现（在途代下单、待结佣金、欠单迁移）。
 * 约定：实现类注册为 Spring Bean 即可被 HandoverService 按序调用；钩子运行在交接主事务内，
 * 抛出的任何异常都会导致整体回滚（严禁空吞异常或写入假数据）。
 */
public interface HandoverDomainHook {

    /** 扩展域标识（用于日志/审计，如 ASSISTED_ORDER / COMMISSION / CREDIT_DEBT） */
    String domain();

    /** 门店域迁移完成后在同一事务内被调用 */
    void onStoreHandover(HandoverContext context);
}
