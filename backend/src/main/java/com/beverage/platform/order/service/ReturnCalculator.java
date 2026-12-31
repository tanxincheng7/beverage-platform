package com.beverage.platform.order.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.beverage.platform.common.enums.GiftRefundMode;
import com.beverage.platform.common.enums.GiftRuleType;
import com.beverage.platform.common.enums.OrderItemType;
import com.beverage.platform.common.enums.ReturnItemRefundDeductType;
import com.beverage.platform.common.enums.ReturnType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.order.entity.Order;
import com.beverage.platform.order.entity.OrderItem;
import com.beverage.platform.order.entity.ReturnGiftDeduct;
import com.beverage.platform.order.error.ReturnErrorCode;
import com.beverage.platform.order.mapper.ReturnGiftDeductMapper;
import com.beverage.platform.product.facade.GiftRuleInfo;
import com.beverage.platform.product.facade.PromoGiftFacade;

/**
 * 售后退货金额与买赠累计差分核心计算（docs/api/return.md §4 / docs/02 §6）：
 * - 主品累计差分：round(linePayable * (prevQty + deltaQty) / orderedQty, 2, HALF_UP) - prevRefunded；
 * - 赠品累计差分：GiftDeduct_n = max(0, E0 - Entitled_n)，NewDeduct = max(0, GiftDeduct_n - D0)，
 *   同一赠品按 (order_id, gift_line_id) 单调累计不重复扣；
 * - 新扣减超过 MainRefund + FreightRefund 时 ActualRefund=0，差额写赠品欠款（绝不负退款）。
 * 仅依赖后端 order/order_item 快照与数据库历史退货记录，绝不信任前端金额。
 */
@Component
public class ReturnCalculator {

    private static final String STATUS_ACTIVE = "'PENDING','APPROVED','GOODS_RECEIVED','COMPLETED'";
    private static final String STATUS_APPROVED_HISTORY = "'APPROVED','GOODS_RECEIVED','COMPLETED'";

    private final JdbcTemplate jdbcTemplate;
    private final ReturnGiftDeductMapper returnGiftDeductMapper;
    private final PromoGiftFacade promoGiftFacade;

    public ReturnCalculator(JdbcTemplate jdbcTemplate, ReturnGiftDeductMapper returnGiftDeductMapper,
                            PromoGiftFacade promoGiftFacade) {
        this.jdbcTemplate = jdbcTemplate;
        this.returnGiftDeductMapper = returnGiftDeductMapper;
        this.promoGiftFacade = promoGiftFacade;
    }

    public record PlannedItem(OrderItem orderItem, int qty, BigDecimal refundAmount, String refundDeductType) {
    }

    public record PlannedGiftEffect(long giftLineId, BigDecimal cumulativeDeduct, BigDecimal newDeductRaw,
                                    BigDecimal cashDeduct, String mode, int giftReturnQty, boolean update) {
    }

    public record PlannedDebt(long giftLineId, BigDecimal debtAmount) {
    }

    public record Calculation(
            BigDecimal goodsRefundAmount,
            BigDecimal freightRefundAmount,
            BigDecimal giftDeductAmount,
            BigDecimal actualRefundAmount,
            BigDecimal giftDebtAmount,
            boolean wholeOrder,
            String giftRefundMode,
            List<PlannedItem> items,
            List<PlannedGiftEffect> giftEffects,
            List<PlannedDebt> debts) {
    }

    private record Hist(int qty, BigDecimal refund) {
    }

