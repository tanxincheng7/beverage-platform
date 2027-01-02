package com.beverage.platform.job.scheduler;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.credit.facade.CreditMaintenanceFacade;
import com.beverage.platform.customer.facade.CustomerMaintenanceFacade;
import com.beverage.platform.dist.facade.DistMaintenanceFacade;
import com.beverage.platform.job.reconcile.ReconcileReportVo;
import com.beverage.platform.job.reconcile.ReconciliationService;
import com.beverage.platform.order.facade.OrderMaintenanceFacade;
import com.beverage.platform.payment.facade.PaymentCompensationFacade;

/**
 * 平台维护定时任务（Sprint 1 M4 红队审查 BLOCKER 修复：落地 job 调度 relay，让支付/退款 Outbox 补偿、
 * 订单超时关单/自动收货、客户公海回收真正按周期运行）。
 *
 * 多实例并发防护：每个任务入口以 MySQL GET_LOCK('job:&lt;name&gt;', 0) 抢锁，抢不到直接跳过本轮；
 * GET_LOCK 与 RELEASE_LOCK 在同一物理连接上执行并在 finally 中释放，避免死锁与连接泄漏。
 * 测试环境 app.jobs.enabled=false 关闭调度注解注册，集成测试可直接调用各 run* 方法验证。
 */
@Component
public class PlatformMaintenanceScheduler {

    private static final Logger log = LoggerFactory.getLogger(PlatformMaintenanceScheduler.class);

    public static final String LOCK_PAY_COMPENSATE = "job:payment-compensate";
    public static final String LOCK_REFUND_COMPENSATE = "job:refund-compensate";
    public static final String LOCK_LATE_PAY_COMPENSATE = "job:late-payment-refund-compensate";
    public static final String LOCK_ORDER_TIMEOUT_CANCEL = "job:order-timeout-cancel";
    public static final String LOCK_ORDER_AUTO_RECEIVE = "job:order-auto-receive";
    public static final String LOCK_CUSTOMER_PUBLIC_SEA = "job:customer-public-sea-reclaim";
    public static final String LOCK_CREDIT_OVERDUE_SCAN = "job:credit-overdue-scan";
    public static final String LOCK_CREDIT_REPAY_REMIND = "job:credit-repay-remind";
    public static final String LOCK_DIST_COMMISSION_UNLOCK = "job:dist-commission-unlock";
    public static final String LOCK_RECONCILE = "job:reconcile";

    private final DataSource dataSource;
    private final PaymentCompensationFacade paymentCompensationFacade;
    private final OrderMaintenanceFacade orderMaintenanceFacade;
    private final CustomerMaintenanceFacade customerMaintenanceFacade;
    private final CreditMaintenanceFacade creditMaintenanceFacade;
    private final DistMaintenanceFacade distMaintenanceFacade;
    private final ReconciliationService reconciliationService;

    public PlatformMaintenanceScheduler(DataSource dataSource,
                                        PaymentCompensationFacade paymentCompensationFacade,
                                        OrderMaintenanceFacade orderMaintenanceFacade,
                                        CustomerMaintenanceFacade customerMaintenanceFacade,
                                        CreditMaintenanceFacade creditMaintenanceFacade,
                                        DistMaintenanceFacade distMaintenanceFacade,
                                        ReconciliationService reconciliationService) {
        this.dataSource = dataSource;
        this.paymentCompensationFacade = paymentCompensationFacade;
        this.orderMaintenanceFacade = orderMaintenanceFacade;
        this.customerMaintenanceFacade = customerMaintenanceFacade;
        this.creditMaintenanceFacade = creditMaintenanceFacade;
        this.distMaintenanceFacade = distMaintenanceFacade;
        this.reconciliationService = reconciliationService;
    }

    // ---------- 每 2 分钟：PAYING 支付单主动查单补偿 ----------

    @Scheduled(fixedDelayString = "${app.jobs.payment-compensate-ms:120000}",
            initialDelayString = "${app.jobs.initial-delay-ms:60000}")
    public void scheduledCompensatePayments() {
        runCompensatePayments();
    }

    public boolean runCompensatePayments() {
        return runWithLock(LOCK_PAY_COMPENSATE,
                () -> paymentCompensationFacade.compensateStalePayments(LocalDateTime.now()));
    }

    // ---------- 每 2 分钟：PENDING/PROCESSING 退款单补偿 ----------

    @Scheduled(fixedDelayString = "${app.jobs.refund-compensate-ms:120000}",
            initialDelayString = "${app.jobs.initial-delay-ms:60000}")
    public void scheduledCompensateRefunds() {
        runCompensateRefunds();
    }

    public boolean runCompensateRefunds() {
        return runWithLock(LOCK_REFUND_COMPENSATE,
                () -> paymentCompensationFacade.compensateStaleRefunds(LocalDateTime.now()));
    }

    // ---------- 每 5 分钟：迟到/异常支付漏建退款单兜底扫描 ----------

    @Scheduled(fixedDelayString = "${app.jobs.late-pay-compensate-ms:300000}",
            initialDelayString = "${app.jobs.initial-delay-ms:60000}")
    public void scheduledCompensateLatePaidPayments() {
        runCompensateLatePaidPayments();
    }

    public boolean runCompensateLatePaidPayments() {
        return runWithLock(LOCK_LATE_PAY_COMPENSATE,
                () -> paymentCompensationFacade.compensateLatePaidPaymentsWithoutRefund());
    }

    // ---------- 每 1 分钟：订单超时关单 ----------

    @Scheduled(fixedDelayString = "${app.jobs.order-timeout-cancel-ms:60000}",
            initialDelayString = "${app.jobs.initial-delay-ms:60000}")
    public void scheduledCancelExpiredOrders() {
        runCancelExpiredOrders();
    }

