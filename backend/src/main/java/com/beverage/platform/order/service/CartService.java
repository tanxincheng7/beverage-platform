package com.beverage.platform.order.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.beverage.platform.common.context.StoreContext;
import com.beverage.platform.common.enums.ProductStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.policy.WholesalePricePolicy;
import com.beverage.platform.common.spi.StoreContextProvider;
import com.beverage.platform.common.spi.StoreProfileInfo;
import com.beverage.platform.common.spi.StoreProfileProvider;
import com.beverage.platform.order.dto.CartItemVo;
import com.beverage.platform.order.dto.CartVo;
import com.beverage.platform.order.error.OrderErrorCode;
import com.beverage.platform.product.error.ProductErrorCode;
import com.beverage.platform.product.facade.PriceQuoteSnapshot;
import com.beverage.platform.product.facade.ProductPricingFacade;
import com.beverage.platform.product.facade.ProductSkuQueryFacade;

/**
 * 购物车：Redis Hash cart:{storeId}（field=skuId, value=qty），TTL 30 天；
 * 归属一律取服务端 StoreContext.currentStoreId；列表实时重算价格、区域过滤、防扒价脱敏。
 */
@Service
public class CartService {

    private static final Duration CART_TTL = Duration.ofDays(30);
    /** 单 SKU 购物车数量上限（防极端并发累加/误操作无限加购） */
    public static final int MAX_QTY_PER_SKU = 9999;

    /**
     * 购物车原子加购脚本：读当前值 → 超上限直接拒绝（不写 key、不建键）→ 否则累加并刷新 TTL。
     * 返回新数量；-2 表示将超过单 SKU 上限。
     */
    private static final DefaultRedisScript<Long> CART_ADD_SCRIPT = new DefaultRedisScript<>(
            "local raw = redis.call('HGET', KEYS[1], ARGV[1]) "
                    + "local current = tonumber(raw or '0') or 0 "
                    + "if current < 0 then current = 0 end "
                    + "local qty = tonumber(ARGV[2]) "
                    + "local max = tonumber(ARGV[3]) "
                    + "if qty <= 0 then return -1 end "
                    + "if current + qty > max then return -2 end "
                    + "local newVal = current + qty "
                    + "redis.call('HSET', KEYS[1], ARGV[1], tostring(newVal)) "
                    + "redis.call('EXPIRE', KEYS[1], tonumber(ARGV[4])) "
                    + "return newVal",
            Long.class);

    private final StringRedisTemplate stringRedisTemplate;
    private final StoreContextProvider storeContextProvider;
    private final StoreProfileProvider storeProfileProvider;
    private final ProductSkuQueryFacade productSkuQueryFacade;
    private final ProductPricingFacade pricingFacade;