    /**
     * @param requestedMainQty 本次申请主品 orderItemId -> qty（仅 NORMAL）
     * @param currentReturnId  当前退货单ID（审批时为自身ID，从历史/占用中排除；提交时传 null）
     */
    public Calculation calculate(Order order, List<OrderItem> orderItems,
                                 LinkedHashMap<Long, Integer> requestedMainQty, String returnType,
                                 String rawGiftMode, Long currentReturnId) {
        if (requestedMainQty == null || requestedMainQty.isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "退货明细不能为空");
        }
        ReturnType type;
        try {
            type = ReturnType.valueOf(returnType);
        } catch (RuntimeException e) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "returnType 不合法");
        }
        GiftRefundMode giftMode = null;
        String normalizedMode = null;
        if (rawGiftMode != null && !rawGiftMode.isBlank()) {
            try {
                giftMode = GiftRefundMode.valueOf(rawGiftMode.trim());
                normalizedMode = giftMode.name();
            } catch (RuntimeException e) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "giftRefundMode 不合法");
            }
        }
        long excludeId = currentReturnId == null ? -1L : currentReturnId;
        Map<Long, OrderItem> itemsById = new HashMap<>();
        List<OrderItem> normalItems = new ArrayList<>();
        List<OrderItem> giftItems = new ArrayList<>();
        for (OrderItem item : orderItems) {
            itemsById.put(item.getId(), item);
            if (OrderItemType.GIFT.name().equals(item.getItemType())) {
                giftItems.add(item);
            } else {
                normalItems.add(item);
            }
        }
        Map<Long, Hist> histMap = loadAggregates(order.getId(), excludeId, STATUS_APPROVED_HISTORY);
        Map<Long, Integer> occupiedMap = loadOccupiedQty(order.getId(), excludeId);

        // 1) 防超退校验 + 主品累计差分
        Map<Long, BigDecimal> currentMainRefund = new LinkedHashMap<>();
        List<PlannedItem> plannedItems = new ArrayList<>();
        BigDecimal mainRefund = OrderItemSupport.zero();
        for (Map.Entry<Long, Integer> e : requestedMainQty.entrySet()) {
            Long orderItemId = e.getKey();
            Integer reqQty = e.getValue();
            OrderItem item = itemsById.get(orderItemId);
            if (item == null || OrderItemType.GIFT.name().equals(item.getItemType())) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "退货明细必须为本订单主品行");
            }
            if (reqQty == null || reqQty <= 0) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "退货箱数必须大于 0");
            }
            int orderedQty = item.getQty() == null ? 0 : item.getQty();
            int occupiedOther = occupiedMap.getOrDefault(orderItemId, 0);
            if (occupiedOther + reqQty > orderedQty) {
                throw new BizException(ReturnErrorCode.QTY_OR_REFUND_EXCEEDED);
            }
            Hist hist = histMap.getOrDefault(orderItemId, new Hist(0, OrderItemSupport.zero()));
            int prevQty = hist.qty();
            BigDecimal prevRefunded = OrderItemSupport.scale(hist.refund() == null
                    ? OrderItemSupport.zero() : hist.refund());
            int newQty = prevQty + reqQty;
            BigDecimal lineAmount = OrderItemSupport.scale(item.getLineAmount() == null
                    ? OrderItemSupport.zero() : item.getLineAmount());
            BigDecimal target = lineAmount.multiply(BigDecimal.valueOf(newQty))
                    .divide(BigDecimal.valueOf(orderedQty), 2, RoundingMode.HALF_UP);
            BigDecimal lineRefund = OrderItemSupport.scale(target.subtract(prevRefunded));
            if (lineRefund.compareTo(BigDecimal.ZERO) < 0) {
                lineRefund = OrderItemSupport.zero();
            }
            currentMainRefund.put(orderItemId, lineRefund);
            plannedItems.add(new PlannedItem(item, reqQty, lineRefund, null));
            mainRefund = mainRefund.add(lineRefund);
        }
        mainRefund = OrderItemSupport.scale(mainRefund);

        // 2) 整单全退与运费
        boolean allMainReturned = !normalItems.isEmpty();
        for (OrderItem item : normalItems) {
            Hist hist = histMap.getOrDefault(item.getId(), new Hist(0, OrderItemSupport.zero()));
            int totalQty = hist.qty() + requestedMainQty.getOrDefault(item.getId(), 0);
            if (totalQty != (item.getQty() == null ? 0 : item.getQty())) {
                allMainReturned = false;
                break;
            }
        }
        boolean wholeOrder = type == ReturnType.RETURN_GOODS && allMainReturned;
        BigDecimal freightAlready = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(freight_refund_amount), 0) FROM biz_return_order "
                        + "WHERE order_id = ? AND id <> ? AND deleted = 0 AND status IN (" + STATUS_APPROVED_HISTORY + ")",
                BigDecimal.class, order.getId(), excludeId);
        if (freightAlready == null) {
            freightAlready = OrderItemSupport.zero();
        }
        BigDecimal freightRefund = wholeOrder && freightAlready.compareTo(BigDecimal.ZERO) == 0
                ? OrderItemSupport.scale(order.getFreightAmount() == null
                        ? OrderItemSupport.zero() : order.getFreightAmount())
                : OrderItemSupport.zero();

        // 3) 买赠累计差分（逐赠品行）
        List<PlannedGiftEffect> effects = new ArrayList<>();
        List<PlannedDebt> debts = new ArrayList<>();
        BigDecimal totalCashDeduct = OrderItemSupport.zero();
        for (OrderItem gift : giftItems) {
            if (gift.getGiftRuleId() == null) {
                continue;
            }
            GiftRuleInfo rule = promoGiftFacade.getRule(gift.getGiftRuleId());
            if (rule == null) {
                continue;
            }
            int G0 = gift.getQty() == null ? 0 : gift.getQty();
            BigDecimal giftPrice = OrderItemSupport.scale(gift.getGiftRefPrice() == null
                    ? OrderItemSupport.zero() : gift.getGiftRefPrice());
            BigDecimal E0 = OrderItemSupport.scale(giftPrice.multiply(BigDecimal.valueOf(G0)));
            List<OrderItem> applicable = new ArrayList<>();
            for (OrderItem main : normalItems) {
                if (rule.mainSkuId() == null || rule.mainSkuId().equals(main.getSkuId())) {
                    applicable.add(main);
                }
            }
            int Q0 = 0;
            BigDecimal A0 = OrderItemSupport.zero();
            int histQty = 0;
            BigDecimal histRefund = OrderItemSupport.zero();
            int currQty = 0;
            BigDecimal currRefund = OrderItemSupport.zero();
            for (OrderItem main : applicable) {
                Q0 += main.getQty() == null ? 0 : main.getQty();
                A0 = A0.add(OrderItemSupport.scale(main.getLineAmount() == null
                        ? OrderItemSupport.zero() : main.getLineAmount()));
                Hist h = histMap.get(main.getId());
                if (h != null) {
                    histQty += h.qty();
                    histRefund = histRefund.add(OrderItemSupport.scale(h.refund()));
                }
                if (requestedMainQty.containsKey(main.getId())) {
                    currQty += requestedMainQty.get(main.getId());
                    currRefund = currRefund.add(currentMainRefund.get(main.getId()));
                }
            }
            int Qn = Math.max(0, Q0 - histQty - currQty);
            BigDecimal An = A0.subtract(histRefund).subtract(currRefund);
            if (An.compareTo(BigDecimal.ZERO) < 0) {
                An = OrderItemSupport.zero();
            }
            An = OrderItemSupport.scale(An);
            BigDecimal entitled;
            if (GiftRuleType.FULL_AMOUNT_GIFT.name().equals(rule.ruleType())) {
                entitled = rule.thresholdAmount() != null && An.compareTo(rule.thresholdAmount()) >= 0
                        ? E0 : OrderItemSupport.zero();
            } else if (GiftRuleType.BUY_X_GIFT_Y.name().equals(rule.ruleType())) {
                if (rule.thresholdQty() == null || rule.thresholdQty() < 1
                        || rule.giftQty() == null || rule.giftQty() < 1) {
                    entitled = E0;
                } else {
                    boolean stackable = rule.perTier() != null && rule.perTier() == 1;
                    int units = stackable
                            ? (Qn / rule.thresholdQty()) * rule.giftQty()
                            : (Qn >= rule.thresholdQty() ? rule.giftQty() : 0);
                    if (rule.maxGiftQty() != null && rule.maxGiftQty() > 0) {
                        units = Math.min(units, rule.maxGiftQty());
                    }
                    units = Math.min(units, G0);
                    entitled = OrderItemSupport.scale(giftPrice.multiply(BigDecimal.valueOf(units)));
                }
            } else {
                continue;
            }
            BigDecimal cumulative = OrderItemSupport.scale(E0.subtract(entitled));
            if (cumulative.compareTo(BigDecimal.ZERO) < 0) {
                cumulative = OrderItemSupport.zero();
            }
            ReturnGiftDeduct existing = returnGiftDeductMapper.selectByOrderAndGiftLine(order.getId(), gift.getId());
            BigDecimal D0 = existing == null || existing.getDeductAmount() == null
                    ? OrderItemSupport.zero() : OrderItemSupport.scale(existing.getDeductAmount());
            BigDecimal newDeductRaw = OrderItemSupport.scale(cumulative.subtract(D0));
            if (newDeductRaw.compareTo(BigDecimal.ZERO) < 0) {
                newDeductRaw = OrderItemSupport.zero();
            }
            if (newDeductRaw.compareTo(BigDecimal.ZERO) > 0 && giftMode == null) {
                throw new BizException(ReturnErrorCode.GIFT_MODE_REQUIRED);
            }
            if (giftMode == GiftRefundMode.RETURN_GIFT && newDeductRaw.compareTo(BigDecimal.ZERO) > 0) {
                int required = giftPrice.compareTo(BigDecimal.ZERO) > 0
                        ? newDeductRaw.divide(giftPrice, 0, RoundingMode.CEILING).intValue() : G0;
                if (required < 1) {
                    required = 1;
                }
                int occupiedGiftOther = occupiedMap.getOrDefault(gift.getId(), 0);
                int remainingGift = Math.max(0, G0 - occupiedGiftOther);
                int returnQty = Math.min(required, remainingGift);
                if (returnQty > 0) {
                    plannedItems.add(new PlannedItem(gift, returnQty, OrderItemSupport.zero(),
                            ReturnItemRefundDeductType.GIFT_RETURNED.name()));
                }
                effects.add(new PlannedGiftEffect(gift.getId(), cumulative, newDeductRaw,
                        OrderItemSupport.zero(), GiftRefundMode.RETURN_GIFT.name(), returnQty, true));
            } else if (giftMode == GiftRefundMode.DEDUCT_REFUND && newDeductRaw.compareTo(BigDecimal.ZERO) > 0) {
                effects.add(new PlannedGiftEffect(gift.getId(), cumulative, newDeductRaw, newDeductRaw,
                        GiftRefundMode.DEDUCT_REFUND.name(), 0, true));
                totalCashDeduct = totalCashDeduct.add(newDeductRaw);
            }
        }
        totalCashDeduct = OrderItemSupport.scale(totalCashDeduct);

        // 4) 实退与欠款保护（严禁负退款）
        BigDecimal available = mainRefund.add(freightRefund);
        BigDecimal actualRefund = available.subtract(totalCashDeduct);
        if (actualRefund.compareTo(BigDecimal.ZERO) < 0) {
            actualRefund = OrderItemSupport.zero();
        }
        actualRefund = OrderItemSupport.scale(actualRefund);
        BigDecimal totalDebt = OrderItemSupport.zero();
        if (totalCashDeduct.compareTo(available) > 0) {
            BigDecimal remainingCover = available;
            for (PlannedGiftEffect effect : effects) {
                if (effect.cashDeduct().compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                if (remainingCover.compareTo(effect.cashDeduct()) >= 0) {
                    remainingCover = remainingCover.subtract(effect.cashDeduct());
                } else {
                    BigDecimal debt = effect.cashDeduct().subtract(remainingCover);
                    remainingCover = OrderItemSupport.zero();
                    if (debt.compareTo(BigDecimal.ZERO) > 0) {
                        debts.add(new PlannedDebt(effect.giftLineId(), OrderItemSupport.scale(debt)));
                        totalDebt = totalDebt.add(debt);
                    }
                }
            }
        }
        totalDebt = OrderItemSupport.scale(totalDebt);
        return new Calculation(mainRefund, OrderItemSupport.scale(freightRefund), totalCashDeduct,
                actualRefund, totalDebt, wholeOrder, normalizedMode, plannedItems, effects, debts);
    }

    private Map<Long, Hist> loadAggregates(Long orderId, long excludeReturnId, String statusInSql) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT ri.order_item_id, SUM(ri.qty) AS qty, SUM(ri.refund_amount) AS refund_amount "
                        + "FROM biz_return_item ri JOIN biz_return_order r ON r.id = ri.return_id "
                        + "WHERE r.order_id = ? AND r.id <> ? AND r.deleted = 0 AND r.status IN (" + statusInSql + ") "
                        + "GROUP BY ri.order_item_id",
                orderId, excludeReturnId);
        Map<Long, Hist> map = new HashMap<>();
        for (Map<String, Object> row : rows) {
            long itemId = ((Number) row.get("order_item_id")).longValue();
            int qty = ((Number) row.get("qty")).intValue();
            BigDecimal refund = row.get("refund_amount") == null
                    ? OrderItemSupport.zero() : OrderItemSupport.scale((BigDecimal) row.get("refund_amount"));
            map.put(itemId, new Hist(qty, refund));
        }
        return map;
    }

    private Map<Long, Integer> loadOccupiedQty(Long orderId, long excludeReturnId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT ri.order_item_id, SUM(ri.qty) AS qty "
                        + "FROM biz_return_item ri JOIN biz_return_order r ON r.id = ri.return_id "
                        + "WHERE r.order_id = ? AND r.id <> ? AND r.deleted = 0 AND r.status IN (" + STATUS_ACTIVE + ") "
                        + "GROUP BY ri.order_item_id",
                orderId, excludeReturnId);
        Map<Long, Integer> map = new HashMap<>();
        for (Map<String, Object> row : rows) {
            map.put(((Number) row.get("order_item_id")).longValue(), ((Number) row.get("qty")).intValue());
        }
        return map;
    }
}
