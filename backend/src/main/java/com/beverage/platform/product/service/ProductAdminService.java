package com.beverage.platform.product.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.beverage.platform.common.enums.CategoryStatus;
import com.beverage.platform.common.enums.ProductStatus;
import com.beverage.platform.common.exception.BizException;
import com.beverage.platform.common.exception.CommonErrorCode;
import com.beverage.platform.product.dto.CategoryCreateRequest;
import com.beverage.platform.product.dto.CategoryUpdateRequest;
import com.beverage.platform.product.dto.CategoryVo;
import com.beverage.platform.product.dto.SkuAdminVo;
import com.beverage.platform.product.dto.SkuSaveRequest;
import com.beverage.platform.product.dto.SpuSaveRequest;
import com.beverage.platform.product.dto.SpuVo;
import com.beverage.platform.product.entity.Category;
import com.beverage.platform.product.entity.ProductSku;
import com.beverage.platform.product.entity.ProductSpu;
import com.beverage.platform.product.error.ProductErrorCode;
import com.beverage.platform.product.mapper.CategoryMapper;
import com.beverage.platform.product.mapper.ProductSkuMapper;
import com.beverage.platform.product.mapper.ProductSpuMapper;

import cn.dev33.satoken.stp.StpUtil;
import tools.jackson.databind.json.JsonMapper;

/**
 * 后台商品管理（分类 / SPU / 整箱 SKU CRUD + 上下架 + 批量删除，统一使用 deleteByIds）。
 */
@Service
public class ProductAdminService {

    private final CategoryMapper categoryMapper;
    private final ProductSpuMapper spuMapper;
    private final ProductSkuMapper skuMapper;
    private final JsonMapper jsonMapper;

    public ProductAdminService(CategoryMapper categoryMapper,
                               ProductSpuMapper spuMapper,
                               ProductSkuMapper skuMapper,
                               JsonMapper jsonMapper) {
        this.categoryMapper = categoryMapper;
        this.spuMapper = spuMapper;
        this.skuMapper = skuMapper;
        this.jsonMapper = jsonMapper;
    }

    // ==================== 分类 ====================

    public List<CategoryVo> listCategories() {
        return categoryMapper.selectList(new LambdaQueryWrapper<Category>()
                        .orderByAsc(Category::getSort).orderByAsc(Category::getId))
                .stream().map(CategoryVo::from).toList();
    }

    @Transactional
    public CategoryVo createCategory(CategoryCreateRequest req) {
        long operator = StpUtil.getLoginIdAsLong();
        Long parentId = req.parentId() == null ? 0L : req.parentId();
        requireParentExists(parentId, null);
        Category category = new Category();
        category.setId(IdWorker.getId());
        category.setParentId(parentId);
        category.setName(requireText(req.name(), "分类名称"));
        category.setIcon(trimToNull(req.icon()));
        category.setSort(req.sort() == null ? 0 : req.sort());
        category.setStatus(CategoryStatus.ENABLED.name());
        category.setCreateBy(operator);
        category.setUpdateBy(operator);
        categoryMapper.insert(category);
        return CategoryVo.from(categoryMapper.selectById(category.getId()));
    }

    @Transactional
    public CategoryVo updateCategory(Long id, CategoryUpdateRequest req) {
        Category existing = id == null ? null : categoryMapper.selectById(id);
        if (existing == null) {
            throw new BizException(ProductErrorCode.CATEGORY_NOT_FOUND);
        }
        long operator = StpUtil.getLoginIdAsLong();
        LambdaUpdateWrapper<Category> update = new LambdaUpdateWrapper<Category>()
                .eq(Category::getId, id)
                .set(Category::getUpdateBy, operator);
        if (req.parentId() != null) {
            requireParentExists(req.parentId(), id);
            update.set(Category::getParentId, req.parentId());
        }
        if (req.name() != null) {
            update.set(Category::getName, requireText(req.name(), "分类名称"));
        }
        if (req.icon() != null) {
            update.set(Category::getIcon, trimToNull(req.icon()));
        }
        if (req.sort() != null) {
            update.set(Category::getSort, req.sort());
        }
        if (req.status() != null) {
            update.set(Category::getStatus, parseEnum(req.status(), CategoryStatus.class).name());
        }
        updateCategoryRow(id, update);
        return CategoryVo.from(categoryMapper.selectById(id));
    }