    public CartService(StringRedisTemplate stringRedisTemplate,
                       StoreContextProvider storeContextProvider,
                       StoreProfileProvider storeProfileProvider,
                       ProductSkuQueryFacade productSkuQueryFacade,
                       ProductPricingFacade pricingFacade) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.storeContextProvider = storeContextProvider;
        this.storeProfileProvider = storeProfileProvider;
        this.productSkuQueryFacade = productSkuQueryFacade;
        this.pricingFacade = pricingFacade;
    }

    public CartVo getCart() {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        StoreProfileInfo profile = requireProfile(ctx.currentStoreId());
        boolean approved = WholesalePricePolicy.canViewWholesalePrice(ctx.storeAuthStatus());
        HashOperations<String, Object, Object> hash = stringRedisTemplate.opsForHash();
        Map<Object, Object> entries = hash.entries(cartKey(ctx.currentStoreId()));
        List<CartItemVo> items = new ArrayList<>();
        List<Long> sortedKeys = entries.keySet().stream()
                .map(k -> parseLong(k.toString()))
                .filter(v -> v != null)
                .sorted()
                .toList();
        for (Long skuId : sortedKeys) {
            int qty = parseQty(String.valueOf(entries.get(String.valueOf(skuId))));
            if (qty <= 0) {
                continue;
            }
            ProductSkuQueryFacade.ProductSkuBasic basic = productSkuQueryFacade.getSkuBasic(skuId);
            if (basic == null || basic.giftOnly()
                    || !ProductStatus.ON_SHELF.name().equals(basic.skuStatus())
                    || !ProductStatus.ON_SHELF.name().equals(basic.spuStatus())) {
                continue;
            }
            if (!productSkuQueryFacade.isAreaAllowed(skuId, profile.provinceCode(), profile.cityCode())) {
                continue;
            }
            if (approved) {
                PriceQuoteSnapshot snap = pricingFacade.calculatePrice(ctx.currentStoreId(), skuId, qty);
                items.add(new CartItemVo(skuId, basic.skuName(), basic.boxQty(), qty,
                        snap.unitPrice(), snap.priceType(), snap.lineAmount()));
            } else {
                items.add(new CartItemVo(skuId, basic.skuName(), basic.boxQty(), qty, null, null, null));
            }
        }
        java.math.BigDecimal goodsAmount = approved
                ? items.stream()
                    .map(i -> i.lineAmount() == null ? OrderItemSupport.zero() : i.lineAmount())
                    .reduce(OrderItemSupport.zero(), java.math.BigDecimal::add)
                : null;
        return new CartVo(items, goodsAmount == null ? null : OrderItemSupport.scale(goodsAmount), approved);
    }

    public CartVo addItem(Long skuId, int qty) {
        if (qty <= 0) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "qty 必须大于 0");
        }
        StoreContext ctx = storeContextProvider.currentStoreContext();
        StoreProfileInfo profile = requireProfile(ctx.currentStoreId());
        validateCartSku(skuId, profile);
        if (qty > MAX_QTY_PER_SKU) {
            throw new BizException(CommonErrorCode.BAD_REQUEST,
                    "单 SKU 加购数量不能超过 " + MAX_QTY_PER_SKU);
        }
        String key = cartKey(ctx.currentStoreId());
        // Redis Lua 原子脚本：校验上限 + 累加 + 刷新 TTL 单次原子执行，并发不丢箱数、超限不建键不留脏 field
        Long total = stringRedisTemplate.execute(CART_ADD_SCRIPT, List.of(key), String.valueOf(skuId),
                String.valueOf(qty), String.valueOf(MAX_QTY_PER_SKU), String.valueOf(CART_TTL.toSeconds()));
        if (total == null) {
            throw new BizException(CommonErrorCode.INTERNAL_ERROR, "购物车数量累加失败");
        }
        if (total == -2L || total > MAX_QTY_PER_SKU) {
            throw new BizException(CommonErrorCode.BAD_REQUEST,
                    "单 SKU 加购数量不能超过 " + MAX_QTY_PER_SKU);
        }
        if (total < 1L) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "qty 必须大于 0");
        }
        return getCart();
    }

    public CartVo updateItem(Long skuId, int qty) {
        if (qty <= 0 || qty > MAX_QTY_PER_SKU) {
            throw new BizException(CommonErrorCode.BAD_REQUEST,
                    "qty 必须在 1 到 " + MAX_QTY_PER_SKU + " 之间");
        }
        StoreContext ctx = storeContextProvider.currentStoreContext();
        StoreProfileInfo profile = requireProfile(ctx.currentStoreId());
        String key = cartKey(ctx.currentStoreId());
        HashOperations<String, Object, Object> hash = stringRedisTemplate.opsForHash();
        if (!Boolean.TRUE.equals(hash.hasKey(key, String.valueOf(skuId)))) {
            throw new BizException(OrderErrorCode.CART_ITEM_NOT_FOUND);
        }
        // 与加购一致的校验：上架 + 非赠品专用 + 区域可售，防止写入会被 getCart 静默丢弃的脏项
        validateCartSku(skuId, profile);
        hash.put(key, String.valueOf(skuId), String.valueOf(qty));
        stringRedisTemplate.expire(key, CART_TTL);
        return getCart();
    }

    public CartVo removeItem(Long skuId) {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        requireProfile(ctx.currentStoreId());
        String key = cartKey(ctx.currentStoreId());
        stringRedisTemplate.opsForHash().delete(key, String.valueOf(skuId));
        stringRedisTemplate.expire(key, CART_TTL);
        return getCart();
    }

    public void clearCart() {
        StoreContext ctx = storeContextProvider.currentStoreContext();
        stringRedisTemplate.delete(cartKey(ctx.currentStoreId()));
    }

    private void validateCartSku(Long skuId, StoreProfileInfo profile) {
        ProductSkuQueryFacade.ProductSkuBasic basic = productSkuQueryFacade.getSkuBasic(skuId);
        if (basic == null) {
            throw new BizException(ProductErrorCode.SKU_NOT_FOUND);
        }
        if (!ProductStatus.ON_SHELF.name().equals(basic.skuStatus())
                || !ProductStatus.ON_SHELF.name().equals(basic.spuStatus())) {
            throw new BizException(ProductErrorCode.SKU_OFF_SHELF);
        }
        if (basic.giftOnly()) {
            throw new BizException(ProductErrorCode.GIFT_NOT_SELLABLE);
        }
        if (!productSkuQueryFacade.isAreaAllowed(skuId, profile.provinceCode(), profile.cityCode())) {
            throw new BizException(ProductErrorCode.AREA_NOT_ALLOWED);
        }
    }

    private String cartKey(Long storeId) {
        return "cart:" + storeId;
    }

    private StoreProfileInfo requireProfile(Long storeId) {
        StoreProfileInfo profile = storeProfileProvider.getStoreProfile(storeId);
        if (profile == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "门店不存在");
        }
        return profile;
    }

    private Long parseLong(String value) {
        try {
            return Long.valueOf(value.trim());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private int parseQty(String value) {
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
