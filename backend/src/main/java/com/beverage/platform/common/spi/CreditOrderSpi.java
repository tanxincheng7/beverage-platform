package com.beverage.platform.common.spi;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单域对赊销模块的 SPI（由 Sprint 2 credit 模块实现；本任务无默认实现，缺失时严禁静默伪造通过）。
 * 实现方必须保证：
 * - freezeForConfirm：事务内二次校验授信账户 status == 'NORMAL'（含重新逾期判定）且可用额度足额，原子冻结额度；
 *   不满足时抛出对应授信错误码（如 CREDIT_409_002 / CREDIT_409_003）。
 * - releaseFrozen：取消/秒退时释放该订单冻结额度（幂等）。
 * - onOrderShipped：出库发货通知（月结账单切账基准 shipped_at）。
 */
public interface CreditOrderSpi {

    CreditFreezeResult freezeForConfirm(Long orderId, Long storeId, BigDecimal amount, Long confirmUserId);

    void releaseFrozen(Long orderId, String reason);

    void onOrderShipped(Long orderId, Long storeId, BigDecimal amount, LocalDateTime shippedAt);
}