    @Transactional
    public int batchDeleteCategories(List<Long> ids) {
        List<Long> distinct = distinctIds(ids);
        Long childCount = categoryMapper.selectCount(new LambdaQueryWrapper<Category>()
                .in(Category::getParentId, distinct)
                .notIn(Category::getId, distinct));
        if (childCount != null && childCount > 0) {
            throw new BizException(ProductErrorCode.DELETE_BLOCKED, "存在子分类，不可删除");
        }
        Long spuCount = spuMapper.selectCount(new LambdaQueryWrapper<ProductSpu>()
                .in(ProductSpu::getCategoryId, distinct));
        if (spuCount != null && spuCount > 0) {
            throw new BizException(ProductErrorCode.DELETE_BLOCKED, "分类下存在商品，不可删除");
        }
        return categoryMapper.deleteByIds(distinct);
    }

    // ==================== SPU ====================

    public List<SpuVo> listSpus(Long categoryId, String status, String keyword) {
        LambdaQueryWrapper<ProductSpu> wrapper = new LambdaQueryWrapper<>();
        if (categoryId != null) {
            wrapper.eq(ProductSpu::getCategoryId, categoryId);
        }
        if (status != null && !status.isBlank()) {
            wrapper.eq(ProductSpu::getStatus, parseEnum(status, ProductStatus.class).name());
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(ProductSpu::getName, kw).or().like(ProductSpu::getSpuCode, kw));
        }
        wrapper.orderByAsc(ProductSpu::getSort).orderByAsc(ProductSpu::getId);
        return spuMapper.selectList(wrapper).stream().map(this::toSpuVo).toList();
    }

    @Transactional
    public SpuVo createSpu(SpuSaveRequest req) {
        requireCategoryExists(req.categoryId());
        long operator = StpUtil.getLoginIdAsLong();
        ProductSpu spu = new ProductSpu();
        spu.setId(IdWorker.getId());
        applySpuFields(spu, req);
        if (req.status() == null) {
            spu.setStatus(ProductStatus.OFF_SHELF.name());
        }
        spu.setCreateBy(operator);
        spu.setUpdateBy(operator);
        try {
            spuMapper.insert(spu);
        } catch (DuplicateKeyException e) {
            throw new BizException(ProductErrorCode.CODE_DUPLICATED, "spuCode 已存在");
        }
        return toSpuVo(spuMapper.selectById(spu.getId()));
    }

    @Transactional
    public SpuVo updateSpu(Long id, SpuSaveRequest req) {
        ProductSpu existing = id == null ? null : spuMapper.selectById(id);
        if (existing == null) {
            throw new BizException(ProductErrorCode.SKU_NOT_FOUND, "SPU 不存在");
        }
        requireCategoryExists(req.categoryId());
        Long duplicate = spuMapper.selectCount(new LambdaQueryWrapper<ProductSpu>()
                .eq(ProductSpu::getSpuCode, req.spuCode().trim())
                .ne(ProductSpu::getId, id));
        if (duplicate != null && duplicate > 0) {
            throw new BizException(ProductErrorCode.CODE_DUPLICATED, "spuCode 已存在");
        }
        long operator = StpUtil.getLoginIdAsLong();
        applySpuFields(existing, req);
        existing.setUpdateBy(operator);
        try {
            spuMapper.updateById(existing);
        } catch (DuplicateKeyException e) {
            throw new BizException(ProductErrorCode.CODE_DUPLICATED, "spuCode 已存在");
        }
        return toSpuVo(spuMapper.selectById(id));
    }

    @Transactional
    public int batchDeleteSpus(List<Long> ids) {
        List<Long> distinct = distinctIds(ids);
        Long skuCount = skuMapper.selectCount(new LambdaQueryWrapper<ProductSku>()
                .in(ProductSku::getSpuId, distinct));
        if (skuCount != null && skuCount > 0) {
            throw new BizException(ProductErrorCode.DELETE_BLOCKED, "SPU 下存在 SKU，不可删除");
        }
        return spuMapper.deleteByIds(distinct);
    }

    // ==================== SKU ====================

    public List<SkuAdminVo> listSkus(Long spuId, String status, String keyword) {
        LambdaQueryWrapper<ProductSku> wrapper = new LambdaQueryWrapper<>();
        if (spuId != null) {
            wrapper.eq(ProductSku::getSpuId, spuId);
        }
        if (status != null && !status.isBlank()) {
            wrapper.eq(ProductSku::getStatus, parseEnum(status, ProductStatus.class).name());
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(ProductSku::getName, kw).or().like(ProductSku::getSkuCode, kw));
        }
        wrapper.orderByAsc(ProductSku::getSort).orderByAsc(ProductSku::getId);
        return skuMapper.selectList(wrapper).stream().map(SkuAdminVo::from).toList();
    }

    @Transactional
    public SkuAdminVo createSku(SkuSaveRequest req) {
        requireSpuExists(req.spuId());
        long operator = StpUtil.getLoginIdAsLong();
        ProductSku sku = new ProductSku();
        sku.setId(IdWorker.getId());
        applySkuFields(sku, req, null);
        if (req.status() == null) {
            sku.setStatus(ProductStatus.OFF_SHELF.name());
        }
        sku.setCreateBy(operator);
        sku.setUpdateBy(operator);
        try {
            skuMapper.insert(sku);
        } catch (DuplicateKeyException e) {
            throw new BizException(ProductErrorCode.CODE_DUPLICATED, "skuCode 已存在");
        }
        return SkuAdminVo.from(skuMapper.selectById(sku.getId()));
    }

    @Transactional
    public SkuAdminVo updateSku(Long id, SkuSaveRequest req) {
        ProductSku existing = id == null ? null : skuMapper.selectById(id);
        if (existing == null) {
            throw new BizException(ProductErrorCode.SKU_NOT_FOUND);
        }
        requireSpuExists(req.spuId());
        Long duplicate = skuMapper.selectCount(new LambdaQueryWrapper<ProductSku>()
                .eq(ProductSku::getSkuCode, req.skuCode().trim())
                .ne(ProductSku::getId, id));
        if (duplicate != null && duplicate > 0) {
            throw new BizException(ProductErrorCode.CODE_DUPLICATED, "skuCode 已存在");
        }
        long operator = StpUtil.getLoginIdAsLong();
        applySkuFields(existing, req, existing);
        existing.setUpdateBy(operator);
        try {
            skuMapper.updateById(existing);
        } catch (DuplicateKeyException e) {
            throw new BizException(ProductErrorCode.CODE_DUPLICATED, "skuCode 已存在");
        }
        return SkuAdminVo.from(skuMapper.selectById(id));
    }

    @Transactional
    public int batchDeleteSkus(List<Long> ids) {
        return skuMapper.deleteByIds(distinctIds(ids));
    }

    // ==================== helpers ====================

    private void applySpuFields(ProductSpu spu, SpuSaveRequest req) {
        spu.setCategoryId(req.categoryId());
        spu.setSpuCode(requireText(req.spuCode(), "spuCode"));
        spu.setName(requireText(req.name(), "商品名称"));
        spu.setBrand(trimToNull(req.brand()));
        spu.setUnit(trimToNull(req.unit()) == null ? "箱" : req.unit().trim());
        spu.setSpec(trimToNull(req.spec()));
        spu.setMainImage(trimToNull(req.mainImage()));
        spu.setImages(req.images() == null ? null : jsonMapper.writeValueAsString(req.images()));
        spu.setDescription(req.description());
        spu.setSort(req.sort() == null ? 0 : req.sort());
        if (req.status() != null) {
            spu.setStatus(parseEnum(req.status(), ProductStatus.class).name());
        }
    }

    private void applySkuFields(ProductSku sku, SkuSaveRequest req, ProductSku existing) {
        sku.setSpuId(req.spuId());
        sku.setSkuCode(requireText(req.skuCode(), "skuCode"));
        sku.setName(requireText(req.name(), "SKU 名称"));
        sku.setFlavor(trimToNull(req.flavor()));
        sku.setSpec(trimToNull(req.spec()));
        if (req.boxQty() != null) {
            sku.setBoxQty(req.boxQty());
        } else if (sku.getBoxQty() == null) {
            sku.setBoxQty(1);
        }
        BigDecimal basePrice = req.basePrice();
        if (basePrice == null || basePrice.compareTo(BigDecimal.ZERO) < 0 || basePrice.scale() > 2) {
            throw new BizException(ProductErrorCode.INVALID_PARAM, "basePrice 不合法");
        }
        sku.setBasePrice(basePrice.setScale(2, RoundingMode.HALF_UP));
        if (req.moq() != null) {
            sku.setMoq(req.moq());
        } else if (sku.getMoq() == null) {
            sku.setMoq(1);
        }
        sku.setMixGroup(trimToNull(req.mixGroup()));
        sku.setWeight(req.weight());
        sku.setSort(req.sort() == null ? (existing == null ? 0 : existing.getSort()) : req.sort());
        if (req.status() != null) {
            sku.setStatus(parseEnum(req.status(), ProductStatus.class).name());
        }
        if (req.isGiftOnly() != null) {
            if (req.isGiftOnly() != 0 && req.isGiftOnly() != 1) {
                throw new BizException(ProductErrorCode.INVALID_PARAM, "isGiftOnly 仅支持 0 或 1");
            }
            sku.setIsGiftOnly(req.isGiftOnly());
        } else if (existing == null || sku.getIsGiftOnly() == null) {
            sku.setIsGiftOnly(0);
        }
    }

    private SpuVo toSpuVo(ProductSpu spu) {
        List<String> images = null;
        if (spu.getImages() != null && !spu.getImages().isBlank()) {
            String[] arr = jsonMapper.readValue(spu.getImages(), String[].class);
            images = List.of(arr);
        }
        return new SpuVo(spu.getId(), spu.getCategoryId(), spu.getSpuCode(), spu.getName(), spu.getBrand(),
                spu.getUnit(), spu.getSpec(), spu.getMainImage(), images, spu.getDescription(), spu.getStatus(),
                spu.getSort(), spu.getCreateTime(), spu.getUpdateTime());
    }

    private void requireCategoryExists(Long categoryId) {
        if (categoryId == null || categoryMapper.selectById(categoryId) == null) {
            throw new BizException(ProductErrorCode.CATEGORY_NOT_FOUND);
        }
    }

    private void requireSpuExists(Long spuId) {
        if (spuId == null || spuMapper.selectById(spuId) == null) {
            throw new BizException(ProductErrorCode.SKU_NOT_FOUND, "SPU 不存在");
        }
    }

    private void requireParentExists(Long parentId, Long selfId) {
        if (parentId == null || parentId == 0L) {
            return;
        }
        if (Objects.equals(parentId, selfId)) {
            throw new BizException(ProductErrorCode.INVALID_PARAM, "父分类不能是自身");
        }
        Category parent = categoryMapper.selectById(parentId);
        if (parent == null) {
            throw new BizException(ProductErrorCode.CATEGORY_NOT_FOUND, "父分类不存在");
        }
        if (selfId != null) {
            // 防止把父分类挂到自身后代之下形成环
            Category cursor = parent;
            int guard = 0;
            while (cursor != null && cursor.getParentId() != null && cursor.getParentId() != 0L && guard++ < 100) {
                if (Objects.equals(cursor.getParentId(), selfId)) {
                    throw new BizException(ProductErrorCode.INVALID_PARAM, "父分类不能是自身子分类");
                }
                cursor = categoryMapper.selectById(cursor.getParentId());
            }
        }
    }

    private void updateCategoryRow(Long id, LambdaUpdateWrapper<Category> update) {
        int affected = categoryMapper.update(null, update);
        if (affected != 1) {
            throw new BizException(ProductErrorCode.CATEGORY_NOT_FOUND);
        }
    }

    private List<Long> distinctIds(List<Long> ids) {
        List<Long> distinct = ids == null ? List.of() : ids.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, "ids 不能为空");
        }
        return distinct;
    }

    private String requireText(String value, String field) {
        if (value == null || value.trim().isEmpty()) {
            throw new BizException(CommonErrorCode.BAD_REQUEST, field + " 不能为空");
        }
        return value.trim();
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private <E extends Enum<E>> E parseEnum(String value, Class<E> type) {
        try {
            return Enum.valueOf(type, value.trim());
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BizException(ProductErrorCode.INVALID_PARAM, "非法的枚举值: " + value);
        }
    }
}
