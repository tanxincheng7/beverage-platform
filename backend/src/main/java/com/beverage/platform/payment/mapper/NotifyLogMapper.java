package com.beverage.platform.payment.mapper;

import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.payment.entity.NotifyLog;

/**
 * 渠道回调日志 Mapper（biz_notify_log；状态字面量与 docs/03 NotifyStatus 一致）。
 */
@Mapper
public interface NotifyLogMapper extends BaseMapper<NotifyLog> {

    @Select("SELECT * FROM biz_notify_log WHERE idempotent_key = #{key} LIMIT 1")
    NotifyLog selectByIdempotentKey(@Param("key") String key);

    @Select("SELECT * FROM biz_notify_log WHERE idempotent_key = #{key} FOR UPDATE")
    NotifyLog selectByIdempotentKeyForUpdate(@Param("key") String key);

    @Update("""
            UPDATE biz_notify_log
               SET status = 'PENDING', error_msg = NULL, update_time = NOW()
             WHERE id = #{id} AND status = 'FAILED'
            """)
    int casResetFailedToPending(@Param("id") Long id);

    @Update("""
            UPDATE biz_notify_log
               SET status = 'SUCCESS', error_msg = NULL, sent_time = #{sentTime}, update_time = NOW()
             WHERE id = #{id}
            """)
    int markSuccess(@Param("id") Long id, @Param("sentTime") LocalDateTime sentTime);

    @Update("""
            UPDATE biz_notify_log
               SET status = 'FAILED', error_msg = #{errorMsg}, update_time = NOW()
             WHERE id = #{id} AND status <> 'SUCCESS'
            """)
    int markFailed(@Param("id") Long id, @Param("errorMsg") String errorMsg);
}
