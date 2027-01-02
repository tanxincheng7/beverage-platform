package com.beverage.platform.order.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.constant.BusinessConstants;
import com.beverage.platform.common.enums.DeliveryType;
import com.beverage.platform.common.enums.OrderItemType;
import com.beverage.platform.common.enums.OrderSource;
import com.beverage.platform.common.enums.OrderStatus;
import com.beverage.platform.common.enums.SettlementType;
import com.beverage.platform.common.enums.StoreMemberRole;
import com.beverage.platform.common.enums.WarehouseStatus;
import com.beverage.platform.common.exception.AuthErrorCode;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.CreditFreezeResult;
import com.beverage.platform.common.spi.CreditOrderSpi;
import com.beverage.platform.common.spi.OrderShippedCommissionEvent;
import com.beverage.platform.common.spi.OrderShippedCommissionHook;
import com.beverage.platform.common.spi.OrderShippedCommissionItem;
import com.beverage.platform.common.spi.StoreContextProvider;
import com.beverage.platform.common.spi.StoreLastOrderUpdater;
import com.beverage.platform.customer.facade.StoreSnapshotFacade;
import com.beverage.platform.customer.facade.StoreSnapshotInfo;
import com.beverage.platform.order.dto.ConfirmDeliveryRequest;
import com.beverage.platform.order.dto.DeliverySlipItemVo;
import com.beverage.platform.order.dto.DeliverySlipVo;
import com.beverage.platform.order.dto.OrderDetailVo;
import com.beverage.platform.order.dto.ShipRequest;
import com.beverage.platform.order.entity.Order;
import com.beverage.platform.order.entity.OrderItem;
import com.beverage.platform.order.error.OrderErrorCode;
import com.beverage.platform.order.mapper.OrderMapper;
import com.beverage.platform.warehouse.error.WarehouseErrorCode;
import com.beverage.platform.warehouse.facade.StockItem;
import com.beverage.platform.warehouse.facade.WarehouseFacade;
import com.beverage.platform.warehouse.facade.WarehouseInfo;
import com.beverage.platform.warehouse.facade.WarehouseStockFacade;

/**
 * 订单履约：配货锁单（PAID_WAIT_PICK → PICKING，与秒退并发互斥）、人工改派、出库、送货单、签收、赊销确认。
 */
@Service
public class OrderFulfillmentService {

    private final OrderMapper orderMapper;
    private final OrderQueryService orderQueryService;
    private final WarehouseFacade warehouseFacade;
    private final WarehouseStockFacade warehouseStockFacade;
    private final StoreContextProvider storeContextProvider;
    private final StoreLastOrderUpdater storeLastOrderUpdater;
    private final ObjectProvider<CreditOrderSpi> creditSpiProvider;
    private final ObjectProvider<OrderShippedCommissionHook> commissionHookProvider;
    private final StoreSnapshotFacade storeSnapshotFacade;
    private final JdbcTemplate jdbcTemplate;

    public OrderFulfillmentService(OrderMapper orderMapper,
                                   OrderQueryService orderQueryService,
                                   WarehouseFacade warehouseFacade,
                                   WarehouseStockFacade warehouseStockFacade,
                                   StoreContextProvider storeContextProvider,
                                   StoreLastOrderUpdater storeLastOrderUpdater,
                                   ObjectProvider<CreditOrderSpi> creditSpiProvider,
                                   ObjectProvider<OrderShippedCommissionHook> commissionHookProvider,
                                   StoreSnapshotFacade storeSnapshotFacade,
                                   JdbcTemplate jdbcTemplate) {
        this.orderMapper = orderMapper;
        this.orderQueryService = orderQueryService;
        this.warehouseFacade = warehouseFacade;
        this.warehouseStockFacade = warehouseStockFacade;
        this.storeContextProvider = storeContextProvider;
        this.storeLastOrderUpdater = storeLastOrderUpdater;
        this.creditSpiProvider = creditSpiProvider;
        this.commissionHookProvider = commissionHookProvider;
        this.storeSnapshotFacade = storeSnapshotFacade;
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 开始配货/锁单：PAID_WAIT_PICK → PICKING（先锁订单行再校验在途售后，version CAS；同操作人重复点击幂等） */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderDetailVo startPicking(Long orderId, Long operatorId) {
        Order order = lockOrder(orderId);
        if (OrderStatus.PICKING.name().equals(order.getStatus()) && Objects.equals(operatorId, order.getPickBy())) {
            return orderQueryService.detail(order);
        }
        if (hasInflightReturn(orderId)) {
            throw new BizException(OrderErrorCode.STATUS_INVALID, "订单存在在途售后单，禁止配货/出库");
        }
        if (!OrderStatus.PAID_WAIT_PICK.name().equals(order.getStatus())) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        LocalDateTime now = LocalDateTime.now();
        int affected = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getId, orderId)
                .eq(Order::getStatus, OrderStatus.PAID_WAIT_PICK.name())
                .eq(Order::getVersion, order.getVersion())
                .set(Order::getStatus, OrderStatus.PICKING.name())
                .set(Order::getPickTime, now)
                .set(Order::getPickBy, operatorId)
                .set(Order::getUpdateBy, operatorId)
                .setSql("version = version + 1"));
        if (affected != 1) {
            Order latest = orderMapper.selectById(orderId);
            if (latest != null && OrderStatus.PICKING.name().equals(latest.getStatus())
                    && Objects.equals(operatorId, latest.getPickBy())) {
                return orderQueryService.detail(latest);
            }
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        return orderQueryService.detailById(orderId);
    }

