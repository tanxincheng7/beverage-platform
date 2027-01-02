package com.beverage.platform.order.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.constant.BusinessConstants;
import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.enums.DeliveryType;
import com.beverage.platform.common.enums.OfflineVerifyStatus;
import com.beverage.platform.common.enums.OrderItemType;
import com.beverage.platform.common.enums.OrderSource;
import com.beverage.platform.common.enums.OrderStatus;
import com.beverage.platform.common.enums.PaymentChannel;
import com.beverage.platform.common.enums.RoleCode;
import com.beverage.platform.common.enums.SettlementType;
import com.beverage.platform.common.enums.StoreAuthStatus;
import com.beverage.platform.common.enums.StoreMemberRole;
import com.beverage.platform.common.exception.AuthErrorCode;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.CreditFreezeResult;
import com.beverage.platform.common.spi.CreditOrderSpi;
import com.beverage.platform.common.spi.StoreContextProvider;
import com.beverage.platform.common.spi.StoreLastOrderUpdater;
import com.beverage.platform.common.spi.StoreOwnershipProvider;
import com.beverage.platform.common.spi.StoreProfileInfo;
import com.beverage.platform.common.spi.StoreProfileProvider;
import com.beverage.platform.customer.facade.StoreSnapshotFacade;
import com.beverage.platform.customer.facade.StoreSnapshotInfo;
import com.beverage.platform.order.dto.AssistedOrderCreateRequest;
import com.beverage.platform.order.dto.AssistedOrderVo;
import com.beverage.platform.order.dto.FreightPreviewRequest;
import com.beverage.platform.order.dto.FreightPreviewVo;
import com.beverage.platform.order.dto.OrderCreateRequest;
import com.beverage.platform.order.dto.OrderDetailVo;
import com.beverage.platform.order.entity.Order;
import com.beverage.platform.order.entity.OrderItem;
import com.beverage.platform.order.error.OrderErrorCode;
import com.beverage.platform.order.mapper.OrderItemMapper;
import com.beverage.platform.order.mapper.OrderMapper;
import com.beverage.platform.product.error.ProductErrorCode;
import com.beverage.platform.product.facade.GiftSnapshot;
import com.beverage.platform.product.facade.PriceQuoteSnapshot;
import com.beverage.platform.product.facade.ProductPricingFacade;
import com.beverage.platform.product.facade.ProductSkuQueryFacade;
import com.beverage.platform.product.facade.PromoGiftFacade;
import com.beverage.platform.product.facade.PromoItem;
import com.beverage.platform.product.facade.PurchaseItem;
import com.beverage.platform.warehouse.facade.FreightFacade;
import com.beverage.platform.warehouse.facade.StockItem;
import com.beverage.platform.warehouse.facade.WarehouseFacade;
import com.beverage.platform.warehouse.facade.WarehouseInfo;
import com.beverage.platform.warehouse.facade.WarehouseStockFacade;

import cn.dev33.satoken.stp.StpUtil;

/**
 * 自助下单与模式 A 业务员代下单：全部价格/赠品/运费/选仓由后端重算，锁库为原子条件更新，任一不足整体回滚。
 */
@Service
public class OrderCreateService {

    private final StoreContextProvider storeContextProvider;
    private final StoreProfileProvider storeProfileProvider;
    private final StoreSnapshotFacade storeSnapshotFacade;
    private final StoreOwnershipProvider storeOwnershipProvider;
    private final ProductPricingFacade pricingFacade;
    private final PromoGiftFacade promoGiftFacade;
    private final ProductSkuQueryFacade productSkuQueryFacade;
    private final WarehouseFacade warehouseFacade;
    private final FreightFacade freightFacade;
    private final WarehouseStockFacade warehouseStockFacade;
    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final OrderQueryService orderQueryService;
    private final JdbcTemplate jdbcTemplate;
    private final StoreLastOrderUpdater storeLastOrderUpdater;
    private final ObjectProvider<CreditOrderSpi> creditSpiProvider;

