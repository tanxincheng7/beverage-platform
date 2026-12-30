package com.beverage.platform.warehouse.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.warehouse.entity.WarehouseStock;

/**
 * 库存 CAS 原子更新：全部为单条条件 UPDATE 并校验 affected == 1（禁止无保护 SELECT 再 UPDATE）。
 */
@Mapper
public interface WarehouseStockMapper extends BaseMapper<WarehouseStock> {

    /** 行不存在时创建 0 库存行（唯一键 uk_stock_wh_sku 幂等保护） */
    @Insert("""
            INSERT IGNORE INTO biz_warehouse_stock
                (id, warehouse_id, sku_id, physical_qty, locked_qty, available_qty, scrap_qty, version)
            VALUES (#{id}, #{warehouseId}, #{skuId}, 0, 0, 0, 0, 0)
            """)
    int ensureRow(@Param("id") Long id, @Param("warehouseId") Long warehouseId, @Param("skuId") Long skuId);

    /** 入库/退货良品入库：physical + qty, available + qty */
    @Update("""
            UPDATE biz_warehouse_stock
               SET physical_qty = physical_qty + #{qty}, available_qty = available_qty + #{qty}, version = version + 1
             WHERE warehouse_id = #{warehouseId} AND sku_id = #{skuId}
            """)
    int increasePhysicalAndAvailable(@Param("warehouseId") Long warehouseId, @Param("skuId") Long skuId, @Param("qty") int qty);

    /** 报损隔离入库：仅 scrap_qty + qty（不动 physical/available） */
    @Update("""
            UPDATE biz_warehouse_stock
               SET scrap_qty = scrap_qty + #{qty}, version = version + 1
             WHERE warehouse_id = #{warehouseId} AND sku_id = #{skuId}
            """)
    int increaseScrap(@Param("warehouseId") Long warehouseId, @Param("skuId") Long skuId, @Param("qty") int qty);

    /** 下单锁库：available >= qty 才允许 locked + qty, available - qty */
    @Update("""
            UPDATE biz_warehouse_stock
               SET locked_qty = locked_qty + #{qty}, available_qty = available_qty - #{qty}, version = version + 1
             WHERE warehouse_id = #{warehouseId} AND sku_id = #{skuId} AND available_qty >= #{qty}
            """)
    int lockStock(@Param("warehouseId") Long warehouseId, @Param("skuId") Long skuId, @Param("qty") int qty);

    /** 释放锁库：locked >= qty 才允许 locked - qty, available + qty */
    @Update("""
            UPDATE biz_warehouse_stock
               SET locked_qty = locked_qty - #{qty}, available_qty = available_qty + #{qty}, version = version + 1
             WHERE warehouse_id = #{warehouseId} AND sku_id = #{skuId} AND locked_qty >= #{qty}
            """)
    int releaseStock(@Param("warehouseId") Long warehouseId, @Param("skuId") Long skuId, @Param("qty") int qty);

    /** 发货出库：locked >= qty 且 physical >= qty 才允许 physical - qty, locked - qty */
    @Update("""
            UPDATE biz_warehouse_stock
               SET physical_qty = physical_qty - #{qty}, locked_qty = locked_qty - #{qty}, version = version + 1
             WHERE warehouse_id = #{warehouseId} AND sku_id = #{skuId}
               AND locked_qty >= #{qty} AND physical_qty >= #{qty}
            """)
    int deductOut(@Param("warehouseId") Long warehouseId, @Param("skuId") Long skuId, @Param("qty") int qty);

    /** 调拨调出：physical >= qty 且 available >= qty 才允许 physical - qty, available - qty */
    @Update("""
            UPDATE biz_warehouse_stock
               SET physical_qty = physical_qty - #{qty}, available_qty = available_qty - #{qty}, version = version + 1
             WHERE warehouse_id = #{warehouseId} AND sku_id = #{skuId}
               AND physical_qty >= #{qty} AND available_qty >= #{qty}
            """)
    int transferOut(@Param("warehouseId") Long warehouseId, @Param("skuId") Long skuId, @Param("qty") int qty);

    /** 盘点调整：保证 physical+delta >= locked 且 available+delta >= 0 且 physical+delta >= 0 */
    @Update("""
            UPDATE biz_warehouse_stock
               SET physical_qty = physical_qty + #{delta}, available_qty = available_qty + #{delta}, version = version + 1
             WHERE warehouse_id = #{warehouseId} AND sku_id = #{skuId}
               AND physical_qty + #{delta} >= locked_qty
               AND available_qty + #{delta} >= 0
               AND physical_qty + #{delta} >= 0
            """)
    int adjustStock(@Param("warehouseId") Long warehouseId, @Param("skuId") Long skuId, @Param("delta") int delta);
}
