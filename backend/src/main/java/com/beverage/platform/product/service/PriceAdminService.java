package com.beverage.platform.product.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.beverage.platform.common.enums.CustomerLevel;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.common.spi.StoreProfileProvider;
import com.beverage.platform.product.dto.LadderPriceAdminVo;
import com.beverage.platform.product.dto.LadderPriceSaveRequest;
import com.beverage.platform.product.dto.StorePriceSaveRequest;
import com.beverage.platform.product.dto.StorePriceVo;
import com.beverage.platform.product.dto.TierRegionPriceSaveRequest;
import com.beverage.platform.product.dto.TierRegionPriceVo;
import com.beverage.platform.product.entity.SkuLadderPrice;
import com.beverage.platform.product.entity.SkuStorePrice;
import com.beverage.platform.product.entity.SkuTierRegionPrice;
import com.beverage.platform.product.error.ProductErrorCode;
import com.beverage.platform.product.mapper.ProductSkuMapper;
import com.beverage.platform.product.mapper.SkuLadderPriceMapper;
import com.beverage.platform.product.mapper.SkuStorePriceMapper;
import com.beverage.platform.product.mapper.SkuTierRegionPriceMapper;

import cn.dev33.satoken.stp.StpUtil;

/**
 * 后台专属价格配置 CRUD（Task 1.6 补齐）：
 * biz_sku_store_price / biz_sku_tier_region_price / biz_sku_ladder_price。
 * 校验：价格 BigDecimal > 0 且最多两位小数（HALF_UP 归一）；阶梯区间合法且不重叠；
 * 唯一键（store_price：sku+store；ladder：sku+minQty）重复冲突返回 409 PRODUCT_409_002。
 */
@Service
public class PriceAdminService {

    private final SkuStorePriceMapper storePriceMapper;
    private final SkuTierRegionPriceMapper tierRegionPriceMapper;
    private final SkuLadderPriceMapper ladderPriceMapper;
    private final ProductSkuMapper skuMapper;
    private final StoreProfileProvider storeProfileProvider;

    public PriceAdminService(SkuStorePriceMapper storePriceMapper,
                             SkuTierRegionPriceMapper tierRegionPriceMapper,
                             SkuLadderPriceMapper ladderPriceMapper,
                             ProductSkuMapper skuMapper,
                             StoreProfileProvider storeProfileProvider) {
        this.storePriceMapper = storePriceMapper;
        this.tierRegionPriceMapper = tierRegionPriceMapper;
        this.ladderPriceMapper = ladderPriceMapper;
        this.skuMapper = skuMapper;
        this.storeProfileProvider = storeProfileProvider;
    }

    // ==================== 单店专属价 ====================

    public List<StorePriceVo> listStorePrices(Long skuId, Long storeId) {
        LambdaQueryWrapper<SkuStorePrice> wrapper = new LambdaQueryWrapper<>();
        if (skuId != null) {
            wrapper.eq(SkuStorePrice::getSkuId, skuId);
        }
        if (storeId != null) {
            wrapper.eq(SkuStorePrice::getStoreId, storeId);
        }
        wrapper.orderByAsc(SkuStorePrice::getSkuId).orderByAsc(SkuStorePrice::getStoreId)
                .orderByAsc(SkuStorePrice::getId);
        return storePriceMapper.selectList(wrapper).stream().map(StorePriceVo::from).toList();
    }

    @Transactional
    public StorePriceVo createStorePrice(StorePriceSaveRequest req) {
        SkuStorePrice row = new SkuStorePrice();
        applyStorePriceFields(row, req);
        Long duplicate = storePriceMapper.selectCount(new LambdaQueryWrapper<SkuStorePrice>()
                .eq(SkuStorePrice::getSkuId, row.getSkuId())
                .eq(SkuStorePrice::getStoreId, row.getStoreId()));
        if (duplicate != null && duplicate > 0) {
            throw new BizException(ProductErrorCode.CODE_DUPLICATED, "该 SKU 的单店专属价已存在");
        }
        long operator = StpUtil.getLoginIdAsLong();
        row.setCreateBy(operator);
        row.setUpdateBy(operator);
        try {
            storePriceMapper.insert(row);
        } catch (DuplicateKeyException e) {
            throw new BizException(ProductErrorCode.CODE_DUPLICATED, "该 SKU 的单店专属价已存在");
        }
        return StorePriceVo.from(storePriceMapper.selectById(row.getId()));
    }

