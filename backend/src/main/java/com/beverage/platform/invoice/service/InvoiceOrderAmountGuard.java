package com.beverage.platform.invoice.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.beverage.platform.common.enums.OrderStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.invoice.entity.InvoiceRequest;
import com.beverage.platform.invoice.error.InvoiceErrorCode;

/**
 * 开票金额快照实时校验：在事务内按 order_id 升序锁定关联订单（FOR UPDATE），
 * 重算当前净可开票额 SUM(total_amount - refunded_amount)；若小于申请快照金额或订单失效/全退则拒绝出票（409）。
 */
@Component
public class InvoiceOrderAmountGuard {

    static final Set<String> ELIGIBLE_STATUSES = Set.of(
            OrderStatus.PAID_WAIT_PICK.name(), OrderStatus.PICKING.name(), OrderStatus.SHIPPED.name(),
            OrderStatus.RECEIVED.name(), OrderStatus.COMPLETED.name());

    private final JdbcTemplate jdbcTemplate;

    public InvoiceOrderAmountGuard(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 订单存在在途售后单（PENDING/APPROVED/GOODS_RECEIVED）时禁止开票/继续出票，避免已开票金额高于退款后净额 */
    public void ensureNoInflightReturn(Long orderId) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM biz_return_order
                 WHERE order_id = ? AND deleted = 0
                   AND status IN ('PENDING', 'APPROVED', 'GOODS_RECEIVED')
                """, Integer.class, orderId);
        if (count != null && count > 0) {
            throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID,
                    "订单存在在途售后单，请完结售后再申请开票");
        }
    }

    public void ensureStillInvoiceable(InvoiceRequest request) {
        List<Long> orderIds = jdbcTemplate.queryForList(
                "SELECT order_id FROM biz_invoice_request_order WHERE request_id = ? ORDER BY order_id ASC",
                Long.class, request.getId());
        if (orderIds.isEmpty()) {
            throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID, "开票申请无关联订单");
        }
        BigDecimal currentNet = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        for (Long orderId : orderIds) {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                    SELECT store_id, status, total_amount, refunded_amount
                      FROM biz_order WHERE id = ? AND deleted = 0 FOR UPDATE
                    """, orderId);
            if (rows.isEmpty()) {
                throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID, "关联订单已失效，请驳回后重提");
            }
            ensureNoInflightReturn(orderId);
            Map<String, Object> row = rows.get(0);
            long storeId = ((Number) row.get("store_id")).longValue();
            String status = String.valueOf(row.get("status"));
            if (request.getStoreId() == null || !request.getStoreId().equals(storeId)
                    || !ELIGIBLE_STATUSES.contains(status)) {
                throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID,
                        "订单状态已变化，请驳回后由门店重新提交开票申请");
            }
            BigDecimal total = scale((BigDecimal) row.get("total_amount"));
            BigDecimal refunded = scale(row.get("refunded_amount") == null
                    ? BigDecimal.ZERO : (BigDecimal) row.get("refunded_amount"));
            BigDecimal net = total.subtract(refunded);
            if (net.compareTo(BigDecimal.ZERO) <= 0) {
                throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID,
                        "订单已全额退款，无法开票，请驳回申请");
            }
            currentNet = currentNet.add(net);
        }
        BigDecimal snapshot = scale(request.getTotalAmount());
        if (currentNet.compareTo(snapshot) < 0) {
            throw new BizException(InvoiceErrorCode.ORDER_INVOICED_OR_STATUS_INVALID,
                    "订单可开票金额已减少，请驳开后由门店重新提交");
        }
    }

    private static BigDecimal scale(BigDecimal value) {
        return value == null ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : value.setScale(2, RoundingMode.HALF_UP);
    }
}
