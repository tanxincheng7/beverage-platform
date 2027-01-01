package com.beverage.platform.sfa.mapper;

import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.sfa.entity.VisitLog;

@Mapper
public interface VisitLogMapper extends BaseMapper<VisitLog> {

    @Select("SELECT * FROM biz_visit_log WHERE idempotent_key = #{key} LIMIT 1")
    VisitLog selectByIdempotentKey(@Param("key") String key);

    @Select("SELECT * FROM biz_visit_log WHERE id = #{id} LIMIT 1")
    VisitLog selectVisitById(@Param("id") Long id);

    @Select("""
            SELECT COUNT(*) FROM biz_visit_log
             WHERE salesman_id = #{salesmanId} AND status = 'PENDING_REVIEW'
            """)
    int countPendingReview(@Param("salesmanId") Long salesmanId);

    @Select("""
            SELECT COUNT(*) FROM biz_visit_log
             WHERE salesman_id = #{salesmanId}
               AND punch_time >= #{monthStart} AND punch_time < #{monthEnd}
            """)
    int countBySalesmanInRange(@Param("salesmanId") Long salesmanId,
                               @Param("monthStart") LocalDateTime monthStart,
                               @Param("monthEnd") LocalDateTime monthEnd);

    @Select("""
            SELECT * FROM biz_visit_log
             WHERE salesman_id = #{salesmanId}
               AND (#{status} IS NULL OR status = #{status})
             ORDER BY punch_time DESC, id DESC
             LIMIT #{limit}
            """)
    List<VisitLog> listMine(@Param("salesmanId") Long salesmanId, @Param("status") String status,
                            @Param("limit") int limit);

    @Select("""
            SELECT * FROM biz_visit_log
             WHERE (#{status} IS NULL OR status = #{status})
               AND (#{salesmanId} IS NULL OR salesman_id = #{salesmanId})
               AND (#{storeId} IS NULL OR store_id = #{storeId})
             ORDER BY punch_time DESC, id DESC
             LIMIT #{limit}
            """)
    List<VisitLog> listAdmin(@Param("status") String status, @Param("salesmanId") Long salesmanId,
                             @Param("storeId") Long storeId, @Param("limit") int limit);

    @Update("""
            UPDATE biz_visit_log
               SET status = #{newStatus}, audit_by = #{auditBy}, audit_time = #{auditTime},
                   audit_remark = #{auditRemark}, update_time = NOW()
             WHERE id = #{id} AND status = #{expectedStatus}
            """)
    int casAudit(@Param("id") Long id, @Param("expectedStatus") String expectedStatus,
                 @Param("newStatus") String newStatus, @Param("auditBy") Long auditBy,
                 @Param("auditTime") LocalDateTime auditTime, @Param("auditRemark") String auditRemark);
}