    @Transactional
    public StorePriceVo updateStorePrice(Long id, StorePriceSaveRequest req) {
        SkuStorePrice existing = id == null ? null : storePriceMapper.selectById(id);
        if (existing == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "单店专属价配置不存在");
        }
        applyStorePriceFields(existing, req);
        Long duplicate = storePriceMapper.selectCount(new LambdaQueryWrapper<SkuStorePrice>()
                .eq(SkuStorePrice::getSkuId, existing.getSkuId())
                .eq(SkuStorePrice::getStoreId, existing.getStoreId())
                .ne(SkuStorePrice::getId, id));
        if (duplicate != null && duplicate > 0) {
            throw new BizException(ProductErrorCode.CODE_DUPLICATED, "该 SKU 的单店专属价已存在");
        }
        Long operator = StpUtil.getLoginIdAsLong();
        // 显式 set 可空列：全局 FieldStrategy.NOT_NULL 下 updateById 会忽略 null，无法清空生效窗口
        try {
            storePriceMapper.update(null, new LambdaUpdateWrapper<SkuStorePrice>()
                    .eq(SkuStorePrice::getId, id)
                    .set(SkuStorePrice::getSkuId, existing.getSkuId())
                    .set(SkuStorePrice::getStoreId, existing.getStoreId())
                    .set(SkuStorePrice::getPrice, existing.getPrice())
                    .set(SkuStorePrice::getEffectiveStart, existing.getEffectiveStart())
                    .set(SkuStorePrice::getEffectiveEnd, existing.getEffectiveEnd())
                    .set(SkuStorePrice::getStatus, existing.getStatus())
                    .set(SkuStorePrice::getUpdateBy, operator));
        } catch (DuplicateKeyException e) {
            throw new BizException(ProductErrorCode.CODE_DUPLICATED, "该 SKU 的单店专属价已存在");
        }
        return StorePriceVo.from(storePriceMapper.selectById(id));
    }

    @Transactional
    public boolean deleteStorePrice(Long id) {
        SkuStorePrice existing = id == null ? null : storePriceMapper.selectById(id);
        if (existing == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "单店专属价配置不存在");
        }
        storePriceMapper.deleteById(id);
        return true;
    }

    // ==================== 客户等级/区域价 ====================

    public List<TierRegionPriceVo> listTierRegionPrices(Long skuId) {
        LambdaQueryWrapper<SkuTierRegionPrice> wrapper = new LambdaQueryWrapper<>();
        if (skuId != null) {
            wrapper.eq(SkuTierRegionPrice::getSkuId, skuId);
        }
        wrapper.orderByAsc(SkuTierRegionPrice::getSkuId).orderByAsc(SkuTierRegionPrice::getId);
        return tierRegionPriceMapper.selectList(wrapper).stream().map(TierRegionPriceVo::from).toList();
    }

    @Transactional
    public TierRegionPriceVo createTierRegionPrice(TierRegionPriceSaveRequest req) {
        SkuTierRegionPrice row = new SkuTierRegionPrice();
        applyTierRegionPriceFields(row, req);
        long operator = StpUtil.getLoginIdAsLong();
        row.setCreateBy(operator);
        row.setUpdateBy(operator);
        tierRegionPriceMapper.insert(row);
        return TierRegionPriceVo.from(tierRegionPriceMapper.selectById(row.getId()));
    }

    @Transactional
    public TierRegionPriceVo updateTierRegionPrice(Long id, TierRegionPriceSaveRequest req) {
        SkuTierRegionPrice existing = id == null ? null : tierRegionPriceMapper.selectById(id);
        if (existing == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "客户等级/区域价配置不存在");
        }
        applyTierRegionPriceFields(existing, req);
        existing.setUpdateBy(StpUtil.getLoginIdAsLong());
        tierRegionPriceMapper.updateById(existing);
        return TierRegionPriceVo.from(tierRegionPriceMapper.selectById(id));
    }

    @Transactional
    public boolean deleteTierRegionPrice(Long id) {
        SkuTierRegionPrice existing = id == null ? null : tierRegionPriceMapper.selectById(id);
        if (existing == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "客户等级/区域价配置不存在");
        }
        tierRegionPriceMapper.deleteById(id);
        return true;
    }

    // ==================== 整箱阶梯价 ====================

    public List<LadderPriceAdminVo> listLadderPrices(Long skuId) {
        LambdaQueryWrapper<SkuLadderPrice> wrapper = new LambdaQueryWrapper<>();
        if (skuId != null) {
            wrapper.eq(SkuLadderPrice::getSkuId, skuId);
        }
        wrapper.orderByAsc(SkuLadderPrice::getSkuId).orderByAsc(SkuLadderPrice::getMinQty)
                .orderByAsc(SkuLadderPrice::getId);
        return ladderPriceMapper.selectList(wrapper).stream().map(LadderPriceAdminVo::from).toList();
    }

    @Transactional
    public LadderPriceAdminVo createLadderPrice(LadderPriceSaveRequest req) {
        SkuLadderPrice row = new SkuLadderPrice();
        applyLadderFields(row, req);
        checkLadderUniqueAndOverlap(row.getSkuId(), row.getMinQty(), row.getMaxQty(), null);
        long operator = StpUtil.getLoginIdAsLong();
        row.setCreateBy(operator);
        row.setUpdateBy(operator);
        try {
            ladderPriceMapper.insert(row);
        } catch (DuplicateKeyException e) {
            throw new BizException(ProductErrorCode.CODE_DUPLICATED, "该 SKU 的阶梯起始箱数配置已存在");
        }
        return LadderPriceAdminVo.from(ladderPriceMapper.selectById(row.getId()));
    }

    @Transactional
    public LadderPriceAdminVo updateLadderPrice(Long id, LadderPriceSaveRequest req) {
        SkuLadderPrice existing = id == null ? null : ladderPriceMapper.selectById(id);
        if (existing == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "阶梯价配置不存在");
        }
        applyLadderFields(existing, req);
        checkLadderUniqueAndOverlap(existing.getSkuId(), existing.getMinQty(), existing.getMaxQty(), id);
        Long operator = StpUtil.getLoginIdAsLong();
        // 显式 set maxQty：允许 PUT maxQty=null 将阶梯改为无上限（updateById 会忽略 null）
        try {
            ladderPriceMapper.update(null, new LambdaUpdateWrapper<SkuLadderPrice>()
                    .eq(SkuLadderPrice::getId, id)
                    .set(SkuLadderPrice::getSkuId, existing.getSkuId())
                    .set(SkuLadderPrice::getMinQty, existing.getMinQty())
                    .set(SkuLadderPrice::getMaxQty, existing.getMaxQty())
                    .set(SkuLadderPrice::getPrice, existing.getPrice())
                    .set(SkuLadderPrice::getStatus, existing.getStatus())
                    .set(SkuLadderPrice::getUpdateBy, operator));
        } catch (DuplicateKeyException e) {
            throw new BizException(ProductErrorCode.CODE_DUPLICATED, "该 SKU 的阶梯起始箱数配置已存在");
        }
        return LadderPriceAdminVo.from(ladderPriceMapper.selectById(id));
    }

    @Transactional
    public boolean deleteLadderPrice(Long id) {
        SkuLadderPrice existing = id == null ? null : ladderPriceMapper.selectById(id);
        if (existing == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "阶梯价配置不存在");
        }
        ladderPriceMapper.deleteById(id);
        return true;
    }

    // ==================== 校验与字段归一 ====================

    private void applyStorePriceFields(SkuStorePrice row, StorePriceSaveRequest req) {
        requireSku(req.skuId());
        requireStore(req.storeId());
        if (req.effectiveStart() != null && req.effectiveEnd() != null
                && req.effectiveStart().isAfter(req.effectiveEnd())) {
            throw new BizException(ProductErrorCode.INVALID_PARAM, "effectiveStart 不能晚于 effectiveEnd");
        }
        row.setSkuId(req.skuId());
        row.setStoreId(req.storeId());
        row.setPrice(normalizePrice(req.price()));
        row.setEffectiveStart(req.effectiveStart());
        row.setEffectiveEnd(req.effectiveEnd());
        row.setStatus(normalizeStatus(req.status()));
    }

    private void applyTierRegionPriceFields(SkuTierRegionPrice row, TierRegionPriceSaveRequest req) {
        requireSku(req.skuId());
        String level = normalizeCode(req.customerLevel());
        if (!level.isEmpty()) {
            try {
                CustomerLevel.valueOf(level);
            } catch (IllegalArgumentException e) {
                throw new BizException(ProductErrorCode.INVALID_PARAM, "customerLevel 不合法");
            }
        }
        row.setSkuId(req.skuId());
        row.setCustomerLevel(level);
        row.setProvinceCode(normalizeCode(req.provinceCode()));
        row.setCityCode(normalizeCode(req.cityCode()));
        row.setPrice(normalizePrice(req.price()));
        row.setPriority(req.priority() == null ? 0 : req.priority());
        row.setStatus(normalizeStatus(req.status()));
    }

    private void applyLadderFields(SkuLadderPrice row, LadderPriceSaveRequest req) {
        requireSku(req.skuId());
        if (req.minQty() == null || req.minQty() < 1) {
            throw new BizException(ProductErrorCode.INVALID_PARAM, "minQty 必须大于 0");
        }
        if (req.maxQty() != null && req.maxQty() < req.minQty()) {
            throw new BizException(ProductErrorCode.INVALID_PARAM, "maxQty 不能小于 minQty");
        }
        row.setSkuId(req.skuId());
        row.setMinQty(req.minQty());
        row.setMaxQty(req.maxQty());
        row.setPrice(normalizePrice(req.price()));
        row.setStatus(normalizeStatus(req.status()));
    }

    private void checkLadderUniqueAndOverlap(Long skuId, Integer minQty, Integer maxQty, Long excludeId) {
        LambdaQueryWrapper<SkuLadderPrice> dupWrapper = new LambdaQueryWrapper<SkuLadderPrice>()
                .eq(SkuLadderPrice::getSkuId, skuId)
                .eq(SkuLadderPrice::getMinQty, minQty);
        if (excludeId != null) {
            dupWrapper.ne(SkuLadderPrice::getId, excludeId);
        }
        Long duplicate = ladderPriceMapper.selectCount(dupWrapper);
        if (duplicate != null && duplicate > 0) {
            throw new BizException(ProductErrorCode.CODE_DUPLICATED, "该 SKU 的阶梯起始箱数配置已存在");
        }
        List<SkuLadderPrice> existing = ladderPriceMapper.selectList(
                new LambdaQueryWrapper<SkuLadderPrice>().eq(SkuLadderPrice::getSkuId, skuId));
        for (SkuLadderPrice other : existing) {
            if (excludeId != null && excludeId.equals(other.getId())) {
                continue;
            }
            boolean leftOverlap = maxQty == null || other.getMinQty() <= maxQty;
            boolean rightOverlap = other.getMaxQty() == null || minQty <= other.getMaxQty();
            if (leftOverlap && rightOverlap) {
                throw new BizException(ProductErrorCode.INVALID_PARAM, "阶梯价区间与已有配置重叠");
            }
        }
    }

    private void requireSku(Long skuId) {
        if (skuId == null || skuMapper.selectById(skuId) == null) {
            throw new BizException(ProductErrorCode.SKU_NOT_FOUND);
        }
    }

    private void requireStore(Long storeId) {
        if (storeId == null || storeProfileProvider.getStoreProfile(storeId) == null) {
            throw new BizException(CommonErrorCode.NOT_FOUND, "门店不存在");
        }
    }

    private BigDecimal normalizePrice(BigDecimal price) {
        if (price == null || price.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException(ProductErrorCode.INVALID_PARAM, "price 必须大于 0");
        }
        if (price.scale() > 2) {
            throw new BizException(ProductErrorCode.INVALID_PARAM, "price 最多两位小数");
        }
        return price.setScale(2, RoundingMode.HALF_UP);
    }

    private int normalizeStatus(Integer status) {
        if (status == null) {
            return 1;
        }
        if (status != 0 && status != 1) {
            throw new BizException(ProductErrorCode.INVALID_PARAM, "status 仅支持 1 启用 / 0 停用");
        }
        return status;
    }

    private String normalizeCode(String value) {
        return value == null ? "" : value.trim();
    }
}