    public boolean runCancelExpiredOrders() {
        return runWithLock(LOCK_ORDER_TIMEOUT_CANCEL,
                () -> orderMaintenanceFacade.cancelExpiredOrders(LocalDateTime.now()));
    }

    // ---------- 每 10 分钟：自动收货 ----------

    @Scheduled(fixedDelayString = "${app.jobs.order-auto-receive-ms:600000}",
            initialDelayString = "${app.jobs.initial-delay-ms:60000}")
    public void scheduledAutoReceiveExpiredOrders() {
        runAutoReceiveExpiredOrders();
    }

    public boolean runAutoReceiveExpiredOrders() {
        return runWithLock(LOCK_ORDER_AUTO_RECEIVE,
                () -> orderMaintenanceFacade.autoReceiveExpiredOrders(LocalDateTime.now()));
    }

    // ---------- 每日 03:00：客户公海回收 ----------

    @Scheduled(cron = "0 0 3 * * *", zone = "Asia/Shanghai")
    public void scheduledReclaimPublicSea() {
        runReclaimPublicSea();
    }

    public boolean runReclaimPublicSea() {
        return runWithLock(LOCK_CUSTOMER_PUBLIC_SEA,
                () -> customerMaintenanceFacade.reclaimExpiredStores(LocalDateTime.now()));
    }

    // ---------- 每日 00:05：赊销逾期扫描与锁单 ----------

    @Scheduled(cron = "0 5 0 * * *", zone = "Asia/Shanghai")
    public void scheduledCreditOverdueScan() {
        runCreditOverdueScan();
    }

    public boolean runCreditOverdueScan() {
        return runWithLock(LOCK_CREDIT_OVERDUE_SCAN, () -> creditMaintenanceFacade.scanOverdueAccounts());
    }

    // ---------- 每日 08:00：赊销到期催收提醒（T-3 / T-0 / OVERDUE） ----------

    @Scheduled(cron = "0 10 8 * * *", zone = "Asia/Shanghai")
    public void scheduledCreditRepayRemind() {
        runCreditRepayRemind();
    }

    public boolean runCreditRepayRemind() {
        return runWithLock(LOCK_CREDIT_REPAY_REMIND, () -> creditMaintenanceFacade.sendRepaymentReminders());
    }

    // ---------- 每日 00:15：佣金售后期满解锁 ----------

    @Scheduled(cron = "0 15 0 * * *", zone = "Asia/Shanghai")
    public void scheduledUnlockCommissions() {
        runUnlockCommissions();
    }

    public boolean runUnlockCommissions() {
        return runWithLock(LOCK_DIST_COMMISSION_UNLOCK, () -> distMaintenanceFacade.unlockAvailableCommissions());
    }

    // ---------- 每日 04:00：只读资金/库存守恒巡检（异常时发送告警，不修改账本） ----------

    @Scheduled(cron = "0 0 4 * * *", zone = "Asia/Shanghai")
    public void scheduledReconcile() {
        runReconcile();
    }

    public boolean runReconcile() {
        return runWithLock(LOCK_RECONCILE, () -> reconciliationService.reconcile());
    }

    /** 手动触发（与定时任务共用 GET_LOCK('job:reconcile', 0)，锁冲突时返回 409 COMMON_409_001） */
    public ReconcileReportVo reconcileNow() {
        ReconcileReportVo[] holder = new ReconcileReportVo[1];
        RuntimeException[] failure = new RuntimeException[1];
        boolean acquired = runWithLock(LOCK_RECONCILE, () -> {
            try {
                holder[0] = reconciliationService.reconcile();
            } catch (RuntimeException e) {
                failure[0] = e;
                throw e;
            }
        });
        if (!acquired) {
            throw new BizException(CommonErrorCode.CONFLICT, "对账巡检任务正在执行，请稍后重试");
        }
        if (failure[0] != null) {
            throw failure[0];
        }
        if (holder[0] == null) {
            throw new BizException(CommonErrorCode.INTERNAL_ERROR, "对账巡检执行失败");
        }
        return holder[0];
    }

    /**
     * MySQL GET_LOCK 互斥执行：同一连接加锁 → 执行任务 → finally RELEASE_LOCK。
     * @return true 表示抢锁成功并执行了任务；false 表示其他实例持锁/连接失败而跳过本轮
     */
    private boolean runWithLock(String lockName, Runnable action) {
        try (Connection connection = dataSource.getConnection()) {
            boolean acquired = false;
            try (PreparedStatement lockStmt = connection.prepareStatement("SELECT GET_LOCK(?, 0)")) {
                lockStmt.setString(1, lockName);
                try (ResultSet rs = lockStmt.executeQuery()) {
                    acquired = rs.next() && rs.getInt(1) == 1;
                }
            }
            if (!acquired) {
                log.info("scheduled job skipped, lock not acquired lock={}", lockName);
                return false;
            }
            try {
                action.run();
            } catch (RuntimeException e) {
                log.error("scheduled job failed lock={} error={}", lockName, e.getMessage());
            } finally {
                try (PreparedStatement releaseStmt = connection.prepareStatement("SELECT RELEASE_LOCK(?)")) {
                    releaseStmt.setString(1, lockName);
                    try (ResultSet rs = releaseStmt.executeQuery()) {
                        if (rs.next()) {
                            log.debug("scheduled job lock released lock={} result={}", lockName, rs.getInt(1));
                        }
                    }
                } catch (SQLException e) {
                    log.warn("scheduled job release lock failed lock={}", lockName);
                }
            }
            return true;
        } catch (SQLException e) {
            log.error("scheduled job lock connection failed lock={}", lockName);
            return false;
        }
    }
}
