package com.beverage.platform.job.reconcile;

import java.time.LocalDateTime;
import java.time.ZoneId;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 每日只读资金/库存守恒巡检：仅执行 SELECT 核验，不修改任何账本、库存或业务单据。
 * 告警在只读查询全部结束后调用（无数据库事务包裹，杜绝事务内远程 HTTP）。
 */
@Service
public class ReconciliationService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /** 1) 授信账户守恒：available = total_credit - used - frozen，且四列均不得为负 */
    private static final String SQL_CREDIT_ACCOUNT = """
            SELECT COUNT(*) FROM biz_credit_account
             WHERE deleted = 0
               AND (available_amount <> total_credit - used_amount - frozen_amount
                    OR total_credit < 0 OR used_amount < 0 OR frozen_amount < 0 OR available_amount < 0)
            """;

    /** 2) 授信欠款一致性：used_amount == SUM(未结清账单 unpaid_amount) */
    private static final String SQL_CREDIT_BILL = """
            SELECT COUNT(*) FROM biz_credit_account a
              LEFT JOIN (
                  SELECT account_id, COALESCE(SUM(unpaid_amount), 0.00) AS unpaid_sum
                    FROM biz_credit_bill
                   WHERE deleted = 0 AND status <> 'SETTLED'
                   GROUP BY account_id
              ) b ON b.account_id = a.id
             WHERE a.deleted = 0
               AND a.used_amount <> COALESCE(b.unpaid_sum, 0.00)
            """;

    /** 3) 分仓库存守恒：available = physical - locked，且各列均不得为负 */
    private static final String SQL_STOCK = """
            SELECT COUNT(*) FROM biz_warehouse_stock
             WHERE available_qty <> physical_qty - locked_qty
                OR physical_qty < 0 OR locked_qty < 0 OR available_qty < 0 OR scrap_qty < 0
            """;

    /**
     * 4) 佣金账户一致性：available_balance = 已解锁 EARN 及其 REVERSAL 净额 + ADJUST + PAYOUT 负数 - frozen_withdraw_amount。
     * 精确对照 dist 口径：未解锁 WAIT_* EARN 及其冲销不入账；已解锁 EARN 状态为 AVAILABLE/WITHDRAWN/LOCKED_CLAWBACK；
     * 提现冻结金额占用 available 并以 frozen_withdraw_amount 单列，PAYOUT 在打款时插入负数。
     */
    private static final String SQL_COMMISSION_ACCOUNT = """
            SELECT COUNT(*) FROM biz_commission_account a
              LEFT JOIN (
                  SELECT x.user_id,
                         SUM(CASE
                               WHEN x.entry_type = 'EARN'
                                    AND x.status IN ('AVAILABLE', 'WITHDRAWN', 'LOCKED_CLAWBACK')
                                 THEN x.commission_amount
                               WHEN x.entry_type = 'REVERSAL'
                                    AND p.status IN ('AVAILABLE', 'WITHDRAWN', 'LOCKED_CLAWBACK')
                                 THEN x.commission_amount
                               WHEN x.entry_type IN ('PAYOUT', 'ADJUST')
                                 THEN x.commission_amount
                               ELSE 0.00
                             END) AS net_amount
                    FROM biz_dist_commission_ledger x
                    LEFT JOIN biz_dist_commission_ledger p ON p.id = x.related_ledger_id
                   GROUP BY x.user_id
              ) l ON l.user_id = a.user_id
             WHERE a.available_balance <> ROUND(COALESCE(l.net_amount, 0.00) - a.frozen_withdraw_amount, 2)
            """;

    /**
     * 5a) 处于 MANUAL_REFUND 的资金悬挂：
     *   1) 未完结的 MANUAL_REFUND 退款单（防御性口径）；
     *   2) 对公已核销订单的售后已就绪（破损 APPROVED / 退货 GOODS_RECEIVED）但尚未由财务线下结算（refund_type IS NULL），
     *      实际走后台 offline-settle 的 PREPAY / MANUAL_REFUND 完结，属于待人工线下退款场景。
     */
    private static final String SQL_MANUAL_REFUND = """
            SELECT (
                (SELECT COUNT(*) FROM biz_refund_record
                  WHERE refund_type = 'MANUAL_REFUND'
                    AND status NOT IN ('SUCCESS', 'CLOSED'))
                +
                (SELECT COUNT(*) FROM biz_return_order r
                   JOIN biz_order o ON o.id = r.order_id
                  WHERE r.deleted = 0 AND o.deleted = 0
                    AND o.pay_channel = 'OFFLINE_TRANSFER'
                    AND o.offline_verify_status = 'VERIFIED'
                    AND r.refund_type IS NULL
                    AND ((r.return_type = 'RETURN_GOODS' AND r.status = 'GOODS_RECEIVED')
                         OR (r.return_type = 'DAMAGE_REFUND' AND r.status = 'APPROVED')))
            ) AS cnt
            """;

    /** 5b) 超过 24 小时仍未完结的 REFUNDING 订单 */
    private static final String SQL_REFUNDING_OVER_24H = """
            SELECT COUNT(*) FROM biz_order
             WHERE deleted = 0 AND status = 'REFUNDING'
               AND update_time < DATE_SUB(NOW(), INTERVAL 24 HOUR)
            """;

    /** 5c) 超过 5 次重试仍失败（retry_count >= 5 停止自动重试）的迟到退款单 */
    private static final String SQL_LATE_REFUND_EXHAUSTED = """
            SELECT COUNT(*) FROM biz_refund_record
             WHERE idempotent_key LIKE 'refund:late-pay:%'
               AND status = 'FAILED'
               AND retry_count >= 5
            """;

    private final JdbcTemplate jdbcTemplate;
    private final ReconciliationAlertClient alertClient;

    public ReconciliationService(JdbcTemplate jdbcTemplate, ReconciliationAlertClient alertClient) {
        this.jdbcTemplate = jdbcTemplate;
        this.alertClient = alertClient;
    }

    public ReconcileReportVo reconcile() {
        long creditAccount = count(SQL_CREDIT_ACCOUNT);
        long creditBill = count(SQL_CREDIT_BILL);
        long stock = count(SQL_STOCK);
        long commission = count(SQL_COMMISSION_ACCOUNT);
        long manualRefund = count(SQL_MANUAL_REFUND);
        long refundingOver24h = count(SQL_REFUNDING_OVER_24H);
        long lateRefundExhausted = count(SQL_LATE_REFUND_EXHAUSTED);
        long total = creditAccount + creditBill + stock + commission + manualRefund
                + refundingOver24h + lateRefundExhausted;
        boolean alertTriggered = total > 0;
        LocalDateTime checkedAt = LocalDateTime.now(ZONE);
        ReconcileReportVo preliminary = new ReconcileReportVo(checkedAt, creditAccount, creditBill, stock,
                commission, manualRefund, refundingOver24h, lateRefundExhausted, total, alertTriggered, false);
        boolean delivered = alertTriggered && alertClient.send(preliminary);
        return new ReconcileReportVo(checkedAt, creditAccount, creditBill, stock, commission, manualRefund,
                refundingOver24h, lateRefundExhausted, total, alertTriggered, delivered);
    }

    private long count(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value == null ? 0L : value;
    }
}
