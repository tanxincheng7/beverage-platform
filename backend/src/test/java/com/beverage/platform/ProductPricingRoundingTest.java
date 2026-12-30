package com.beverage.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.beverage.platform.common.enums.PriceType;
import com.beverage.platform.common.enums.ProductStatus;
import com.beverage.platform.common.spi.StoreProfileInfo;
import com.beverage.platform.common.spi.StoreProfileProvider;
import com.beverage.platform.product.entity.ProductSku;
import com.beverage.platform.product.entity.ProductSpu;
import com.beverage.platform.product.facade.PriceQuoteSnapshot;
import com.beverage.platform.product.mapper.ProductSkuMapper;
import com.beverage.platform.product.mapper.ProductSpuMapper;
import com.beverage.platform.product.mapper.PromoGiftRuleMapper;
import com.beverage.platform.product.mapper.SkuLadderPriceMapper;
import com.beverage.platform.product.mapper.SkuStorePriceMapper;
import com.beverage.platform.product.mapper.SkuTierRegionPriceMapper;
import com.beverage.platform.product.service.ProductPricingFacadeImpl;
import com.beverage.platform.product.service.SkuAreaRuleEvaluator;

/**
 * 计价舍入单测：unitPrice 先 HALF_UP 保留 2 位，再乘数量计算 lineAmount（Mockito 隔离 DB）。
 */
class ProductPricingRoundingTest {

    @Test
    void unitPriceRoundsHalfUpToTwoDecimalsBeforeMultiplyingQty() {
        ProductSkuMapper skuMapper = mock(ProductSkuMapper.class);
        ProductSpuMapper spuMapper = mock(ProductSpuMapper.class);
        SkuStorePriceMapper storePriceMapper = mock(SkuStorePriceMapper.class);
        SkuTierRegionPriceMapper tierMapper = mock(SkuTierRegionPriceMapper.class);
        SkuLadderPriceMapper ladderMapper = mock(SkuLadderPriceMapper.class);
        PromoGiftRuleMapper promoMapper = mock(PromoGiftRuleMapper.class);
        StoreProfileProvider profileProvider = mock(StoreProfileProvider.class);
        SkuAreaRuleEvaluator evaluator = mock(SkuAreaRuleEvaluator.class);

        ProductSku sku = new ProductSku();
        sku.setId(1L);
        sku.setSpuId(2L);
        sku.setName("舍入测试SKU");
        sku.setBasePrice(new BigDecimal("36.005"));
        sku.setStatus(ProductStatus.ON_SHELF.name());
        ProductSpu spu = new ProductSpu();
        spu.setId(2L);
        spu.setStatus(ProductStatus.ON_SHELF.name());

        when(skuMapper.selectById(1L)).thenReturn(sku);
        when(spuMapper.selectById(2L)).thenReturn(spu);
        when(storePriceMapper.selectOne(any())).thenReturn(null);
        when(tierMapper.selectList(any())).thenReturn(List.of());
        when(ladderMapper.selectOne(any())).thenReturn(null);
        when(profileProvider.getStoreProfile(10L)).thenReturn(
                new StoreProfileInfo(10L, "330000", "330100", "STANDARD", "APPROVED"));

        ProductPricingFacadeImpl facade = new ProductPricingFacadeImpl(skuMapper, spuMapper, storePriceMapper,
                tierMapper, ladderMapper, promoMapper, profileProvider, evaluator);
        PriceQuoteSnapshot snapshot = facade.calculatePrice(10L, 1L, 2);

        // 36.005 HALF_UP → 36.01；36.01 × 2 = 72.02（而非 36.005 × 2 = 72.01）
        assertEquals("36.01", snapshot.unitPrice().toPlainString());
        assertEquals("72.02", snapshot.lineAmount().toPlainString());
        assertEquals(PriceType.BASE.name(), snapshot.priceType());
        assertNull(snapshot.matchedRuleId());
    }
}
