package com.beverage.platform.order.mapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.beverage.platform.order.entity.ReturnOrder;

/** 售后退货单 Mapper：状态流转全部条件 UPDATE（CAS）并校验 affected == 1 */
@Mapper
public interface ReturnOrderMapper extends BaseMapper<ReturnOrder> {

    @Select("SELECT * FROM biz_return_order WHERE id = #{id} AND deleted = 0 FOR UPDATE")
    ReturnOrder selectByIdForUpdate(@Param("id") Long id);

    @Update("""
            UPDATE biz_return_order
               SET status = 'APPROVED', is_whole_order = #{wholeOrder},
                   goods_refund_amount = #{goodsRefund}, freight_refund_amount = #{freightRefund},
                   gift_deduct_amount = #{giftDeduct}, actual_refund_amount = #{actualRefund},
                   gift_debt_amount = #{giftDebt}, gift_refund_mode = #{giftRefundMode},
                   audit_by = #{operatorId}, audit_time = #{now}, audit_remark = #{remark},
                   update_by = #{operatorId}, update_time = NOW(), version = version + 1
             WHERE id = #{id} AND status = 'PENDING' AND version = #{version} AND deleted = 0
            """)
    int casApprove(@Param("id") Long id, @Param("version") Integer version,
                   @Param("wholeOrder") Integer wholeOrder, @Param("goodsRefund") BigDecimal goodsRefund,
                   @Param("freightRefund") BigDecimal freightRefund, @Param("giftDeduct") BigDecimal giftDeduct,
                   @Param("actualRefund") BigDecimal actualRefund, @Param("giftDebt") BigDecimal giftDebt,
                   @Param("giftRefundMode") String giftRefundMode, @Param("operatorId") Long operatorId,
                   @Param("now") LocalDateTime now, @Param("remark") String remark);

    @Update("""
            UPDATE biz_return_order
               SET status = 'REJECTED', audit_by = #{operatorId}, audit_time = #{now},
                   audit_remark = #{reason}, update_by = #{operatorId}, update_time = NOW(), version = version + 1
             WHERE id = #{id} AND status = 'PENDING' AND version = #{version} AND deleted = 0
            """)
    int casReject(@Param("id") Long id, @Param("version") Integer version, @Param("reason") String reason,
                  @Param("operatorId") Long operatorId, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE biz_return_order
               SET status = 'CANCELLED', update_by = #{operatorId}, update_time = NOW(), version = version + 1
             WHERE id = #{id} AND store_id = #{storeId} AND status = 'PENDING' AND version = #{version}
               AND deleted = 0
            """)
    int casCancelByStore(@Param("id") Long id, @Param("storeId") Long storeId, @Param("version") Integer version,
                         @Param("operatorId") Long operatorId);

    @Update("""
            UPDATE biz_return_order
               SET status = 'GOODS_RECEIVED', received_by = #{operatorId}, received_time = #{now},
                   update_by = #{operatorId}, update_time = NOW(), version = version + 1
             WHERE id = #{id} AND status = 'APPROVED' AND version = #{version} AND deleted = 0
            """)
    int casGoodsReceived(@Param("id") Long id, @Param("version") Integer version,
                         @Param("operatorId") Long operatorId, @Param("now") LocalDateTime now);

    /** 就绪等待线上退款时记录退款类型（ORIGINAL），后续由退款成功回调完成 */
    @Update("""
            UPDATE biz_return_order
               SET refund_type = #{refundType}, update_time = NOW(), version = version + 1
             WHERE id = #{id} AND status = #{expectedStatus} AND deleted = 0
            """)
    int casSetRefundType(@Param("id") Long id, @Param("expectedStatus") String expectedStatus,
                         @Param("refundType") String refundType);

    @Update("""
            UPDATE biz_return_order
               SET status = 'COMPLETED', refund_type = #{refundType}, refund_id = #{refundId},
                   manual_refund_voucher_no = COALESCE(#{manualRefundVoucherNo}, manual_refund_voucher_no),
                   complete_time = #{now}, update_by = COALESCE(#{operatorId}, update_by),
                   update_time = NOW(), version = version + 1
             WHERE id = #{id} AND status = #{expectedStatus} AND version = #{version} AND deleted = 0
            """)
    int casComplete(@Param("id") Long id, @Param("expectedStatus") String expectedStatus,
                    @Param("version") Integer version, @Param("refundType") String refundType,
                    @Param("refundId") Long refundId,
                    @Param("manualRefundVoucherNo") String manualRefundVoucherNo,
                    @Param("operatorId") Long operatorId, @Param("now") LocalDateTime now);
}
