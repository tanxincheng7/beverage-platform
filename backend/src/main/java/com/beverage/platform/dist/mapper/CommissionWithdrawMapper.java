package com.beverage.platform.dist.mapper;

import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.dist.entity.CommissionWithdraw;

@Mapper
public interface CommissionWithdrawMapper extends BaseMapper<CommissionWithdraw> {

    @Select("SELECT * FROM biz_commission_withdraw WHERE id = #{id} FOR UPDATE")
    CommissionWithdraw selectByIdForUpdate(@Param("id") Long id);

    @Select("SELECT * FROM biz_commission_withdraw WHERE idempotent_key = #{key} LIMIT 1")
    CommissionWithdraw selectByIdempotentKey(@Param("key") String key);

    /** 非锁定当前读（清空 MyBatis 一级缓存）重查幂等键：账户行锁已串行化同用户提交，无需再锁提现单 */
    @Select("SELECT * FROM biz_commission_withdraw WHERE idempotent_key = #{key} LIMIT 1")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    CommissionWithdraw selectByIdempotentKeyFresh(@Param("key") String key);

    @Update("""
            UPDATE biz_commission_withdraw
               SET status = 'REJECTED', review_by = #{operatorId}, review_time = #{now},
                   review_remark = #{reason}, version = version + 1, update_time = NOW()
             WHERE id = #{id} AND status = 'PENDING_REVIEW' AND version = #{version}
            """)
    int casReject(@Param("id") Long id, @Param("version") Integer version,
                  @Param("operatorId") Long operatorId, @Param("now") LocalDateTime now,
                  @Param("reason") String reason);

    @Update("""
            UPDATE biz_commission_withdraw
               SET status = 'PAID', paid_by = #{operatorId}, paid_time = #{now},
                   review_by = #{operatorId}, review_time = #{now}, review_remark = #{remark},
                   receipt_url = #{receiptUrl}, payout_voucher_no = #{payoutVoucherNo},
                   ledger_ids = #{ledgerIds}, version = version + 1, update_time = NOW()
             WHERE id = #{id} AND status = 'PENDING_REVIEW' AND version = #{version}
            """)
    int casPaid(@Param("id") Long id, @Param("version") Integer version,
                @Param("operatorId") Long operatorId, @Param("now") LocalDateTime now,
                @Param("remark") String remark, @Param("receiptUrl") String receiptUrl,
                @Param("payoutVoucherNo") String payoutVoucherNo, @Param("ledgerIds") String ledgerIds);
}
