package com.beverage.platform.dist.mapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.dist.entity.DistCommissionLedger;

@Mapper
public interface DistCommissionLedgerMapper extends BaseMapper<DistCommissionLedger> {

    @Select("SELECT * FROM biz_dist_commission_ledger WHERE idempotent_key = #{key} LIMIT 1")
    DistCommissionLedger selectByIdempotentKey(@Param("key") String key);

    @Select("SELECT * FROM biz_dist_commission_ledger WHERE id = #{id} FOR UPDATE")
    DistCommissionLedger selectByIdForUpdate(@Param("id") Long id);

    @Select("""
            SELECT * FROM biz_dist_commission_ledger
             WHERE order_id = #{orderId} AND entry_type = 'EARN'
             ORDER BY id ASC FOR UPDATE
            """)
    List<DistCommissionLedger> selectEarnByOrderForUpdate(@Param("orderId") Long orderId);

    @Select("""
            SELECT * FROM biz_dist_commission_ledger
             WHERE order_id = #{orderId} AND entry_type = 'EARN' AND status = 'WAIT_REPAYMENT'
             ORDER BY id ASC FOR UPDATE
            """)
    List<DistCommissionLedger> selectWaitRepaymentEarnByOrderForUpdate(@Param("orderId") Long orderId);

    @Select("""
            SELECT COALESCE(SUM(-commission_amount), 0) FROM biz_dist_commission_ledger
             WHERE related_ledger_id = #{ledgerId} AND entry_type = 'REVERSAL'
            """)
    BigDecimal sumReversalByLedgerId(@Param("ledgerId") Long ledgerId);

    @Select("""
            SELECT * FROM biz_dist_commission_ledger
             WHERE user_id = #{userId} AND entry_type = 'EARN' AND status = 'AVAILABLE'
             ORDER BY id ASC FOR UPDATE
            """)
    List<DistCommissionLedger> selectAvailableEarnByUserForUpdate(@Param("userId") Long userId);

    @Select("""
            SELECT l.id FROM biz_dist_commission_ledger l
              JOIN biz_order o ON o.id = l.order_id
             WHERE l.entry_type = 'EARN' AND l.status = 'WAIT_AFTER_SALE'
               AND l.id > #{lastId}
               AND o.after_sale_expire_at IS NOT NULL AND o.after_sale_expire_at < NOW()
               AND NOT EXISTS (
                   SELECT 1 FROM biz_return_order r
                    WHERE r.order_id = l.order_id AND r.deleted = 0
                      AND r.status IN ('PENDING', 'APPROVED', 'GOODS_RECEIVED')
               )
             ORDER BY l.id ASC
             LIMIT 100
            """)
    List<Long> selectUnlockCandidateIds(@Param("lastId") Long lastId);

    @Update("""
            UPDATE biz_dist_commission_ledger
               SET status = #{newStatus},
                   available_time = CASE WHEN #{newStatus} = 'AVAILABLE' THEN #{now} ELSE available_time END,
                   update_time = NOW()
             WHERE id = #{id} AND status = #{expectedStatus}
            """)
    int casStatus(@Param("id") Long id, @Param("expectedStatus") String expectedStatus,
                  @Param("newStatus") String newStatus, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE biz_dist_commission_ledger
               SET status = 'WITHDRAWN', update_time = NOW()
             WHERE id = #{id} AND status = 'AVAILABLE'
            """)
    int casAvailableToWithdrawn(@Param("id") Long id);
}