    public OrderCreateService(StoreContextProvider storeContextProvider,
                              StoreProfileProvider storeProfileProvider,
                              StoreSnapshotFacade storeSnapshotFacade,
                              StoreOwnershipProvider storeOwnershipProvider,
                              ProductPricingFacade pricingFacade,
                              PromoGiftFacade promoGiftFacade,
                              ProductSkuQueryFacade productSkuQueryFacade,
                              WarehouseFacade warehouseFacade,
                              FreightFacade freightFacade,
                              WarehouseStockFacade warehouseStockFacade,
                              OrderMapper orderMapper,
                              OrderItemMapper orderItemMapper,
                              OrderQueryService orderQueryService,
                              JdbcTemplate jdbcTemplate,
                              StoreLastOrderUpdater storeLastOrderUpdater,
                              ObjectProvider<CreditOrderSpi> creditSpiProvider) {
        this.storeContextProvider = storeContextProvider;
        this.storeProfileProvider = storeProfileProvider;
        this.storeSnapshotFacade = storeSnapshotFacade;
        this.storeOwnershipProvider = storeOwnershipProvider;
        this.pricingFacade = pricingFacade;
        this.promoGiftFacade = promoGiftFacade;
        this.productSkuQueryFacade = productSkuQueryFacade;
        this.warehouseFacade = warehouseFacade;
        this.freightFacade = freightFacade;
        this.warehouseStockFacade = warehouseStockFacade;
        this.orderMapper = orderMapper;
        this.orderItemMapper = orderItemMapper;
        this.orderQueryService = orderQueryService;
        this.jdbcTemplate = jdbcTemplate;
        this.storeLastOrderUpdater = storeLastOrderUpdater;
        this.creditSpiProvider = creditSpiProvider;
    }

    private record CreateParams(
            String source, Long storeId, Long userId, Long salesmanId, String settlementType, String payChannel,
            DeliveryType deliveryType, List<PurchaseItem> items, Long freightTemplateId,
            BigDecimal expectedPayableAmount, String receiverName, String receiverPhone, String receiverAddress,
            String remark, String initialStatus, String shareToken) {
    }

    @Transactional
    public OrderDetailVo createSelfOrder(OrderCreateRequest req) {
        return doCreateSelfOrder(req, null);
    }

    @Transactional
    public OrderDetailVo createSelfOrder(OrderCreateRequest req, String clientIp) {
        return doCreateSelfOrder(req, clientIp);
    }

