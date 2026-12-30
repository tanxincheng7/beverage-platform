package com.beverage.platform.order.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.enums.OrderItemType;
import com.beverage.platform.common.enums.ProductStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.policy.WholesalePricePolicy;
import com.beverage.platform.common.spi.StoreContextProvider;
import com.beverage.platform.common.spi.StoreProfileInfo;
import com.beverage.platform.common.spi.StoreProfileProvider;
import com.beverage.platform.order.dto.ReorderResultVo;
import com.beverage.platform.order.entity.Order;
import com.beverage.platform.order.entity.OrderItem;
import com.beverage.platform.order.error.OrderErrorCode;
import com.beverage.platform.product.error.ProductErrorCode;
import com.beverage.platform.product.facade.GiftSnapshot;
import com.beverage.platform.product.facade.PriceQuoteSnapshot;
import com.beverage.platform.product.facade.ProductPricingFacade;
import com.beverage.platform.product.facade.ProductSkuQueryFacade;
import com.beverage.platform.product.facade.PromoGiftFacade;
import com.beverage.platform.product.facade.PromoItem;
import com.beverage.platform.product.facade.PurchaseItem;

/**
 * 一键再来一单：校验本店归属后，按当前上架状态/区域规则/最新 4 级价/当前买赠规则重新报价，并回填当前门店购物车（绝不照抄历史旧价）。
 */
@Service
public class OrderReorderService {

    private final OrderQueryService orderQueryService;
    private final StoreContextProvider storeContextProvider;
    private final StoreProfileProvider storeProfileProvider;
    private final ProductSkuQueryFacade productSkuQueryFacade;
    private final ProductPricingFacade pricingFacade;
    private final PromoGiftFacade promoGiftFacade;
    private final CartService cartService;

    public OrderReorderService(OrderQueryService orderQueryService,
                               StoreContextProvider storeContextProvider,
                               StoreProfileProvider storeProfileProvider,
                               ProductSkuQueryFacade productSkuQueryFacade,
                               ProductPricingFacade pricingFacade,
                               PromoGiftFacade promoGiftFacade,
                               CartService cartService) {
        this.orderQueryService = orderQueryService;
        this.storeContextProvider = storeContextProvider;
        this.storeProfileProvider = storeProfileProvider;
        this.productSkuQueryFacade = productSkuQueryFacade;
        this.pricingFacade = pricingFacade;
        this.promoGiftFacade = promoGiftFacade;
        this.cartService = cartService;
    }

    public ReorderResultVo reorder(Long orderId) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        Order order = orderQueryService.requireOrder(orderId);
        if (!order.getStoreId().equals(ctx.currentStoreId())) {
            throw new BizException(OrderErrorCode.ACCESS_DENIED);
        }
        StoreProfileInfo profile = storeProfileProvider.getStoreProfile(ctx.currentStoreId());
        if (profile == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "门店不存在");
        }
        if (!WholesalePricePolicy.canViewWholesalePrice(ctx.storeAuthStatus())
                || !WholesalePricePolicy.canViewWholesalePrice(profile.authStatus())) {
            // 防扒价兜底：未认证门店禁止通过再来一单获取实时批发价
            throw new BizException(ProductErrorCode.WHOLESALE_PRICE_HIDDEN);
        }
        List<OrderItem> items = orderQueryService.loadItems(orderId);
        Map<Long, Integer> valid = new LinkedHashMap<>();
        List<Long> skipped = new ArrayList<>();
        for (OrderItem item : items) {
            if (!OrderItemType.NORMAL.name().equals(item.getItemType())) {
                continue;
            }
            ProductSkuQueryFacade.ProductSkuBasic basic = productSkuQueryFacade.getSkuBasic(item.getSkuId());
            boolean available = basic != null && !basic.giftOnly()
                    && ProductStatus.ON_SHELF.name().equals(basic.skuStatus())
                    && ProductStatus.ON_SHELF.name().equals(basic.spuStatus())
                    && productSkuQueryFacade.isAreaAllowed(item.getSkuId(), profile.provinceCode(), profile.cityCode());
            if (!available) {
                skipped.add(item.getSkuId());
                continue;
            }
            valid.merge(item.getSkuId(), item.getQty(), Integer::sum);
        }
        if (valid.isEmpty()) {
            return new ReorderResultVo(List.of(), OrderItemSupport.zero(), List.of(), skipped, List.of());
        }
        List<PurchaseItem> purchaseItems = valid.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> new PurchaseItem(e.getKey(), e.getValue()))
                .toList();
        pricingFacade.validatePurchaseRules(ctx.currentStoreId(), purchaseItems);
        List<PriceQuoteSnapshot> priced = pricingFacade.calculatePrices(ctx.currentStoreId(), purchaseItems);
        List<PromoItem> promoItems = priced.stream()
                .map(p -> new PromoItem(p.skuId(), p.skuName(), p.qty(), p.lineAmount()))
                .toList();
        List<GiftSnapshot> gifts = promoGiftFacade.calculateGifts(ctx.currentStoreId(), promoItems);
        BigDecimal goodsAmount = priced.stream()
                .map(PriceQuoteSnapshot::lineAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        List<Long> cartSkuIds = new ArrayList<>();
        for (PriceQuoteSnapshot line : priced) {
            cartService.addItem(line.skuId(), line.qty());
            cartSkuIds.add(line.skuId());
        }
        return new ReorderResultVo(priced, goodsAmount, gifts, skipped, cartSkuIds);
    }
}
