package com.beverage.platform.customer.mapper;

import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.customer.entity.Store;

@Mapper
public interface StoreMapper extends BaseMapper<Store> {

    /** 认领/后台分配归属：仅当门店仍在公海（salesman_id IS NULL）时条件更新成功 */
    @Update("""
            UPDATE biz_store
               SET salesman_id = #{salesmanId}, bind_time = #{bindTime}, update_by = #{operatorId}
             WHERE id = #{storeId} AND salesman_id IS NULL AND deleted = 0
            """)
    int claimStore(@Param("storeId") Long storeId,
                   @Param("salesmanId") Long salesmanId,
                   @Param("bindTime") LocalDateTime bindTime,
                   @Param("operatorId") Long operatorId);

    /** 公海回收：原子条件更新，重新校验归属人与回收条件（基于 V1 既有列 last_order_at / bind_time） */
    @Update("""
            UPDATE biz_store
               SET salesman_id = NULL, bind_time = NULL, update_by = NULL
             WHERE id = #{storeId} AND salesman_id = #{salesmanId} AND deleted = 0
               AND ((last_order_at IS NOT NULL AND last_order_at < #{cutoff})
                    OR (last_order_at IS NULL AND bind_time IS NOT NULL AND bind_time < #{cutoff}))
            """)
    int reclaimStore(@Param("storeId") Long storeId,
                     @Param("salesmanId") Long salesmanId,
                     @Param("cutoff") LocalDateTime cutoff);

    /** 离职交接迁移归属：仅当当前归属仍为 fromSalesmanId 时更新成功 */
    @Update("""
            UPDATE biz_store
               SET salesman_id = #{toSalesmanId}, bind_time = #{bindTime}, update_by = #{operatorId}
             WHERE id = #{storeId} AND salesman_id = #{fromSalesmanId} AND deleted = 0
            """)
    int handoverStore(@Param("storeId") Long storeId,
                      @Param("fromSalesmanId") Long fromSalesmanId,
                      @Param("toSalesmanId") Long toSalesmanId,
                      @Param("bindTime") LocalDateTime bindTime,
                      @Param("operatorId") Long operatorId);

    /** 认证审核：仅 PENDING 状态可审核 */
    @Update("""
            UPDATE biz_store
               SET auth_status = #{authStatus}, auth_time = #{authTime}, auth_by = #{operatorId}, auth_remark = #{remark}
             WHERE id = #{storeId} AND auth_status = 'PENDING' AND deleted = 0
            """)
    int auditStore(@Param("storeId") Long storeId,
                   @Param("authStatus") String authStatus,
                   @Param("authTime") LocalDateTime authTime,
                   @Param("operatorId") Long operatorId,
                   @Param("remark") String remark);
}