    private OrderDetailVo doCreateSelfOrder(OrderCreateRequest req, String clientIp) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        if (!StoreAuthStatus.APPROVED.name().equals(ctx.storeAuthStatus())) {
            throw new BizException(ProductErrorCode.WHOLESALE_PRICE_HIDDEN);
        }
        SettlementType settlement = parseSettlementType(req.settlementType());
        DeliveryType deliveryType = parseDeliveryType(req.deliveryType());
        if (settlement == SettlementType.CREDIT) {
            return createSelfCreditOrder(req, ctx, deliveryType, clientIp);
        }
        if (req.payChannel() == null || req.payChannel().isBlank()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "payChannel 不能为空");
        }
        PaymentChannel payChannel = parsePayChannel(req.payChannel());
        CreateParams params = new CreateParams(OrderSource.SELF.name(), ctx.currentStoreId(), ctx.userId(), null,
                SettlementType.CASH.name(), payChannel.name(), deliveryType, req.items(), req.freightTemplateId(),
                req.expectedPayableAmount(), req.receiverName(), req.receiverPhone(), req.receiverAddress(),
                req.remark(), OrderStatus.WAIT_PAY.name(), null);
        return createOrder(params);
    }

    /**
     * 门店 OWNER 自助赊销下单：仅 OWNER 可用；复用 CreditOrderSpi.freezeForConfirm 二次校验授信状态并原子冻结；
     * 订单直接以 PAID_WAIT_PICK 落库（不经 WAIT_PAY），随后回写授信账户/冻结金额/已付金额/支付时间与确认人/IP。
     * 任一步失败（授信冻结失败、额度不足、逾期锁定等）抛异常触发整事务回滚，刚锁定的库存与订单全部撤销。
     */
    private OrderDetailVo createSelfCreditOrder(OrderCreateRequest req, StoreContext ctx, DeliveryType deliveryType,
                                               String clientIp) {
        if (!StoreMemberRole.OWNER.name().equals(ctx.memberRole())) {
            throw new BizException(AuthErrorCode.OWNER_ONLY);
        }
        CreditOrderSpi creditSpi = creditSpiProvider.getIfAvailable();
        if (creditSpi == null) {
            throw new BizException(CommonErrorCode.UNSUPPORTED_OPERATION);
        }
        CreateParams params = new CreateParams(OrderSource.SELF.name(), ctx.currentStoreId(), ctx.userId(), null,
                SettlementType.CREDIT.name(), SettlementType.CREDIT.name(), deliveryType, req.items(),
                req.freightTemplateId(), req.expectedPayableAmount(), req.receiverName(), req.receiverPhone(),
                req.receiverAddress(), req.remark(), OrderStatus.PAID_WAIT_PICK.name(), null);
        OrderDetailVo created = createOrder(params);
        CreditFreezeResult freeze = creditSpi.freezeForConfirm(created.id(), ctx.currentStoreId(),
                created.totalAmount(), ctx.userId());
        if (freeze == null || freeze.frozenAmount() == null || freeze.creditAccountId() == null) {
            throw new BizException(CommonErrorCode.INTERNAL_ERROR, "授信冻结返回为空");
        }
        BigDecimal frozen = freeze.frozenAmount().setScale(2, RoundingMode.HALF_UP);
        LocalDateTime now = LocalDateTime.now();
        String ip = clientIp == null ? null : (clientIp.length() > 45 ? clientIp.substring(0, 45) : clientIp);
        int affected = orderMapper.update(null, new LambdaUpdateWrapper<Order>()
                .eq(Order::getId, created.id())
                .eq(Order::getStatus, OrderStatus.PAID_WAIT_PICK.name())
                .isNull(Order::getCreditAccountId)
                .set(Order::getCreditAccountId, freeze.creditAccountId())
                .set(Order::getCreditFrozenAmount, frozen)
                .set(Order::getPaidAmount, created.totalAmount())
                .set(Order::getPayTime, now)
                .set(Order::getOwnerConfirmUserId, ctx.userId())
                .set(Order::getOwnerConfirmTime, now)
                .set(Order::getOwnerConfirmIp, ip)
                .set(Order::getUpdateBy, ctx.userId())
                .setSql("version = version + 1"));
        if (affected != 1) {
            throw new BizException(OrderErrorCode.STATUS_INVALID);
        }
        storeLastOrderUpdater.updateLastOrderAt(ctx.currentStoreId(), now);
        return orderQueryService.detailById(created.id());
    }

    /** 门店端运费试算预览：后端重算商品金额 + FreightFacade 按门店省市/配送方式计算；STORE_PICKUP 固定 0.00 */
    public FreightPreviewVo previewFreight(FreightPreviewRequest req) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        if (!StoreAuthStatus.APPROVED.name().equals(ctx.storeAuthStatus())) {
            throw new BizException(ProductErrorCode.WHOLESALE_PRICE_HIDDEN);
        }
        if (req == null || req.items() == null || req.items().isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "items 不能为空");
        }
        DeliveryType deliveryType = parseDeliveryType(req.deliveryType());
        StoreProfileInfo profile = storeProfileProvider.getStoreProfile(ctx.currentStoreId());
        if (profile == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "门店不存在");
        }
        List<PurchaseItem> merged = OrderItemSupport.mergePurchaseItems(req.items());
        pricingFacade.validatePurchaseRules(ctx.currentStoreId(), merged);
        List<PriceQuoteSnapshot> priced = pricingFacade.calculatePrices(ctx.currentStoreId(), merged);
        BigDecimal goodsAmount = priced.stream()
                .map(PriceQuoteSnapshot::lineAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal freightAmount;
        if (deliveryType == DeliveryType.STORE_PICKUP) {
            // FreightFacade 对 STORE_PICKUP 固定返回 0.00（不依赖模板是否存在）
            freightAmount = OrderItemSupport.scale(freightFacade.calculateFreight(req.freightTemplateId(),
                    profile.provinceCode(), profile.cityCode(), goodsAmount, deliveryType));
        } else if (req.freightTemplateId() == null) {
            freightAmount = OrderItemSupport.zero();
        } else {
            freightAmount = OrderItemSupport.scale(freightFacade.calculateFreight(req.freightTemplateId(),
                    profile.provinceCode(), profile.cityCode(), goodsAmount, deliveryType));
        }
        BigDecimal totalAmount = goodsAmount.add(freightAmount).setScale(2, RoundingMode.HALF_UP);
        return new FreightPreviewVo(goodsAmount, freightAmount, totalAmount, deliveryType.name());
    }

    private SettlementType parseSettlementType(String value) {
        if (value == null || value.isBlank()) {
            return SettlementType.CASH;
        }
        try {
            return SettlementType.valueOf(value.trim());
        } catch (RuntimeException e) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "settlementType 仅支持 CASH / CREDIT");
        }
    }

    @Transactional
    public AssistedOrderVo createAssistedOrder(AssistedOrderCreateRequest req) {
        long operatorId = StpUtil.getLoginIdAsLong();
        if (!StpUtil.hasRole(RoleCode.SALESMAN.name())) {
            throw new BizException(OrderErrorCode.SFA_NOT_STORE_SALESMAN);
        }
        Long ownerSalesmanId = storeOwnershipProvider.getSalesmanId(req.storeId());
        if (ownerSalesmanId == null || ownerSalesmanId != operatorId) {
            throw new BizException(OrderErrorCode.SFA_NOT_STORE_SALESMAN);
        }
        StoreProfileInfo profile = storeProfileProvider.getStoreProfile(req.storeId());
        if (profile == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "门店不存在");
        }
        if (!StoreAuthStatus.APPROVED.name().equals(profile.authStatus())) {
            throw new BizException(ProductErrorCode.WHOLESALE_PRICE_HIDDEN);
        }
        SettlementType settlement;
        try {
            settlement = SettlementType.valueOf(req.settlementType().trim());
        } catch (RuntimeException e) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "settlementType 仅支持 CASH / CREDIT");
        }
        DeliveryType deliveryType = parseDeliveryType(req.deliveryType());
        String payChannel;
        String initialStatus;
        String shareToken = null;
        if (settlement == SettlementType.CREDIT) {
            payChannel = SettlementType.CREDIT.name();
            initialStatus = OrderStatus.WAIT_OWNER_CONFIRM.name();
            shareToken = UUID.randomUUID().toString().replace("-", "");
        } else {
            if (req.payChannel() == null || req.payChannel().isBlank()) {
                throw new BizException(CommonErrorCode.BAD_REQUEST, "现结代下单必须指定 payChannel");
            }
            payChannel = parsePayChannel(req.payChannel()).name();
            initialStatus = OrderStatus.WAIT_PAY.name();
        }
        CreateParams params = new CreateParams(OrderSource.ASSISTED.name(), req.storeId(), operatorId, operatorId,
                settlement.name(), payChannel, deliveryType, req.items(), req.freightTemplateId(),
                req.expectedPayableAmount(), req.receiverName(), req.receiverPhone(), req.receiverAddress(),
                req.remark(), initialStatus, shareToken);
        OrderDetailVo detail = createOrder(params);
        String miniProgramPath = "pages/order/confirm/index?orderNo=" + detail.orderNo()
                + (shareToken == null ? "" : "&shareToken=" + shareToken);
        return new AssistedOrderVo(detail.id(), detail.orderNo(), detail.status(), detail.settlementType(),
                detail.totalAmount(), detail.lockExpireTime(), shareToken, miniProgramPath);
    }

    private OrderDetailVo createOrder(CreateParams p) {
        if (p.items() == null || p.items().isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "items 不能为空");
        }
        StoreSnapshotInfo snapshot = storeSnapshotFacade.getStoreSnapshot(p.storeId());
        if (snapshot == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "门店不存在");
        }
        if (!StoreAuthStatus.APPROVED.name().equals(snapshot.authStatus())) {
            throw new BizException(ProductErrorCode.WHOLESALE_PRICE_HIDDEN);
        }
        List<PurchaseItem> merged = OrderItemSupport.mergePurchaseItems(p.items());
        pricingFacade.validatePurchaseRules(p.storeId(), merged);
        List<PriceQuoteSnapshot> priced = pricingFacade.calculatePrices(p.storeId(), merged);
        List<PromoItem> promoItems = priced.stream()
                .map(x -> new PromoItem(x.skuId(), x.skuName(), x.qty(), x.lineAmount()))
                .toList();
        List<GiftSnapshot> gifts = promoGiftFacade.calculateGifts(p.storeId(), promoItems);
        BigDecimal goodsAmount = priced.stream()
                .map(PriceQuoteSnapshot::lineAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal giftRefAmount = gifts.stream()
                .map(g -> g.giftRefPrice().multiply(BigDecimal.valueOf(g.giftQty())))
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        WarehouseInfo warehouse = warehouseFacade.matchWarehouse(snapshot.provinceCode(), snapshot.cityCode());
        BigDecimal freightAmount;
        if (p.freightTemplateId() == null) {
            freightAmount = OrderItemSupport.zero();
        } else {
            freightAmount = OrderItemSupport.scale(freightFacade.calculateFreight(p.freightTemplateId(),
                    snapshot.provinceCode(), snapshot.cityCode(), goodsAmount, p.deliveryType()));
        }
        // total = goods - discount(0) + freight
        BigDecimal totalAmount = goodsAmount.add(freightAmount).setScale(2, RoundingMode.HALF_UP);
        if (p.expectedPayableAmount() != null
                && p.expectedPayableAmount().setScale(2, RoundingMode.HALF_UP).compareTo(totalAmount) != 0) {
            throw new BizException(OrderErrorCode.PRICE_CHANGED);
        }
        long orderId = IdWorker.getId();
        String orderNo = "ORD" + orderId;
        Map<Long, Integer> lockMap = new LinkedHashMap<>();
        for (PriceQuoteSnapshot line : priced) {
            lockMap.merge(line.skuId(), line.qty(), Integer::sum);
        }
        for (GiftSnapshot gift : gifts) {
            lockMap.merge(gift.giftSkuId(), gift.giftQty(), Integer::sum);
        }
        if (!lockMap.isEmpty()) {
            List<StockItem> stockItems = lockMap.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .map(e -> new StockItem(e.getKey(), e.getValue()))
                    .toList();
            warehouseStockFacade.lockStocks(warehouse.warehouseId(), stockItems, orderNo, p.userId());
        }
        LocalDateTime now = LocalDateTime.now();
        Order order = new Order();
        order.setId(orderId);
        order.setOrderNo(orderNo);
        order.setSource(p.source());
        order.setStoreId(p.storeId());
        order.setStoreName(snapshot.storeName());
        order.setUserId(p.userId());
        order.setSalesmanId(p.salesmanId() != null ? p.salesmanId() : snapshot.salesmanId());
        order.setStatus(p.initialStatus());
        order.setSettlementType(p.settlementType());
        order.setPayChannel(p.payChannel());
        order.setOfflineVerifyStatus(OfflineVerifyStatus.NOT_REQUIRED.name());
        order.setDeliveryType(p.deliveryType().name());
        order.setWarehouseId(warehouse.warehouseId());
        order.setReceiverName(firstNonBlank(p.receiverName(), snapshot.contactName()));
        order.setReceiverPhone(firstNonBlank(p.receiverPhone(), snapshot.contactPhone()));
        order.setReceiverProvinceCode(snapshot.provinceCode());
        order.setReceiverProvinceName(snapshot.provinceName());
        order.setReceiverCityCode(snapshot.cityCode());
        order.setReceiverCityName(snapshot.cityName());
        order.setReceiverDistrictCode(snapshot.districtCode());
        order.setReceiverDistrictName(snapshot.districtName());
        order.setReceiverAddress(firstNonBlank(p.receiverAddress(), snapshot.address()));
        order.setReceiverLng(snapshot.lng());
        order.setReceiverLat(snapshot.lat());
        order.setFreightTemplateId(p.freightTemplateId());
        order.setFreightAmount(freightAmount);
        order.setGoodsAmount(goodsAmount);
        order.setGiftRefAmount(giftRefAmount);
        order.setTotalAmount(totalAmount);
        order.setPaidAmount(OrderItemSupport.zero());
        order.setRefundedAmount(OrderItemSupport.zero());
        order.setCreditFrozenAmount(OrderItemSupport.zero());
        order.setLockExpireTime(now.plusHours(assistedOrderLockHours()));
        order.setRemark(p.remark());
        order.setShareToken(p.shareToken());
        order.setReassignSeq(0);
        order.setPrintCount(0);
        order.setVersion(0);
        order.setCreateBy(p.userId());
        order.setUpdateBy(p.userId());
        orderMapper.insert(order);

        for (PriceQuoteSnapshot line : priced) {
            ProductSkuQueryFacade.ProductSkuBasic basic = productSkuQueryFacade.getSkuBasic(line.skuId());
            OrderItem item = new OrderItem();
            item.setId(IdWorker.getId());
            item.setOrderId(orderId);
            item.setItemType(OrderItemType.NORMAL.name());
            item.setSkuId(line.skuId());
            item.setSpuId(basic == null ? null : basic.spuId());
            item.setSkuName(line.skuName());
            item.setSpec(basic == null ? null : basic.spec());
            item.setImageUrl(basic == null ? null : basic.imageUrl());
            item.setBoxQty(basic == null || basic.boxQty() == null ? 1 : basic.boxQty());
            item.setQty(line.qty());
            item.setUnitPrice(line.unitPrice());
            item.setPriceType(line.priceType());
            item.setLineAmount(line.lineAmount());
            item.setRefundedQty(0);
            orderItemMapper.insert(item);
        }
        for (GiftSnapshot gift : gifts) {
            ProductSkuQueryFacade.ProductSkuBasic basic = productSkuQueryFacade.getSkuBasic(gift.giftSkuId());
            OrderItem item = new OrderItem();
            item.setId(IdWorker.getId());
            item.setOrderId(orderId);
            item.setItemType(OrderItemType.GIFT.name());
            item.setSkuId(gift.giftSkuId());
            item.setSpuId(basic == null ? null : basic.spuId());
            item.setSkuName(gift.giftSkuName());
            item.setSpec(basic == null ? null : basic.spec());
            item.setImageUrl(basic == null ? null : basic.imageUrl());
            item.setBoxQty(basic == null || basic.boxQty() == null ? 1 : basic.boxQty());
            item.setQty(gift.giftQty());
            item.setUnitPrice(OrderItemSupport.zero());
            item.setPriceType(null);
            item.setLineAmount(OrderItemSupport.zero());
            item.setGiftRefPrice(gift.giftRefPrice());
            item.setGiftRuleId(gift.promoRuleId());
            item.setGiftParentLineId(null);
            item.setRefundedQty(0);
            orderItemMapper.insert(item);
        }
        return orderQueryService.detailById(orderId);
    }

    private int assistedOrderLockHours() {
        List<String> values = jdbcTemplate.queryForList(
                "SELECT config_value FROM sys_config WHERE config_key = ?",
                String.class, BusinessConstants.ConfigKey.ASSISTED_ORDER_LOCK_HOURS);
        if (values.isEmpty() || values.get(0) == null) {
            return 24;
        }
        try {
            int hours = Integer.parseInt(values.get(0).trim());
            return hours > 0 ? hours : 24;
        } catch (NumberFormatException e) {
            return 24;
        }
    }

    private DeliveryType parseDeliveryType(String value) {
        try {
            return DeliveryType.valueOf(value.trim());
        } catch (RuntimeException e) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "deliveryType 不合法");
        }
    }

    private PaymentChannel parsePayChannel(String value) {
        try {
            return PaymentChannel.valueOf(value.trim());
        } catch (RuntimeException e) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "payChannel 不合法（仅支持 WECHAT_JSAPI/WECHAT_APP/ALIPAY_APP/OFFLINE_TRANSFER）");
        }
    }

    private String firstNonBlank(String preferred, String fallback) {
        if (preferred != null && !preferred.isBlank()) {
            return preferred.trim();
        }
        return fallback;
    }
}
