package com.beverage.platform.export.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.beverage.platform.common.enums.WithdrawStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.util.MaskUtils;
import com.beverage.platform.export.support.ExportExcelWriter;

/**
 * 5 张标准 Excel 导出：时间跨度 <= 93 天、行数 <= 50,000；金额以 HALF_UP 2 位字符串输出（避免浮点误差）；
 * 手机号/银行卡按角色脱敏；所有字符串经公式注入转义。
 */
@Service
public class ExportService {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private static final long PERMIT_WAIT_MILLIS = 200L;
    private static final String BUSY_MESSAGE = "当前导出任务较多，请稍后重试";

    private final JdbcTemplate jdbcTemplate;
    private final ExportExcelWriter writer;
    private final Semaphore exportPermits;

    public ExportService(JdbcTemplate jdbcTemplate, ExportExcelWriter writer,
                         @Value("${app.export.max-concurrent:2}") int maxConcurrent) {
        this.jdbcTemplate = jdbcTemplate;
        this.writer = writer;
        this.exportPermits = new Semaphore(Math.max(1, maxConcurrent));
    }

    /** 轻量进程内并发信号量：默认最多 2 个导出并发，满载快速返回 429，防瞬时堆积 OOM */
    byte[] runWithExportPermit(Supplier<byte[]> action) {
        boolean acquired;
        try {
            acquired = exportPermits.tryAcquire(PERMIT_WAIT_MILLIS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException(CommonErrorCode.RATE_LIMITED, BUSY_MESSAGE);
        }
        if (!acquired) {
            throw new BizException(CommonErrorCode.RATE_LIMITED, BUSY_MESSAGE);
        }
        try {
            return action.get();
        } finally {
            exportPermits.release();
        }
    }

    public byte[] exportOrders(LocalDate startDate, LocalDate endDate, boolean maskPhone) {
        return runWithExportPermit(() -> doExportOrders(startDate, endDate, maskPhone));
    }

    private byte[] doExportOrders(LocalDate startDate, LocalDate endDate, boolean maskPhone) {
        DateRange range = DateRange.of(startDate, endDate);
        Timestamp from = Timestamp.valueOf(range.start().atStartOfDay());
        Timestamp to = Timestamp.valueOf(range.end().plusDays(1).atStartOfDay());
        String sql = """
                SELECT o.order_no, COALESCE(os.store_name, o.store_name) AS store_name, o.receiver_name,
                       o.receiver_phone, o.status, o.settlement_type, o.pay_channel, o.goods_amount,
                       o.freight_amount, o.total_amount, o.paid_amount, o.refunded_amount, o.create_time,
                       o.shipped_time, o.remark
                  FROM biz_order o
                  LEFT JOIN biz_store os ON os.id = o.store_id
                 WHERE o.deleted = 0 AND o.create_time >= ? AND o.create_time < ?
                 ORDER BY o.create_time DESC, o.id DESC
                 LIMIT 50001
                """;
        return writer.write("orders", List.of("订单号", "门店名称", "收货人", "收货电话", "订单状态", "结算方式",
                "支付渠道", "商品金额", "运费", "应付总额", "已付金额", "已退金额", "下单时间", "出库时间", "备注"),
                consumer -> jdbcTemplate.query(con -> {
                    PreparedStatement ps = con.prepareStatement(sql);
                    ps.setTimestamp(1, from);
                    ps.setTimestamp(2, to);
                    return ps;
                }, rs -> {
                    while (rs.next()) {
                        consumer.accept(rs.getString("order_no"), rs.getString("store_name"),
                                rs.getString("receiver_name"),
                                maskPhone ? MaskUtils.maskPhone(rs.getString("receiver_phone"))
                                        : rs.getString("receiver_phone"),
                                rs.getString("status"), rs.getString("settlement_type"), rs.getString("pay_channel"),
                                money(rs, "goods_amount"), money(rs, "freight_amount"), money(rs, "total_amount"),
                                money(rs, "paid_amount"), money(rs, "refunded_amount"), time(rs, "create_time"),
                                time(rs, "shipped_time"), rs.getString("remark"));
                    }
                    return null;
                }));
    }

    public byte[] exportWarehouseOutbound(LocalDate startDate, LocalDate endDate, boolean maskPhone) {
        return runWithExportPermit(() -> doExportWarehouseOutbound(startDate, endDate, maskPhone));
    }

    private byte[] doExportWarehouseOutbound(LocalDate startDate, LocalDate endDate, boolean maskPhone) {
        DateRange range = DateRange.of(startDate, endDate);
        Timestamp from = Timestamp.valueOf(range.start().atStartOfDay());
        Timestamp to = Timestamp.valueOf(range.end().plusDays(1).atStartOfDay());
        String sql = """
                SELECT w.name AS warehouse_name, o.order_no, COALESCE(os.store_name, o.store_name) AS store_name,
                       o.shipped_time, i.sku_name, i.item_type, i.qty, i.unit_price, i.line_amount,
                       o.receiver_name, o.receiver_phone
                  FROM biz_order o
                  JOIN biz_order_item i ON i.order_id = o.id
                  LEFT JOIN biz_warehouse w ON w.id = o.warehouse_id
                  LEFT JOIN biz_store os ON os.id = o.store_id
                 WHERE o.deleted = 0 AND o.warehouse_id IS NOT NULL
                   AND o.shipped_time >= ? AND o.shipped_time < ?
                 ORDER BY o.shipped_time DESC, o.id DESC, i.id ASC
                 LIMIT 50001
                """;
        return writer.write("warehouse-outbound", List.of("仓库名称", "订单号", "门店名称", "出库时间", "商品名称",
                "明细类型", "箱数", "单价", "行金额", "收货人", "收货电话"),
                consumer -> jdbcTemplate.query(con -> {
                    PreparedStatement ps = con.prepareStatement(sql);
                    ps.setTimestamp(1, from);
                    ps.setTimestamp(2, to);
                    return ps;
                }, rs -> {
                    while (rs.next()) {
                        consumer.accept(rs.getString("warehouse_name"), rs.getString("order_no"),
                                rs.getString("store_name"), time(rs, "shipped_time"), rs.getString("sku_name"),
                                rs.getString("item_type"), rs.getInt("qty"), money(rs, "unit_price"),
                                money(rs, "line_amount"), rs.getString("receiver_name"),
                                maskPhone ? MaskUtils.maskPhone(rs.getString("receiver_phone"))
                                        : rs.getString("receiver_phone"));
                    }
                    return null;
                }));
    }

    public byte[] exportStoreMonthlyStatement(LocalDate startDate, LocalDate endDate) {
        return runWithExportPermit(() -> doExportStoreMonthlyStatement(startDate, endDate));
    }

    private byte[] doExportStoreMonthlyStatement(LocalDate startDate, LocalDate endDate) {
        DateRange range = DateRange.of(startDate, endDate);
        Timestamp from = Timestamp.valueOf(range.start().atStartOfDay());
        Timestamp to = Timestamp.valueOf(range.end().plusDays(1).atStartOfDay());
        String sql = """
                SELECT COALESCE(MAX(s.store_name), MAX(o.store_name), '') AS store_name,
                       DATE_FORMAT(o.create_time, '%Y-%m') AS bill_month,
                       COUNT(*) AS order_count,
                       COALESCE(SUM(o.goods_amount), 0) AS goods_amount,
                       COALESCE(SUM(o.freight_amount), 0) AS freight_amount,
                       COALESCE(SUM(o.total_amount), 0) AS total_amount,
                       COALESCE(SUM(o.paid_amount), 0) AS paid_amount,
                       COALESCE(SUM(o.refunded_amount), 0) AS refunded_amount,
                       COALESCE(SUM(o.total_amount - o.refunded_amount), 0) AS net_amount
                  FROM biz_order o
                  LEFT JOIN biz_store s ON s.id = o.store_id
                 WHERE o.deleted = 0 AND o.create_time >= ? AND o.create_time < ?
                 GROUP BY o.store_id, DATE_FORMAT(o.create_time, '%Y-%m')
                 ORDER BY bill_month DESC, o.store_id ASC
                 LIMIT 50001
                """;
        return writer.write("store-monthly-statement", List.of("门店名称", "账期月", "订单数", "商品金额合计",
                "运费合计", "应付总额合计", "已付金额合计", "已退金额合计", "净额合计"),
                consumer -> jdbcTemplate.query(con -> {
                    PreparedStatement ps = con.prepareStatement(sql);
                    ps.setTimestamp(1, from);
                    ps.setTimestamp(2, to);
                    return ps;
                }, rs -> {
                    while (rs.next()) {
                        consumer.accept(rs.getString("store_name"), rs.getString("bill_month"),
                                rs.getInt("order_count"), money(rs, "goods_amount"), money(rs, "freight_amount"),
                                money(rs, "total_amount"), money(rs, "paid_amount"), money(rs, "refunded_amount"),
                                money(rs, "net_amount"));
                    }
                    return null;
                }));
    }

    public byte[] exportCreditOverdueAging(LocalDate startDate, LocalDate endDate) {
        return runWithExportPermit(() -> doExportCreditOverdueAging(startDate, endDate));
    }

    private byte[] doExportCreditOverdueAging(LocalDate startDate, LocalDate endDate) {
        DateRange range = DateRange.of(startDate, endDate);
        Timestamp from = Timestamp.valueOf(range.start().atStartOfDay());
        Timestamp to = Timestamp.valueOf(range.end().plusDays(1).atStartOfDay());
        String sql = """
                SELECT COALESCE(s.store_name, '') AS store_name, b.bill_no, b.bill_month, b.due_date,
                       DATEDIFF(CURDATE(), b.due_date) AS overdue_days,
                       b.unpaid_amount, b.status
                  FROM biz_credit_bill b
                  LEFT JOIN biz_store s ON s.id = b.store_id
                 WHERE b.deleted = 0 AND b.unpaid_amount > 0
                   AND b.create_time >= ? AND b.create_time < ?
                   AND DATEDIFF(CURDATE(), b.due_date) > 0
                 ORDER BY overdue_days DESC, b.id DESC
                 LIMIT 50001
                """;
        return writer.write("credit-overdue-aging", List.of("门店名称", "账单号", "账期月", "到期日", "逾期天数",
                "账龄分桶", "未还金额", "账单状态"),
                consumer -> jdbcTemplate.query(con -> {
                    PreparedStatement ps = con.prepareStatement(sql);
                    ps.setTimestamp(1, from);
                    ps.setTimestamp(2, to);
                    return ps;
                }, rs -> {
                    while (rs.next()) {
                        int overdueDays = rs.getInt("overdue_days");
                        Date dueDate = rs.getDate("due_date");
                        consumer.accept(rs.getString("store_name"), rs.getString("bill_no"),
                                rs.getString("bill_month"),
                                dueDate == null ? "" : dueDate.toLocalDate().format(DATE_FMT),
                                overdueDays, agingBucket(overdueDays), money(rs, "unpaid_amount"),
                                rs.getString("status"));
                    }
                    return null;
                }));
    }

    public byte[] exportCommissionPayouts(LocalDate startDate, LocalDate endDate) {
        return runWithExportPermit(() -> doExportCommissionPayouts(startDate, endDate));
    }

    private byte[] doExportCommissionPayouts(LocalDate startDate, LocalDate endDate) {
        DateRange range = DateRange.of(startDate, endDate);
        Timestamp from = Timestamp.valueOf(range.start().atStartOfDay());
        Timestamp to = Timestamp.valueOf(range.end().plusDays(1).atStartOfDay());
        String sql = """
                SELECT withdraw_no, user_id, amount, bank_account_name, bank_name, bank_card_no, paid_time,
                       payout_voucher_no, receipt_url, review_by, review_remark
                  FROM biz_commission_withdraw
                 WHERE status = ? AND paid_time >= ? AND paid_time < ?
                 ORDER BY paid_time DESC, id DESC
                 LIMIT 50001
                """;
        return writer.write("commission-payouts", List.of("提现单号", "推广员用户ID", "金额", "收款户名", "开户行",
                "银行卡号", "打款时间", "打款凭证号", "回单图", "审核人", "备注"),
                consumer -> jdbcTemplate.query(con -> {
                    PreparedStatement ps = con.prepareStatement(sql);
                    ps.setString(1, WithdrawStatus.PAID.name());
                    ps.setTimestamp(2, from);
                    ps.setTimestamp(3, to);
                    return ps;
                }, rs -> {
                    while (rs.next()) {
                        long reviewBy = rs.getLong("review_by");
                        String reviewer = rs.wasNull() ? "" : String.valueOf(reviewBy);
                        consumer.accept(rs.getString("withdraw_no"), String.valueOf(rs.getLong("user_id")),
                                money(rs, "amount"), rs.getString("bank_account_name"), rs.getString("bank_name"),
                                MaskUtils.maskBankCard(rs.getString("bank_card_no")), time(rs, "paid_time"),
                                rs.getString("payout_voucher_no"), rs.getString("receipt_url"), reviewer,
                                rs.getString("review_remark"));
                    }
                    return null;
                }));
    }

    static String agingBucket(int overdueDays) {
        if (overdueDays <= 30) {
            return "1-30天";
        }
        if (overdueDays <= 60) {
            return "31-60天";
        }
        if (overdueDays <= 90) {
            return "61-90天";
        }
        return ">90天";
    }

    private static String money(ResultSet rs, String column) throws SQLException {
        BigDecimal value = rs.getBigDecimal(column);
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String time(ResultSet rs, String column) throws SQLException {
        Timestamp ts = rs.getTimestamp(column);
        LocalDateTime value = ts == null ? null : ts.toLocalDateTime();
        return value == null ? "" : value.format(TIME_FMT);
    }

    public record DateRange(LocalDate start, LocalDate end) {
        public static DateRange of(LocalDate startDate, LocalDate endDate) {
            if (startDate == null || endDate == null) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "startDate/endDate 必填");
            }
            if (startDate.isAfter(endDate)) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "startDate 不得晚于 endDate");
            }
            if (ChronoUnit.DAYS.between(startDate, endDate) > 93) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "导出时间跨度不能超过 93 天");
            }
            return new DateRange(startDate, endDate);
        }
    }
}