    /** 人工改派换仓：仅 PAID_WAIT_PICK；bizNo = orderNo:reassign:{seq}；按剩余可发数量迁移锁库（拦截在途售后） */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderDetailVo reassignWarehouse(Long orderId, Long newWarehouseId, Long operatorId) {
        Order order = lockOrder(orderId);
        if (!OrderStatus.PAID_WAIT_PICK.name().equals(order.getStatus())) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        if (hasInflightReturn(orderId)) {
            throw new BizException(OrderErrorCode.STATUS_INVALID, "订单存在在途售后单，禁止配货/出库");
        }
        if (Objects.equals(order.getWarehouseId(), newWarehouseId)) {
            throw new BizException(WarehouseErrorCode.SAME_WAREHOUSE);
        }
        WarehouseInfo targetWarehouse = warehouseFacade.getWarehouse(newWarehouseId);
        if (!WarehouseStatus.ENABLED.name().equals(targetWarehouse.status())) {
            throw new BizException(WarehouseErrorCode.WAREHOUSE_NOT_FOUND, "目标仓已停用");
        }
        List<OrderItem> items = orderQueryService.loadItems(orderId);
        List<StockItem> stockItems = remainingStockItems(items);
        if (order.getWarehouseId() != null && stockItems.isEmpty()) {
            throw new BizException(OrderErrorCode.STATUS_INVALID, "订单无剩余可发数量，禁止换仓");
        }
        int seqAffected = orderMapper.incrementReassignSeq(orderId);
        if (seqAffected != 1) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        Order seqOrder = orderMapper.selectById(orderId);
        if (seqOrder == null || seqOrder.getReassignSeq() == null) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        int seq = seqOrder.getReassignSeq();
        String bizNo = order.getOrderNo() + ":reassign:" + seq;
        warehouseStockFacade.reassignOrderStock(order.getWarehouseId(), newWarehouseId, stockItems, bizNo, operatorId);
        int affected = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getId, orderId)
                .eq(Order::getStatus, OrderStatus.PAID_WAIT_PICK.name())
                .eq(Order::getVersion, order.getVersion())
                .set(Order::getWarehouseId, newWarehouseId)
                .set(Order::getUpdateBy, operatorId)
                .setSql("version = version + 1"));
        if (affected != 1) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        return orderQueryService.detailById(orderId);
    }

    /** 出库发货：先锁订单行再校验在途售后，PICKING → SHIPPED；校验配送字段、实扣锁定库存（主品+赠品）、写 auto_receive_at、赊销出库通知 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderDetailVo ship(Long orderId, ShipRequest request, Long operatorId) {
        Order order = lockOrder(orderId);
        if (!OrderStatus.PICKING.name().equals(order.getStatus())) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        if (hasInflightReturn(orderId)) {
            throw new BizException(OrderErrorCode.STATUS_INVALID, "订单存在在途售后单，禁止配货/出库");
        }
        List<OrderItem> items = orderQueryService.loadItems(orderId);
        List<StockItem> shipItems = remainingStockItems(items);
        if (order.getWarehouseId() != null && shipItems.isEmpty()) {
            throw new BizException(OrderErrorCode.STATUS_INVALID, "订单无剩余可发数量，禁止出库");
        }
        boolean creditOrder = SettlementType.CREDIT.name().equals(order.getSettlementType());
        CreditOrderSpi creditSpi = creditOrder ? creditSpiProvider.getIfAvailable() : null;
        if (creditOrder && creditSpi == null) {
            throw new BizException(CommonErrorCode.UNSUPPORTED_OPERATION);
        }
        DeliveryType deliveryType = DeliveryType.valueOf(order.getDeliveryType());
        String logisticsNo = trimToNull(request == null ? null : request.logisticsNo());
        String driverName = trimToNull(request == null ? null : request.driverName());
        String driverPlate = trimToNull(request == null ? null : request.driverPlate());
        if (deliveryType == DeliveryType.THIRD_PARTY_LOGISTICS && logisticsNo == null) {
            throw new BizException(OrderErrorCode.DELIVERY_INFO_INVALID, "第三方物流必须提供物流单号");
        }
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime autoReceiveAt = now.plusDays(autoReceiveDays());
        int affected = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getId, orderId)
                .eq(Order::getStatus, OrderStatus.PICKING.name())
                .eq(Order::getVersion, order.getVersion())
                .set(Order::getStatus, OrderStatus.SHIPPED.name())
                .set(Order::getShippedTime, now)
                .set(Order::getAutoReceiveAt, autoReceiveAt)
                .set(Order::getAfterSaleExpireAt, autoReceiveAt)
                .set(Order::getLogisticsNo, logisticsNo)
                .set(Order::getDriverName, driverName)
                .set(Order::getDriverPlate, driverPlate)
                .set(Order::getUpdateBy, operatorId)
                .setSql("version = version + 1"));
        if (affected != 1) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        if (order.getWarehouseId() != null && !shipItems.isEmpty()) {
            warehouseStockFacade.deductOutStocks(order.getWarehouseId(), shipItems, order.getOrderNo(), operatorId);
        }
        if (creditOrder) {
            creditSpi.onOrderShipped(orderId, order.getStoreId(), order.getTotalAmount(), now);
        }
        OrderShippedCommissionHook commissionHook = commissionHookProvider.getIfAvailable();
        if (commissionHook != null) {
            StoreSnapshotInfo store = storeSnapshotFacade.getStoreSnapshot(order.getStoreId());
            // 佣金计提以实际出库数量/金额为准：未出库已退完的箱数不得再计佣
            List<OrderShippedCommissionItem> commissionItems = shippedCommissionItems(items);
            BigDecimal shippedGoodsAmount = OrderItemSupport.zero();
            for (OrderShippedCommissionItem commissionItem : commissionItems) {
                shippedGoodsAmount = shippedGoodsAmount.add(commissionItem.lineAmount());
            }
            shippedGoodsAmount = OrderItemSupport.scale(shippedGoodsAmount);
            BigDecimal freightAmount = OrderItemSupport.scale(order.getFreightAmount());
            BigDecimal preShipReturnedMain = preShipReturnedMainAmount(items);
            commissionHook.onOrderShipped(new OrderShippedCommissionEvent(orderId, order.getOrderNo(),
                    order.getStoreId(), store == null ? null : store.ownerUserId(), order.getUserId(),
                    order.getSalesmanId(), order.getSettlementType(), order.getPayChannel(),
                    shippedGoodsAmount, freightAmount, OrderItemSupport.scale(shippedGoodsAmount.add(freightAmount)),
                    now, autoReceiveAt, commissionItems, preShipReturnedMain));
        }
        return orderQueryService.detailById(orderId);
    }

    /** 锁定订单行（与退货提交/审核同一把行锁串行化，消除在途售后检查-后行动竞态） */
    private Order lockOrder(Long orderId) {
        Order order = orderId == null ? null : orderMapper.selectByIdForUpdate(orderId);
        if (order == null) {
            throw new BizException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        return order;
    }

    private boolean hasInflightReturn(Long orderId) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM biz_return_order
                 WHERE order_id = ? AND deleted = 0
                   AND status IN ('PENDING', 'APPROVED', 'GOODS_RECEIVED')
                """, Integer.class, orderId);
        return count != null && count > 0;
    }

    /** 发货仅扣除剩余可发数量（qty - refunded_qty）；剩余为 0 的明细不扣库存 */
    private static List<StockItem> remainingStockItems(List<OrderItem> items) {
        java.util.Map<Long, Integer> merged = new java.util.TreeMap<>();
        for (OrderItem item : items) {
            int remaining = remainingQty(item);
            if (remaining > 0) {
                merged.merge(item.getSkuId(), remaining, Integer::sum);
            }
        }
        List<StockItem> result = new java.util.ArrayList<>();
        merged.forEach((skuId, qty) -> result.add(new StockItem(skuId, qty)));
        return result;
    }

    /** 实际出库佣金基数：排除赠品行与已退清主品行，仅按剩余可发箱数及比例行金额计佣 */
    private static List<OrderShippedCommissionItem> shippedCommissionItems(List<OrderItem> items) {
        List<OrderShippedCommissionItem> result = new java.util.ArrayList<>();
        for (OrderItem item : items) {
            if (!OrderItemType.NORMAL.name().equals(item.getItemType())) {
                continue;
            }
            int shippedQty = remainingQty(item);
            if (shippedQty <= 0) {
                continue;
            }
            result.add(new OrderShippedCommissionItem(item.getItemType(), item.getSkuId(), item.getSkuName(),
                    shippedQty, OrderItemSupport.scale(item.getUnitPrice()), shippedLineAmount(item, shippedQty)));
        }
        return result;
    }

    private static int remainingQty(OrderItem item) {
        int qty = item.getQty() == null ? 0 : item.getQty();
        int refunded = item.getRefundedQty() == null ? 0 : item.getRefundedQty();
        return Math.max(0, qty - refunded);
    }

    /** 实际出库行金额 = round(line_amount * shippedQty / qty, 2, HALF_UP)；未发生未出库退款时取原行金额 */
    private static BigDecimal shippedLineAmount(OrderItem item, int shippedQty) {
        BigDecimal full = OrderItemSupport.scale(item.getLineAmount() == null
                ? OrderItemSupport.zero() : item.getLineAmount());
        int qty = item.getQty() == null ? 0 : item.getQty();
        if (qty <= 0 || shippedQty == qty) {
            return full;
        }
        return full.multiply(BigDecimal.valueOf(shippedQty))
                .divide(BigDecimal.valueOf(qty), 2, RoundingMode.HALF_UP);
    }

    /** 出库前已完结的未出库主品退货净额（原行金额 - 实际出库行金额之和），供追回分子对齐 */
    private static BigDecimal preShipReturnedMainAmount(List<OrderItem> items) {
        BigDecimal sum = OrderItemSupport.zero();
        for (OrderItem item : items) {
            if (!OrderItemType.NORMAL.name().equals(item.getItemType())) {
                continue;
            }
            int totalQty = item.getQty() == null ? 0 : item.getQty();
            int shippedQty = remainingQty(item);
            if (shippedQty < totalQty) {
                BigDecimal full = OrderItemSupport.scale(item.getLineAmount() == null
                        ? OrderItemSupport.zero() : item.getLineAmount());
                sum = sum.add(full.subtract(shippedLineAmount(item, shippedQty)));
            }
        }
        return OrderItemSupport.scale(sum);
    }

    /** 三联送货单数据：仅 PICKING/SHIPPED 可打印，原子递增 print_count */
    @Transactional
    public DeliverySlipVo deliverySlip(Long orderId) {
        int affected = orderMapper.incrementPrintCount(orderId);
        if (affected != 1) {
            Order order = orderId == null ? null : orderMapper.selectById(orderId);
            if (order == null) {
                throw new BizException(OrderErrorCode.ORDER_NOT_FOUND);
            }
            throw new BizException(OrderErrorCode.STATUS_INVALID, "仅 PICKING/SHIPPED 状态可打印送货单");
        }
        Order order = orderQueryService.requireOrder(orderId);
        String warehouseName = order.getWarehouseId() == null ? null : warehouseFacade.getWarehouse(order.getWarehouseId()).name();
        List<OrderItem> items = orderQueryService.loadItems(orderId);
        // 仅主品行按实际可发箱数（qty - refunded_qty）与比例行金额折算；赠品行保持原发货数量（出库后 RETURN_GIFT 不改已发赠品）
        List<DeliverySlipItemVo> slipItems = new java.util.ArrayList<>();
        BigDecimal goodsAmount = OrderItemSupport.zero();
        BigDecimal giftRefAmount = OrderItemSupport.zero();
        for (OrderItem i : items) {
            if (OrderItemType.NORMAL.name().equals(i.getItemType())) {
                int shippedQty = remainingQty(i);
                BigDecimal lineAmount = shippedLineAmount(i, shippedQty);
                goodsAmount = goodsAmount.add(lineAmount);
                slipItems.add(new DeliverySlipItemVo(i.getItemType(), i.getSkuName(), i.getSpec(), shippedQty,
                        OrderItemSupport.scale(i.getUnitPrice()), lineAmount));
            } else {
                int qty = i.getQty() == null ? 0 : i.getQty();
                BigDecimal refPrice = OrderItemSupport.scale(i.getGiftRefPrice() == null
                        ? OrderItemSupport.zero() : i.getGiftRefPrice());
                giftRefAmount = giftRefAmount.add(refPrice.multiply(BigDecimal.valueOf(qty)));
                slipItems.add(new DeliverySlipItemVo(i.getItemType(), i.getSkuName(), i.getSpec(), qty,
                        OrderItemSupport.scale(i.getUnitPrice()), OrderItemSupport.scale(i.getLineAmount())));
            }
        }
        goodsAmount = OrderItemSupport.scale(goodsAmount);
        giftRefAmount = OrderItemSupport.scale(giftRefAmount);
        BigDecimal freightAmount = OrderItemSupport.scale(order.getFreightAmount());
        BigDecimal totalAmount = OrderItemSupport.scale(goodsAmount.add(freightAmount));
        return new DeliverySlipVo(order.getId(), order.getOrderNo(), order.getPrintCount(), LocalDateTime.now(),
                order.getStoreName(), order.getReceiverName(), order.getReceiverPhone(), order.getReceiverAddress(),
                order.getDeliveryType(), order.getWarehouseId(), warehouseName, slipItems,
                goodsAmount, freightAmount, giftRefAmount, totalAmount,
                order.getSalesmanId(), order.getDriverName(), order.getDriverPlate(), order.getLogisticsNo(),
                order.getRemark(), order.getShippedTime(), order.getCreateTime());
    }

    /** 门店确认收货：SHIPPED → RECEIVED（本店归属校验） */
    @Transactional
    public OrderDetailVo confirmReceive(Long orderId) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        Order order = orderQueryService.requireOrder(orderId);
        if (!order.getStoreId().equals(ctx.currentStoreId())) {
            throw new BizException(OrderErrorCode.ACCESS_DENIED);
        }
        if (!OrderStatus.SHIPPED.name().equals(order.getStatus())) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        LocalDateTime now = LocalDateTime.now();
        int affected = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getId, orderId)
                .eq(Order::getStatus, OrderStatus.SHIPPED.name())
                .eq(Order::getVersion, order.getVersion())
                .set(Order::getStatus, OrderStatus.RECEIVED.name())
                .set(Order::getReceivedTime, now)
                .set(Order::getUpdateBy, ctx.userId())
                .setSql("version = version + 1"));
        if (affected != 1) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        return orderQueryService.detailById(orderId);
    }

    /** 自有货车签收单回传确认送达：仅 OWN_DELIVERY + SHIPPED，必须提供凭证 URL */
    @Transactional
    public OrderDetailVo confirmDelivery(Long orderId, ConfirmDeliveryRequest request, Long operatorId) {
        Order order = orderQueryService.requireOrder(orderId);
        if (!DeliveryType.OWN_DELIVERY.name().equals(order.getDeliveryType())) {
            throw new BizException(OrderErrorCode.ORDER_TYPE_UNSUPPORTED, "仅自有货车配送支持签收回传确认");
        }
        String proofUrl = trimToNull(request == null ? null : request.deliveryProofUrl());
        if (proofUrl == null) {
            throw new BizException(OrderErrorCode.DELIVERY_INFO_INVALID, "签收凭证不能为空");
        }
        if (!OrderStatus.SHIPPED.name().equals(order.getStatus())) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        LocalDateTime now = LocalDateTime.now();
        int affected = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getId, orderId)
                .eq(Order::getStatus, OrderStatus.SHIPPED.name())
                .eq(Order::getVersion, order.getVersion())
                .set(Order::getStatus, OrderStatus.RECEIVED.name())
                .set(Order::getReceivedTime, now)
                .set(Order::getDeliveryProofUrl, proofUrl)
                .set(Order::getUpdateBy, operatorId)
                .setSql("version = version + 1"));
        if (affected != 1) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        return orderQueryService.detailById(orderId);
    }

    /**
     * 老板确认赊销代下单：仅 OWNER；WAIT_OWNER_CONFIRM → PAID_WAIT_PICK（不经 WAIT_PAY）；
     * CreditOrderSpi 二次校验 status==NORMAL 且额度足额并原子冻结；无 SPI 实现抛 COMMON_400_003。
     */
    @Transactional
    public OrderDetailVo confirmCredit(Long orderId, String shareToken, String clientIp) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        if (!StoreMemberRole.OWNER.name().equals(ctx.memberRole())) {
            throw new BizException(AuthErrorCode.OWNER_ONLY);
        }
        Order order = orderQueryService.requireOrder(orderId);
        if (!Objects.equals(order.getStoreId(), ctx.currentStoreId())) {
            throw new BizException(OrderErrorCode.ACCESS_DENIED);
        }
        if (!OrderSource.ASSISTED.name().equals(order.getSource())
                || !SettlementType.CREDIT.name().equals(order.getSettlementType())
                || !OrderStatus.WAIT_OWNER_CONFIRM.name().equals(order.getStatus())) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        if (order.getShareToken() == null || !order.getShareToken().equals(shareToken)) {
            throw new BizException(OrderErrorCode.SHARE_TOKEN_INVALID);
        }
        LocalDateTime now = LocalDateTime.now();
        if (order.getLockExpireTime() != null && !order.getLockExpireTime().isAfter(now)) {
            throw new BizException(OrderErrorCode.ASSISTED_ORDER_EXPIRED);
        }
        CreditOrderSpi creditSpi = creditSpiProvider.getIfAvailable();
        if (creditSpi == null) {
            throw new BizException(CommonErrorCode.UNSUPPORTED_OPERATION);
        }
        CreditFreezeResult freeze = creditSpi.freezeForConfirm(orderId, order.getStoreId(),
                order.getTotalAmount(), ctx.userId());
        if (freeze == null || freeze.frozenAmount() == null) {
            throw new BizException(CommonErrorCode.INTERNAL_ERROR, "授信冻结返回为空");
        }
        BigDecimal frozen = freeze.frozenAmount().setScale(2, RoundingMode.HALF_UP);
        String ip = clientIp == null ? null : (clientIp.length() > 45 ? clientIp.substring(0, 45) : clientIp);
        int affected = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getId, orderId)
                .eq(Order::getStatus, OrderStatus.WAIT_OWNER_CONFIRM.name())
                .eq(Order::getVersion, order.getVersion())
                .set(Order::getStatus, OrderStatus.PAID_WAIT_PICK.name())
                .set(Order::getOwnerConfirmUserId, ctx.userId())
                .set(Order::getOwnerConfirmTime, now)
                .set(Order::getOwnerConfirmIp, ip)
                .set(Order::getCreditAccountId, freeze.creditAccountId())
                .set(Order::getCreditFrozenAmount, frozen)
                .set(Order::getPaidAmount, order.getTotalAmount())
                .set(Order::getPayTime, now)
                .set(Order::getUpdateBy, ctx.userId())
                .setSql("version = version + 1"));
        if (affected != 1) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        storeLastOrderUpdater.updateLastOrderAt(order.getStoreId(), now);
        return orderQueryService.detailById(orderId);
    }

    private int autoReceiveDays() {
        List<String> values = jdbcTemplate.queryForList(
                "SELECT config_value FROM sys_config WHERE config_key = ?",
                String.class, BusinessConstants.ConfigKey.AUTO_RECEIVE_DAYS);
        if (values.isEmpty() || values.get(0) == null) {
            return 15;
        }
        try {
            int days = Integer.parseInt(values.get(0).trim());
            return days > 0 ? days : 15;
        } catch (NumberFormatException e) {
            return 15;
        }
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
