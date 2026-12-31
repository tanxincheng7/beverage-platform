package com.beverage.platform.sfa.mapper;

import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.sfa.entity.StoreCoordinateSubmit;

@Mapper
public interface StoreCoordinateSubmitMapper extends BaseMapper<StoreCoordinateSubmit> {

    @Select("SELECT * FROM biz_store_coordinate_submit WHERE idempotent_key = #{key} LIMIT 1")
    StoreCoordinateSubmit selectByIdempotentKey(@Param("key") String key);

    @Select("SELECT * FROM biz_store_coordinate_submit WHERE id = #{id} LIMIT 1 FOR UPDATE")
    StoreCoordinateSubmit selectByIdForUpdate(@Param("id") Long id);

    @Select("""
            SELECT * FROM biz_store_coordinate_submit
             WHERE (#{status} IS NULL OR status = #{status})
               AND (#{storeId} IS NULL OR store_id = #{storeId})
             ORDER BY id DESC
             LIMIT 500
            """)
    List<StoreCoordinateSubmit> list(@Param("status") String status, @Param("storeId") Long storeId);

    @Update("""
            UPDATE biz_store_coordinate_submit
               SET status = #{newStatus}, audit_by = #{auditBy}, audit_time = #{auditTime},
                   audit_remark = #{auditRemark}, update_time = NOW()
             WHERE id = #{id} AND status = #{expectedStatus}
            """)
    int casAudit(@Param("id") Long id, @Param("expectedStatus") String expectedStatus,
                 @Param("newStatus") String newStatus, @Param("auditBy") Long auditBy,
                 @Param("auditTime") LocalDateTime auditTime, @Param("auditRemark") String auditRemark);

    @Update("""
            UPDATE biz_store_coordinate_submit
               SET status = 'REJECTED', audit_by = #{auditBy}, audit_time = #{auditTime},
                   audit_remark = #{auditRemark}, update_time = NOW()
             WHERE store_id = #{storeId} AND status = 'PENDING' AND id <> #{excludeId}
            """)
    int rejectOtherPending(@Param("storeId") Long storeId, @Param("excludeId") Long excludeId,
                           @Param("auditBy") Long auditBy, @Param("auditTime") LocalDateTime auditTime,
                           @Param("auditRemark") String auditRemark);
}
