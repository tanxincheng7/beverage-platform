package com.beverage.platform.product.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 门店常购清单（biz_store_favorite，UNIQUE(store_id, sku_id)）。
 */
@TableName("biz_store_favorite")
public class StoreFavorite {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long storeId;
    private Long skuId;
    private Integer freqCount;
    private LocalDateTime lastOrderTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getStoreId() { return storeId; }
    public void setStoreId(Long storeId) { this.storeId = storeId; }
    public Long getSkuId() { return skuId; }
    public void setSkuId(Long skuId) { this.skuId = skuId; }
    public Integer getFreqCount() { return freqCount; }
    public void setFreqCount(Integer freqCount) { this.freqCount = freqCount; }
    public LocalDateTime getLastOrderTime() { return lastOrderTime; }
    public void setLastOrderTime(LocalDateTime lastOrderTime) { this.lastOrderTime = lastOrderTime; }
    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }
    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
