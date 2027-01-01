package com.beverage.platform.order.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.GiftRefundMode;
import com.beverage.platform.common.enums.OrderItemType;
import com.beverage.platform.common.enums.OrderStatus;
import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.enums.PrepayLedgerBizType;
import com.beverage.platform.common.enums.RefundType;
import com.beverage.platform.common.enums.ReturnGiftDebtStatus;
import com.beverage.platform.common.enums.ReturnStatus;
import com.beverage.platform.common.enums.ReturnType;
import com.beverage.platform.common.enums.SettlementType;
import com.beverage.platform.common.enums.StockDisposeType;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.CreditPrepayDepositCommand;
import com.beverage.platform.common.spi.CreditReturnOffsetCommand;
import com.beverage.platform.common.spi.CreditReturnOffsetSpi;
import com.beverage.platform.common.spi.InvoiceOrderGuardSpi;
import com.beverage.platform.common.spi.OrderReturnApprovedEvent;
import com.beverage.platform.common.spi.OrderReturnApprovedHook;
import com.beverage.platform.common.spi.OrderReturnCompletedEvent;
import com.beverage.platform.common.spi.OrderReturnCompletedHook;
import com.beverage.platform.common.spi.OrderReturnRejectedOrCancelledEvent;
import com.beverage.platform.common.spi.OrderReturnRejectedOrCancelledHook;
import com.beverage.platform.common.spi.ReturnRefundCompletedEvent;
import com.beverage.platform.order.dto.CreateReturnRequest;
import com.beverage.platform.order.dto.OfflineSettleRequest;
import com.beverage.platform.order.dto.ReceiveReturnRequest;
import com.beverage.platform.order.dto.ReturnDisposeItem;
import com.beverage.platform.order.dto.ReturnItemRequest;
import com.beverage.platform.order.entity.Order;
import com.beverage.platform.order.entity.OrderItem;
import com.beverage.platform.order.entity.ReturnGiftDebt;
import com.beverage.platform.order.entity.ReturnItem;
import com.beverage.platform.order.entity.ReturnOrder;
import com.beverage.platform.order.error.OrderErrorCode;
import com.beverage.platform.order.error.ReturnErrorCode;
import com.beverage.platform.order.mapper.OrderItemMapper;
import com.beverage.platform.order.mapper.OrderMapper;
import com.beverage.platform.order.mapper.ReturnGiftDebtMapper;
import com.beverage.platform.order.mapper.ReturnGiftDeductMapper;
import com.beverage.platform.order.mapper.ReturnItemMapper;
import com.beverage.platform.order.mapper.ReturnOrderMapper;
import com.beverage.platform.order.support.ReturnJson;
import com.beverage.platform.warehouse.facade.StockItem;
import com.beverage.platform.warehouse.facade.WarehouseStockFacade;

/**
 * 售后退货事务核心（订单行锁串行化）：
 * 提交防超退 → 审核通过后端重算累计差分/赠品扣减/欠款 → 仓库收货良品/报损分流入库 →
 * 四路退款结算（0 元 / 赊销冲抵 / 对公 PREPAY|MANUAL_REFUND / 线上原路预占上限并事务外触发）。
 * 线上渠道 HTTP 调用严格由外层非事务 ReturnService 在事务提交后触发。
 */
@Service
public class ReturnTxService {

    private static final Logger log = LoggerFactory.getLogger(ReturnTxService.class);
    private static final Set<String> ALLOWED_ORDER_STATUS = Set.of(
            OrderStatus.PAID_WAIT_PICK.name(), OrderStatus.PICKING.name(), OrderStatus.SHIPPED.name(),
            OrderStatus.RECEIVED.name(), OrderStatus.COMPLETED.name());

    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final OrderQueryService orderQueryService;
    private final ReturnOrderMapper returnOrderMapper;
    private final ReturnItemMapper returnItemMapper;
    private final ReturnGiftDeductMapper returnGiftDeductMapper;
    private final ReturnGiftDebtMapper returnGiftDebtMapper;
    private final ReturnCalculator returnCalculator;
    private final WarehouseStockFacade warehouseStockFacade;
    private final ObjectProvider<CreditReturnOffsetSpi> creditReturnOffsetSpiProvider;
    private final ObjectProvider<OrderReturnCompletedHook> returnCompletedHookProvider;
    private final ObjectProvider<OrderReturnApprovedHook> returnApprovedHookProvider;
    private final ObjectProvider<OrderReturnRejectedOrCancelledHook> returnRejectedOrCancelledHookProvider;
    private final ObjectProvider<InvoiceOrderGuardSpi> invoiceOrderGuardSpiProvider;
    private final JdbcTemplate jdbcTemplate;

    public ReturnTxService(OrderMapper orderMapper, OrderItemMapper orderItemMapper,
                           OrderQueryService orderQueryService, ReturnOrderMapper returnOrderMapper,
                           ReturnItemMapper returnItemMapper, ReturnGiftDeductMapper returnGiftDeductMapper,
                           ReturnGiftDebtMapper returnGiftDebtMapper,
                           ReturnCalculator returnCalculator, WarehouseStockFacade warehouseStockFacade,
                           ObjectProvider<CreditReturnOffsetSpi> creditReturnOffsetSpiProvider,
                           ObjectProvider<OrderReturnCompletedHook> returnCompletedHookProvider,
                           ObjectProvider<OrderReturnApprovedHook> returnApprovedHookProvider,
                           ObjectProvider<OrderReturnRejectedOrCancelledHook> returnRejectedOrCancelledHookProvider,
                           ObjectProvider<InvoiceOrderGuardSpi> invoiceOrderGuardSpiProvider,
                           JdbcTemplate jdbcTemplate) {
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.orderQueryService = orderQueryService;
        this.returnOrderMapper = returnOrderMapper;
        this.returnItemMapper = returnItemMapper;
        this.returnGiftDeductMapper = returnGiftDeductMapper;
        this.returnGiftDebtMapper = returnGiftDebtMapper;
        this.returnCalculator = returnCalculator;
        this.warehouseStockFacade = warehouseStockFacade;
        this.creditReturnOffsetSpiProvider = creditReturnOffsetSpiProvider;
        this.returnCompletedHookProvider = returnCompletedHookProvider;
        this.returnApprovedHookProvider = returnApprovedHookProvider;
        this.returnRejectedOrCancelledHookProvider = returnRejectedOrCancelledHookProvider;
        this.invoiceOrderGuardSpiProvider = invoiceOrderGuardSpiProvider;
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 线上退款事务外触发数据 */
    public record OnlineRefundTrigger(Long orderId, String orderNo, String payChannel, Long returnId,
                                      String returnNo, String bizType, BigDecimal amount, String reason) {
    }

    public record ReturnTxOutcome(Long returnId, OnlineRefundTrigger onlineRefundTrigger, boolean completedInline) {
    }

    // ---------- 门店提交 / 撤回 ----------

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReturnOrder submit(Long storeId, Long userId, CreateReturnRequest request) {
        ReturnType type;
        try {
            type = ReturnType.valueOf(request.returnType().trim());
        } catch (RuntimeException e) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "returnType 不合法");
        }
        if (type == ReturnType.DAMAGE_REFUND
                && (request.evidenceImages() == null || request.evidenceImages().isEmpty())) {
            throw new BizException(ReturnErrorCode.EVIDENCE_REQUIRED);
        }
        Order order = orderMapper.selectByIdForUpdate(request.orderId());
        if (order == null) {
            throw new BizException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        if (!order.getStoreId().equals(storeId)) {
            throw new BizException(OrderErrorCode.ACCESS_DENIED);
        }
        if (!ALLOWED_ORDER_STATUS.contains(order.getStatus())) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID, "当前订单状态不允许提交售后");
        }
        if (type == ReturnType.RETURN_GOODS && !isShippedStatus(order.getStatus())) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID, "未出库订单仅支持破损仅退款，禁止整箱退货入库");
        }
        ensureNoActiveInvoice(order);
        if (SettlementType.CREDIT.name().equals(order.getSettlementType())
                && !creditBilledStatus(order.getStatus())) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID,
                    "赊销订单未出库（未生成月结账单），请通过取消订单释放冻结额度");
        }
        LinkedHashMap<Long, Integer> requested = validateRequestItems(request.items());
        List<OrderItem> orderItems = orderQueryService.loadItems(order.getId());
        ReturnCalculator.Calculation calc = returnCalculator.calculate(order, orderItems, requested,
                type.name(), request.giftRefundMode(), null);
        String evidenceJson = ReturnJson.writeList(request.evidenceImages());
        long id = IdWorker.getId();
        ReturnOrder ro = new ReturnOrder();
        ro.setId(id);
        ro.setReturnNo("RET" + id);
        ro.setOrderId(order.getId());
        ro.setStoreId(storeId);
        ro.setUserId(userId);
        ro.setReturnType(type.name());
        ro.setStatus(ReturnStatus.PENDING.name());
        ro.setIsWholeOrder(calc.wholeOrder() ? 1 : 0);
        ro.setReason(trimToNull(request.reason()));
        ro.setDescription(trimToNull(request.description()));
        ro.setEvidenceImages(evidenceJson);
        ro.setGoodsRefundAmount(calc.goodsRefundAmount());
        ro.setFreightRefundAmount(calc.freightRefundAmount());
        ro.setGiftDeductAmount(calc.giftDeductAmount());
        ro.setActualRefundAmount(calc.actualRefundAmount());
        ro.setGiftDebtAmount(calc.giftDebtAmount());
        ro.setGiftRefundMode(calc.giftRefundMode());
        ro.setVersion(0);
        ro.setCreateBy(userId);
        ro.setUpdateBy(userId);
        ro.setDeleted(0);
        returnOrderMapper.insert(ro);
        insertReturnItems(ro, calc, evidenceJson);
        return returnOrderMapper.selectById(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReturnOrder withdraw(Long storeId, Long userId, Long returnId) {
        ReturnOrder snapshot = requireReturn(returnId);
        Order order = orderMapper.selectByIdForUpdate(snapshot.getOrderId());
        if (order == null) {
            throw new BizException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        ReturnOrder ro = returnOrderMapper.selectByIdForUpdate(returnId);
        if (ro == null) {
            throw new BizException(ReturnErrorCode.NOT_FOUND);
        }
        if (!ro.getStoreId().equals(storeId)) {
            throw new BizException(ReturnErrorCode.ACCESS_DENIED);
        }
        if (!ReturnStatus.PENDING.name().equals(ro.getStatus())) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID);
        }
        int affected = returnOrderMapper.casCancelByStore(ro.getId(), storeId, ro.getVersion(), userId);
        if (affected != 1) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID);
        }
        fireRejectedOrCancelled(order.getId(), ro.getId(), ReturnStatus.CANCELLED.name());
        return returnOrderMapper.selectById(ro.getId());
    }

    // ---------- 后台审核 ----------

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReturnOrder reject(Long returnId, String reason, Long operatorId) {
        String trimmed = reason == null ? "" : reason.trim();
        if (trimmed.isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "驳回原因必填");
        }
        ReturnOrder snapshot = requireReturn(returnId);
        Order order = orderMapper.selectByIdForUpdate(snapshot.getOrderId());
        if (order == null) {
            throw new BizException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        ReturnOrder ro = returnOrderMapper.selectByIdForUpdate(returnId);
        if (ro == null) {
            throw new BizException(ReturnErrorCode.NOT_FOUND);
        }
        if (!ReturnStatus.PENDING.name().equals(ro.getStatus())) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID);
        }
        int affected = returnOrderMapper.casReject(ro.getId(), ro.getVersion(), trimmed, operatorId,
                LocalDateTime.now());
        if (affected != 1) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID);
        }
        fireRejectedOrCancelled(order.getId(), ro.getId(), ReturnStatus.REJECTED.name());
        return returnOrderMapper.selectById(ro.getId());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReturnTxOutcome approve(Long returnId, Long operatorId, String remark) {
        ReturnOrder snapshot = requireReturn(returnId);
        Order order = orderMapper.selectByIdForUpdate(snapshot.getOrderId());
        if (order == null) {
            throw new BizException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        ReturnOrder ro = returnOrderMapper.selectByIdForUpdate(returnId);
        if (ro == null) {
            throw new BizException(ReturnErrorCode.NOT_FOUND);
        }
        ensureOrderReturnable(order);
        ensureNoActiveInvoice(order);
        if (ReturnStatus.APPROVED.name().equals(ro.getStatus())
                && ReturnType.DAMAGE_REFUND.name().equals(ro.getReturnType())
                && RefundType.ORIGINAL.name().equals(ro.getRefundType())) {
            return new ReturnTxOutcome(ro.getId(), buildOnlineRetrigger(ro, order), false);
        }
        if (!ReturnStatus.PENDING.name().equals(ro.getStatus())) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID);
        }
        if (ReturnType.DAMAGE_REFUND.name().equals(ro.getReturnType())
                && (ro.getEvidenceImages() == null || ro.getEvidenceImages().isBlank()
                        || "[]".equals(ro.getEvidenceImages().trim()))) {
            throw new BizException(ReturnErrorCode.EVIDENCE_REQUIRED);
        }
        List<ReturnItem> pendingItems = returnItemMapper.selectByReturnId(ro.getId());
        LinkedHashMap<Long, Integer> requested = new LinkedHashMap<>();
        for (ReturnItem item : pendingItems) {
            if (OrderItemType.NORMAL.name().equals(item.getItemType())) {
                requested.merge(item.getOrderItemId(), item.getQty(), Integer::sum);
            }
        }
        if (requested.isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "退货明细不能为空");
        }
        List<OrderItem> orderItems = orderQueryService.loadItems(order.getId());
        ReturnCalculator.Calculation calc = returnCalculator.calculate(order, orderItems, requested,
                ro.getReturnType(), ro.getGiftRefundMode(), ro.getId());
        returnItemMapper.deleteByReturnId(ro.getId());
        String evidenceJson = ro.getEvidenceImages();
        List<ReturnItem> newItems = insertReturnItems(ro, calc, evidenceJson);
        boolean applyReturnGift = !ReturnType.RETURN_GOODS.name().equals(ro.getReturnType());
        persistGiftEffects(order, ro, calc, applyReturnGift);
        for (ReturnItem item : newItems) {
            int affected = orderItemMapper.incrementRefundedQty(item.getOrderItemId(), item.getQty());
            if (affected != 1) {
                throw new BizException(ReturnErrorCode.QTY_OR_REFUND_EXCEEDED);
            }
        }
        int affected = returnOrderMapper.casApprove(ro.getId(), ro.getVersion(), calc.wholeOrder() ? 1 : 0,
                calc.goodsRefundAmount(), calc.freightRefundAmount(), calc.giftDeductAmount(),
                calc.actualRefundAmount(), calc.giftDebtAmount(), calc.giftRefundMode(), operatorId,
                LocalDateTime.now(), trimToNull(remark));
        if (affected != 1) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID);
        }
        ReturnOrder approved = returnOrderMapper.selectById(ro.getId());
        OrderReturnApprovedEvent approvedEvent = new OrderReturnApprovedEvent(order.getId(), approved.getId(),
                approved.getReturnType(), LocalDateTime.now());
        returnApprovedHookProvider.orderedStream().forEach(hook -> hook.onReturnApproved(approvedEvent));
        if (ReturnType.DAMAGE_REFUND.name().equals(approved.getReturnType())) {
            return settleReadyInsideTx(approved, order, operatorId);
        }
        return new ReturnTxOutcome(approved.getId(), null, false);
    }

    // ---------- 仓库确认收货（良品/报损分流） ----------

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReturnTxOutcome confirmGoodsReceived(Long returnId, ReceiveReturnRequest request, Long operatorId) {
        ReturnOrder snapshot = requireReturn(returnId);
        Order order = orderMapper.selectByIdForUpdate(snapshot.getOrderId());
        if (order == null) {
            throw new BizException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        ReturnOrder ro = returnOrderMapper.selectByIdForUpdate(returnId);
        if (ro == null) {
            throw new BizException(ReturnErrorCode.NOT_FOUND);
        }
        if (!ReturnType.RETURN_GOODS.name().equals(ro.getReturnType())) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID, "仅整箱退货需要仓库确认收货");
        }
        if (ReturnStatus.COMPLETED.name().equals(ro.getStatus())) {
            return new ReturnTxOutcome(ro.getId(), null, true);
        }
        if (!isShippedStatus(order.getStatus())) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID, "未出库订单禁止整箱退货入库");
        }
        ensureOrderReturnable(order);
        if (ReturnStatus.GOODS_RECEIVED.name().equals(ro.getStatus())) {
            OnlineRefundTrigger retrigger = RefundType.ORIGINAL.name().equals(ro.getRefundType())
                    ? buildOnlineRetrigger(ro, order) : null;
            return new ReturnTxOutcome(ro.getId(), retrigger, false);
        }
        if (!ReturnStatus.APPROVED.name().equals(ro.getStatus())) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID);
        }
        List<ReturnItem> items = returnItemMapper.selectByReturnId(ro.getId());
        Map<Long, String> disposeMap = new HashMap<>();
        if (request == null || request.items() == null || request.items().isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "收货处置明细不能为空");
        }
        Set<Long> expectedIds = new HashSet<>();
        for (ReturnItem item : items) {
            expectedIds.add(item.getId());
        }
        for (ReturnDisposeItem di : request.items()) {
            if (di == null || di.returnItemId() == null || !expectedIds.contains(di.returnItemId())) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "处置明细包含无效退货明细");
            }
            String dispose = di.disposeType() == null ? "" : di.disposeType().trim();
            if (!StockDisposeType.GOOD_STOCK.name().equals(dispose)
                    && !StockDisposeType.SCRAP_STOCK.name().equals(dispose)) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "disposeType 仅支持 GOOD_STOCK/SCRAP_STOCK");
            }
            if (disposeMap.put(di.returnItemId(), dispose) != null) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "处置明细不能重复");
            }
        }
        if (disposeMap.size() != expectedIds.size()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "必须为每条退货明细选择处置方式");
        }
        if (order.getWarehouseId() == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "订单缺少发货仓，无法退货入库");
        }
        for (ReturnItem item : items) {
            String dispose = disposeMap.get(item.getId());
            int marked = returnItemMapper.markDispose(item.getId(), ro.getId(), dispose);
            if (marked != 1) {
                throw new BizException(ReturnErrorCode.STATUS_INVALID);
            }
            String bizNo = ro.getReturnNo() + ":" + item.getId();
            if (StockDisposeType.GOOD_STOCK.name().equals(dispose)) {
                warehouseStockFacade.returnGoodIn(order.getWarehouseId(), item.getSkuId(), item.getQty(),
                        bizNo, operatorId, "售后退货良品入库-" + ro.getReturnNo());
            } else {
                warehouseStockFacade.returnScrapIn(order.getWarehouseId(), item.getSkuId(), item.getQty(),
                        bizNo, operatorId, "售后退货报损隔离-" + ro.getReturnNo());
            }
        }
        int affected = returnOrderMapper.casGoodsReceived(ro.getId(), ro.getVersion(), operatorId,
                LocalDateTime.now());
        if (affected != 1) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID);
        }
        ReturnOrder received = returnOrderMapper.selectById(ro.getId());
        if (GiftRefundMode.RETURN_GIFT.name().equals(received.getGiftRefundMode())) {
            persistDelayedReturnGiftDeduct(order, received);
        }
        return settleReadyInsideTx(received, order, operatorId);
    }

    /** RETURN_GOODS + RETURN_GIFT 延迟到实物确认收货时才累计 biz_return_gift_deduct.D0 */
    private void persistDelayedReturnGiftDeduct(Order order, ReturnOrder ro) {
        List<ReturnItem> items = returnItemMapper.selectByReturnId(ro.getId());
        LinkedHashMap<Long, Integer> requested = new LinkedHashMap<>();
        for (ReturnItem item : items) {
            if (OrderItemType.NORMAL.name().equals(item.getItemType())) {
                requested.merge(item.getOrderItemId(), item.getQty(), Integer::sum);
            }
        }
        if (requested.isEmpty()) {
            return;
        }
        List<OrderItem> orderItems = orderQueryService.loadItems(order.getId());
        ReturnCalculator.Calculation calc = returnCalculator.calculate(order, orderItems, requested,
                ro.getReturnType(), ro.getGiftRefundMode(), ro.getId());
        persistGiftEffects(order, ro, calc, true);
    }

    // ---------- 对公已核销单财务结算 ----------

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReturnOrder offlineSettle(Long returnId, OfflineSettleRequest request, Long operatorId) {
        ReturnOrder snapshot = requireReturn(returnId);
        Order order = orderMapper.selectByIdForUpdate(snapshot.getOrderId());
        if (order == null) {
            throw new BizException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        ReturnOrder ro = returnOrderMapper.selectByIdForUpdate(returnId);
        if (ro == null) {
            throw new BizException(ReturnErrorCode.NOT_FOUND);
        }
        if (ReturnStatus.COMPLETED.name().equals(ro.getStatus())) {
            return ro;
        }
        ensureOrderReturnable(order);
        if (!PaymentChannel.OFFLINE_TRANSFER.name().equals(order.getPayChannel())) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID, "仅线下对公转账订单支持财务线下结算");
        }
        String expectedStatus = expectedReadyStatus(ro);
        if (!expectedStatus.equals(ro.getStatus())) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID);
        }
        BigDecimal actualRefund = OrderItemSupport.scale(ro.getActualRefundAmount());
        if (actualRefund == null || actualRefund.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID, "无实际退款金额");
        }
        String refundType = request.refundType() == null ? "" : request.refundType().trim();
        String voucherNo = trimToNull(request.manualRefundVoucherNo());
        String remark = trimToNull(request.remark());
        if (RefundType.PREPAY.name().equals(refundType)) {
            CreditReturnOffsetSpi spi = creditReturnOffsetSpiProvider.getIfAvailable();
            if (spi == null) {
                throw new BizException(CommonErrorCode.UNSUPPORTED_OPERATION, "预存款退款通道未实现");
            }
            spi.depositToPrepay(new CreditPrepayDepositCommand(ro.getStoreId(), actualRefund,
                    PrepayLedgerBizType.OFFLINE_VERIFY_REFUND, ro.getId(), ro.getReturnNo(), operatorId,
                    remark == null ? "对公已核销单售后退预存款" : remark,
                    "prepay:in:OFFLINE_VERIFY_REFUND:" + ro.getId()));
            return completeReturn(ro, order, RefundType.PREPAY.name(), null, null, operatorId,
                    LocalDateTime.now(), true);
        }
        if (RefundType.MANUAL_REFUND.name().equals(refundType)) {
            if (voucherNo == null) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "MANUAL_REFUND 必须录入线下退款回单号");
            }
            if (voucherNo.length() > 64) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "线下退款回单号过长");
            }
            return completeReturn(ro, order, RefundType.MANUAL_REFUND.name(), null, voucherNo, operatorId,
                    LocalDateTime.now(), true);
        }
        throw new BizException(CommonErrorCode.BAD_REQUEST, "refundType 仅支持 PREPAY/MANUAL_REFUND");
    }

    // ---------- 线上退款成功回调（来自 payment） ----------

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReturnOrder completeOnlineRefund(ReturnRefundCompletedEvent event) {
        if (event == null || event.returnId() == null) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "售后退款回调不完整");
        }
        ReturnOrder snapshot = requireReturn(event.returnId());
        if (ReturnStatus.COMPLETED.name().equals(snapshot.getStatus())) {
            return snapshot;
        }
        Order order = orderMapper.selectByIdForUpdate(snapshot.getOrderId());
        if (order == null) {
            throw new BizException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        ReturnOrder ro = returnOrderMapper.selectByIdForUpdate(event.returnId());
        if (ro == null) {
            throw new BizException(ReturnErrorCode.NOT_FOUND);
        }
        if (ReturnStatus.COMPLETED.name().equals(ro.getStatus())) {
            return ro;
        }
        ensureOrderReturnable(order);
        if (event.orderId() != null && !event.orderId().equals(ro.getOrderId())) {
            throw new BizException(CommonErrorCode.CONFLICT, "售后退款回调订单与退货单不一致");
        }
        if (event.bizType() != null && !event.bizType().equals(ro.getReturnType())) {
            throw new BizException(CommonErrorCode.CONFLICT, "售后退款业务类型与退货单不一致");
        }
        BigDecimal actualRefund = OrderItemSupport.scale(ro.getActualRefundAmount());
        if (event.refundAmount() == null || actualRefund == null
                || event.refundAmount().compareTo(actualRefund) != 0) {
            throw new BizException(CommonErrorCode.CONFLICT, "售后退款金额与退货单不一致");
        }
        LocalDateTime time = event.successTime() == null ? LocalDateTime.now() : event.successTime();
        return completeReturn(ro, order, RefundType.ORIGINAL.name(), event.refundId(), null, null, time, false);
    }

    // ---------- 内部结算与完成 ----------

    private ReturnTxOutcome settleReadyInsideTx(ReturnOrder ro, Order order, Long operatorId) {
        BigDecimal actualRefund = OrderItemSupport.scale(ro.getActualRefundAmount() == null
                ? OrderItemSupport.zero() : ro.getActualRefundAmount());
        if (actualRefund.compareTo(BigDecimal.ZERO) <= 0) {
            completeReturn(ro, order, null, null, null, operatorId, LocalDateTime.now(), true);
            return new ReturnTxOutcome(ro.getId(), null, true);
        }
        boolean credit = SettlementType.CREDIT.name().equals(order.getSettlementType())
                || SettlementType.CREDIT.name().equals(order.getPayChannel());
        if (credit) {
            if (!creditBilledStatus(order.getStatus())) {
                throw new BizException(ReturnErrorCode.STATUS_INVALID,
                        "赊销订单未出库（未生成月结账单），无法冲抵账单");
            }
            CreditReturnOffsetSpi spi = creditReturnOffsetSpiProvider.getIfAvailable();
            if (spi == null) {
                throw new BizException(CommonErrorCode.UNSUPPORTED_OPERATION, "赊销退货冲抵通道未实现");
            }
            spi.offsetReturnAgainstOrderBill(new CreditReturnOffsetCommand(ro.getId(), order.getId(),
                    ro.getStoreId(), actualRefund, operatorId, "售后退货冲抵-" + ro.getReturnType()));
            completeReturn(ro, order, RefundType.CREDIT_RELEASE.name(), null, null, operatorId,
                    LocalDateTime.now(), true);
            return new ReturnTxOutcome(ro.getId(), null, true);
        }
        if (PaymentChannel.OFFLINE_TRANSFER.name().equals(order.getPayChannel())) {
            return new ReturnTxOutcome(ro.getId(), null, false);
        }
        if (PaymentChannel.WECHAT_JSAPI.name().equals(order.getPayChannel())
                || PaymentChannel.WECHAT_APP.name().equals(order.getPayChannel())
                || PaymentChannel.ALIPAY_APP.name().equals(order.getPayChannel())) {
            int reserved = orderMapper.casAddRefundedAmount(order.getId(), actualRefund);
            if (reserved != 1) {
                throw new BizException(ReturnErrorCode.QTY_OR_REFUND_EXCEEDED, "退款金额超过可退上限");
            }
            String expectedStatus = expectedReadyStatus(ro);
            int marked = returnOrderMapper.casSetRefundType(ro.getId(), expectedStatus, RefundType.ORIGINAL.name());
            if (marked != 1) {
                throw new BizException(ReturnErrorCode.STATUS_INVALID);
            }
            ReturnOrder updated = returnOrderMapper.selectById(ro.getId());
            OnlineRefundTrigger trigger = new OnlineRefundTrigger(order.getId(), order.getOrderNo(),
                    order.getPayChannel(), updated.getId(), updated.getReturnNo(), updated.getReturnType(),
                    actualRefund, "AFTER_SALE_REFUND:" + updated.getReturnNo());
            return new ReturnTxOutcome(updated.getId(), trigger, false);
        }
        throw new BizException(ReturnErrorCode.STATUS_INVALID, "不支持的售后退款路由");
    }

    /**
     * 将就绪退货单置为 COMPLETED 并更新订单（原子上限）、整单全退判定与钩子；幂等。
     * addOrderRefunded=true 时累加订单 refunded_amount（原子上限）；线上路径已在就绪事务内预占，传 false。
     */
    private ReturnOrder completeReturn(ReturnOrder ro, Order order, String refundType, Long refundId,
                                       String manualVoucherNo, Long operatorId, LocalDateTime now,
                                       boolean addOrderRefunded) {
        if (ReturnStatus.COMPLETED.name().equals(ro.getStatus())) {
            return ro;
        }
        String expectedStatus = expectedReadyStatus(ro);
        if (!expectedStatus.equals(ro.getStatus())) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID);
        }
        if (addOrderRefunded) {
            BigDecimal actualRefund = OrderItemSupport.scale(ro.getActualRefundAmount() == null
                    ? OrderItemSupport.zero() : ro.getActualRefundAmount());
            int affected = orderMapper.casAddRefundedAmount(order.getId(), actualRefund);
            if (affected != 1) {
                throw new BizException(ReturnErrorCode.QTY_OR_REFUND_EXCEEDED, "退款金额超过可退上限");
            }
        }
        int completed = returnOrderMapper.casComplete(ro.getId(), expectedStatus, ro.getVersion(), refundType,
                refundId, manualVoucherNo, operatorId, now);
        if (completed != 1) {
            ReturnOrder latest = returnOrderMapper.selectById(ro.getId());
            if (latest != null && ReturnStatus.COMPLETED.name().equals(latest.getStatus())) {
                return latest;
            }
            throw new BizException(ReturnErrorCode.STATUS_INVALID);
        }
        ReturnOrder completedRo = returnOrderMapper.selectById(ro.getId());
        int inFlight = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM biz_return_order WHERE order_id = ? AND id <> ? AND deleted = 0 "
                        + "AND status IN ('PENDING','APPROVED','GOODS_RECEIVED')",
                Integer.class, order.getId(), ro.getId());
        boolean full = inFlight == 0 && allMainReturned(order.getId());
        if (full) {
            int marked = orderMapper.casMarkAfterSaleRefunded(order.getId(), now);
            if (marked != 1) {
                Order latestOrder = orderMapper.selectById(order.getId());
                if (latestOrder == null || !OrderStatus.REFUNDED.name().equals(latestOrder.getStatus())) {
                    throw new BizException(CommonErrorCode.CONFLICT, "订单状态不允许置为已退款");
                }
            }
        }
        if (isUnshippedStatus(order.getStatus())) {
            releaseUnshippedLockedStock(order, ro, full, operatorId);
        }
        OrderReturnCompletedEvent event = new OrderReturnCompletedEvent(order.getId(), completedRo.getId(),
                OrderItemSupport.scale(completedRo.getGoodsRefundAmount()),
                OrderItemSupport.scale(order.getGoodsAmount() == null
                        ? OrderItemSupport.zero() : order.getGoodsAmount()),
                full, now);
        returnCompletedHookProvider.orderedStream().forEach(hook -> hook.onReturnCompleted(event));
        return completedRo;
    }

    /**
     * 未出库订单售后完结时严禁入库，改为释放锁定库存回 available：
     * 部分退货按本次退回数量释放；全单退清（full）释放所有明细剩余锁库（含赠品）。
     */
    private void releaseUnshippedLockedStock(Order order, ReturnOrder ro, boolean full, Long operatorId) {
        if (order.getWarehouseId() == null) {
            return;
        }
        java.util.TreeMap<Long, Integer> merged = new java.util.TreeMap<>();
        if (full) {
            List<OrderItem> orderItems = orderQueryService.loadItems(order.getId());
            Map<Long, Integer> previousCompleted = new HashMap<>();
            List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                    SELECT ri.order_item_id, SUM(ri.qty) AS qty
                      FROM biz_return_item ri JOIN biz_return_order r ON r.id = ri.return_id
                     WHERE r.order_id = ? AND r.deleted = 0 AND r.status = 'COMPLETED' AND r.id <> ?
                     GROUP BY ri.order_item_id
                    """, order.getId(), ro.getId());
            for (Map<String, Object> row : rows) {
                previousCompleted.put(((Number) row.get("order_item_id")).longValue(),
                        ((Number) row.get("qty")).intValue());
            }
            for (OrderItem item : orderItems) {
                int ordered = item.getQty() == null ? 0 : item.getQty();
                int releasedBefore = previousCompleted.getOrDefault(item.getId(), 0);
                int remaining = ordered - releasedBefore;
                if (remaining > 0) {
                    merged.merge(item.getSkuId(), remaining, Integer::sum);
                }
            }
        } else {
            for (ReturnItem item : returnItemMapper.selectByReturnId(ro.getId())) {
                if (item.getQty() != null && item.getQty() > 0) {
                    merged.merge(item.getSkuId(), item.getQty(), Integer::sum);
                }
            }
        }
        if (merged.isEmpty()) {
            return;
        }
        List<StockItem> items = new ArrayList<>();
        merged.forEach((skuId, qty) -> items.add(new StockItem(skuId, qty)));
        warehouseStockFacade.releaseStocks(order.getWarehouseId(), items, ro.getReturnNo() + ":REL", operatorId);
    }

    private void ensureNoActiveInvoice(Order order) {
        InvoiceOrderGuardSpi guard = invoiceOrderGuardSpiProvider.getIfAvailable();
        if (guard != null && guard.hasActiveInvoiceRequest(order.getId())) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID,
                    "订单存在有效开票申请：SUBMITTED/PROCESSING 请财务驳回开票申请，ISSUED 请财务先录入红字发票执行红冲后再申请售后");
        }
    }

    private void fireRejectedOrCancelled(Long orderId, Long returnId, String status) {
        OrderReturnRejectedOrCancelledEvent event = new OrderReturnRejectedOrCancelledEvent(orderId, returnId,
                status, LocalDateTime.now());
        returnRejectedOrCancelledHookProvider.orderedStream()
                .forEach(hook -> hook.onReturnRejectedOrCancelled(event));
    }

    private static boolean isShippedStatus(String status) {
        return OrderStatus.SHIPPED.name().equals(status) || OrderStatus.RECEIVED.name().equals(status)
                || OrderStatus.COMPLETED.name().equals(status);
    }

    private static boolean isUnshippedStatus(String status) {
        return OrderStatus.PAID_WAIT_PICK.name().equals(status) || OrderStatus.PICKING.name().equals(status);
    }

    /** 后台受控重试线上售后退款：仅已审核/已收货且退款类型为 ORIGINAL 的线上订单允许，返回重新触发所需的退款数据 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OnlineRefundTrigger prepareRetryOnlineRefund(Long returnId) {
        ReturnOrder snapshot = requireReturn(returnId);
        Order order = orderMapper.selectByIdForUpdate(snapshot.getOrderId());
        if (order == null) {
            throw new BizException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        ReturnOrder ro = returnOrderMapper.selectByIdForUpdate(returnId);
        if (ro == null) {
            throw new BizException(ReturnErrorCode.NOT_FOUND);
        }
        if (ReturnStatus.COMPLETED.name().equals(ro.getStatus())) {
            return null;
        }
        if (!ReturnStatus.APPROVED.name().equals(ro.getStatus())
                && !ReturnStatus.GOODS_RECEIVED.name().equals(ro.getStatus())) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID, "仅退款中/待退款的售后单允许重试退款");
        }
        if (!RefundType.ORIGINAL.name().equals(ro.getRefundType())) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID, "仅线上原路退款售后单支持重试退款");
        }
        ensureOrderReturnable(order);
        OnlineRefundTrigger trigger = buildOnlineRetrigger(ro, order);
        if (trigger == null) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID, "非线上支付订单或不需退款");
        }
        return trigger;
    }

    private boolean allMainReturned(Long orderId) {
        List<OrderItem> items = orderQueryService.loadItems(orderId);
        boolean hasMain = false;
        for (OrderItem item : items) {
            if (!OrderItemType.NORMAL.name().equals(item.getItemType())) {
                continue;
            }
            hasMain = true;
            Integer total = jdbcTemplate.queryForObject(
                    "SELECT COALESCE(SUM(ri.qty), 0) FROM biz_return_item ri "
                            + "JOIN biz_return_order r ON r.id = ri.return_id "
                            + "WHERE r.order_id = ? AND r.deleted = 0 AND r.status = 'COMPLETED' "
                            + "AND ri.order_item_id = ?",
                    Integer.class, orderId, item.getId());
            if (total == null || item.getQty() == null || !total.equals(item.getQty())) {
                return false;
            }
        }
        return hasMain;
    }

    private static boolean creditBilledStatus(String status) {
        return OrderStatus.SHIPPED.name().equals(status) || OrderStatus.RECEIVED.name().equals(status)
                || OrderStatus.COMPLETED.name().equals(status);
    }

    private void ensureOrderReturnable(Order order) {
        if (!ALLOWED_ORDER_STATUS.contains(order.getStatus())) {
            throw new BizException(ReturnErrorCode.STATUS_INVALID, "订单当前状态不允许售后操作");
        }
    }

    private OnlineRefundTrigger buildOnlineRetrigger(ReturnOrder ro, Order order) {
        BigDecimal actualRefund = OrderItemSupport.scale(ro.getActualRefundAmount() == null
                ? OrderItemSupport.zero() : ro.getActualRefundAmount());
        if (actualRefund.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        boolean online = PaymentChannel.WECHAT_JSAPI.name().equals(order.getPayChannel())
                || PaymentChannel.WECHAT_APP.name().equals(order.getPayChannel())
                || PaymentChannel.ALIPAY_APP.name().equals(order.getPayChannel());
        if (!online) {
            return null;
        }
        return new OnlineRefundTrigger(order.getId(), order.getOrderNo(), order.getPayChannel(), ro.getId(),
                ro.getReturnNo(), ro.getReturnType(), actualRefund, "AFTER_SALE_REFUND:" + ro.getReturnNo());
    }

    private String expectedReadyStatus(ReturnOrder ro) {
        return ReturnType.DAMAGE_REFUND.name().equals(ro.getReturnType())
                ? ReturnStatus.APPROVED.name() : ReturnStatus.GOODS_RECEIVED.name();
    }

    // ---------- 明细与赠品落库辅助 ----------

    private List<ReturnItem> insertReturnItems(ReturnOrder ro, ReturnCalculator.Calculation calc,
                                               String evidenceJson) {
        List<ReturnItem> result = new ArrayList<>();
        boolean damage = ReturnType.DAMAGE_REFUND.name().equals(ro.getReturnType());
        for (ReturnCalculator.PlannedItem planned : calc.items()) {
            OrderItem oi = planned.orderItem();
            ReturnItem item = new ReturnItem();
            item.setId(IdWorker.getId());
            item.setReturnId(ro.getId());
            item.setOrderItemId(oi.getId());
            item.setSkuId(oi.getSkuId());
            item.setItemType(oi.getItemType());
            item.setQty(planned.qty());
            item.setUnitPrice(OrderItemSupport.scale(oi.getUnitPrice() == null
                    ? OrderItemSupport.zero() : oi.getUnitPrice()));
            item.setRefundAmount(planned.refundAmount());
            item.setRefundDeductType(planned.refundDeductType());
            item.setImageUrls(damage ? evidenceJson : null);
            returnItemMapper.insert(item);
            result.add(item);
        }
        return result;
    }

    private void persistGiftEffects(Order order, ReturnOrder ro, ReturnCalculator.Calculation calc,
                                    boolean applyReturnGift) {
        for (ReturnCalculator.PlannedGiftEffect effect : calc.giftEffects()) {
            if (!effect.update()) {
                continue;
            }
            if (!applyReturnGift && GiftRefundMode.RETURN_GIFT.name().equals(effect.mode())) {
                // RETURN_GOODS + RETURN_GIFT：审核通过不更新 D0，待仓库确认收货后再累计
                continue;
            }
            var existing = returnGiftDeductMapper.selectByOrderAndGiftLine(order.getId(), effect.giftLineId());
            if (existing == null) {
                com.beverage.platform.order.entity.ReturnGiftDeduct deduct =
                        new com.beverage.platform.order.entity.ReturnGiftDeduct();
                deduct.setId(IdWorker.getId());
                deduct.setOrderId(order.getId());
                deduct.setGiftLineId(effect.giftLineId());
                deduct.setReturnId(ro.getId());
                deduct.setDeductAmount(effect.cumulativeDeduct());
                deduct.setLastMode(effect.mode());
                try {
                    returnGiftDeductMapper.insert(deduct);
                } catch (DuplicateKeyException e) {
                    var raced = returnGiftDeductMapper.selectByOrderAndGiftLine(order.getId(), effect.giftLineId());
                    if (raced == null || returnGiftDeductMapper.updateCumulative(raced.getId(), ro.getId(),
                            effect.cumulativeDeduct(), effect.mode()) != 1) {
                        throw new BizException(CommonErrorCode.CONFLICT, "赠品扣减并发冲突");
                    }
                }
            } else {
                int affected = returnGiftDeductMapper.updateCumulative(existing.getId(), ro.getId(),
                        effect.cumulativeDeduct(), effect.mode());
                if (affected != 1) {
                    throw new BizException(CommonErrorCode.CONFLICT, "赠品扣减并发冲突");
                }
            }
        }
        for (ReturnCalculator.PlannedDebt debt : calc.debts()) {
            ReturnGiftDebt entity = new ReturnGiftDebt();
            entity.setId(IdWorker.getId());
            entity.setOrderId(order.getId());
            entity.setReturnId(ro.getId());
            entity.setReturnNo(ro.getReturnNo());
            entity.setStoreId(ro.getStoreId());
            entity.setGiftLineId(debt.giftLineId());
            entity.setDebtAmount(debt.debtAmount());
            entity.setPaidAmount(OrderItemSupport.zero());
            entity.setStatus(ReturnGiftDebtStatus.UNPAID.name());
            entity.setIdempotentKey("giftdebt:" + ro.getId() + ":" + debt.giftLineId());
            try {
                returnGiftDebtMapper.insert(entity);
            } catch (DuplicateKeyException e) {
                log.warn("gift debt already exists returnId={} giftLineId={}", ro.getId(), debt.giftLineId());
            }
        }
    }

    private LinkedHashMap<Long, Integer> validateRequestItems(List<ReturnItemRequest> items) {
        if (items == null || items.isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "退货明细不能为空");
        }
        LinkedHashMap<Long, Integer> requested = new LinkedHashMap<>();
        for (ReturnItemRequest item : items) {
            if (item == null || item.orderItemId() == null || item.qty() == null || item.qty() <= 0) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "退货明细不合法");
            }
            if (requested.put(item.orderItemId(), item.qty()) != null) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "退货明细存在重复明细行");
            }
        }
        return requested;
    }

    private ReturnOrder requireReturn(Long returnId) {
        ReturnOrder ro = returnId == null ? null : returnOrderMapper.selectById(returnId);
        if (ro == null) {
            throw new BizException(ReturnErrorCode.NOT_FOUND);
        }
        return ro;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
